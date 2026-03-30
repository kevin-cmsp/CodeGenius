package com.codegenius.agent;

import com.codegenius.model.FileChange;
import com.codegenius.model.TaskContext;
import com.codegenius.security.PathValidator;
import com.codegenius.service.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;

/**
 * 文件系统Agent
 * <p>
 * 安全写入用户目标项目文件，所有操作经过路径沙箱校验。
 * 增强功能：
 * - 修改文件前自动备份到 .codegenius/backup/{taskId}/ 目录
 * - 支持按 taskId 回滚所有文件变更
 * - 所有操作记录审计日志
 * </p>
 */
@Component
public class FileSystemAgent {

    private static final Logger log = LoggerFactory.getLogger(FileSystemAgent.class);
    private static final String BACKUP_DIR = ".codegenius/backup";

    private final AuditLogService auditLogService;

    @Value("${workspace.path}")
    private String workspacePath;

    public FileSystemAgent(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    /**
     * 将 TaskContext 中所有生成的代码文件写入目标项目目录（带自动备份）
     */
    public void writeFiles(TaskContext context) {
        log.info("文件写入开始: taskId={}", context.getTaskId());

        Map<String, String> generatedFiles = context.getGeneratedFiles();
        if (generatedFiles == null || generatedFiles.isEmpty()) {
            log.warn("没有需要写入的文件: taskId={}", context.getTaskId());
            return;
        }

        String projectPath = context.getProjectPath();
        if (projectPath == null || projectPath.isBlank()) {
            projectPath = workspacePath;
        }

        int successCount = 0;
        int failCount = 0;

        for (Map.Entry<String, String> entry : generatedFiles.entrySet()) {
            String relativePath = entry.getKey();
            String content = entry.getValue();

            String absolutePath = Path.of(projectPath, relativePath).toString();

            try {
                // 写入前备份已有文件
                backupFileIfExists(context.getTaskId(), projectPath, absolutePath);

                FileChange change = writeFile(absolutePath, content);
                context.addFileChange(change);
                successCount++;

                // 记录审计日志
                auditLogService.logFileOperation(context.getTaskId(),
                        change.getChangeType().name(), relativePath, change.getDescription());
            } catch (SecurityException e) {
                log.error("文件写入被安全策略阻止: {}, 原因: {}", relativePath, e.getMessage());
                auditLogService.logSecurityEvent("FILE_WRITE_BLOCKED", relativePath, e.getMessage());
                failCount++;
            } catch (Exception e) {
                log.error("文件写入失败: {}, 错误: {}", relativePath, e.getMessage());
                failCount++;
            }
        }

        log.info("文件写入完成: taskId={}, 成功={}, 失败={}, 总变更={}",
                context.getTaskId(), successCount, failCount, context.getFileChanges().size());

        if (failCount > 0) {
            log.warn("有 {} 个文件写入失败", failCount);
        }
    }

    /**
     * 备份已有文件到 .codegenius/backup/{taskId}/ 目录
     */
    private void backupFileIfExists(String taskId, String projectPath, String absolutePath) {
        Path filePath = Path.of(absolutePath);
        if (!Files.exists(filePath)) {
            return; // 新文件，无需备份
        }

        try {
            // 计算相对路径
            Path projectRoot = Path.of(projectPath);
            Path relativePath = projectRoot.relativize(filePath);

            // 构建备份路径
            Path backupPath = projectRoot.resolve(BACKUP_DIR).resolve(taskId).resolve(relativePath);
            Files.createDirectories(backupPath.getParent());

            // 复制原文件到备份目录
            Files.copy(filePath, backupPath, StandardCopyOption.REPLACE_EXISTING);
            log.debug("文件已备份: {} -> {}", absolutePath, backupPath);
        } catch (IOException e) {
            log.warn("文件备份失败: {}, 错误: {}", absolutePath, e.getMessage());
        }
    }

    /**
     * 回滚指定任务的所有文件变更
     *
     * @param taskId      任务 ID
     * @param projectPath 项目根路径
     * @return 回滚的文件数量
     */
    public int rollback(String taskId, String projectPath) {
        if (projectPath == null || projectPath.isBlank()) {
            projectPath = workspacePath;
        }

        Path backupDir = Path.of(projectPath, BACKUP_DIR, taskId);
        if (!Files.exists(backupDir)) {
            log.warn("未找到备份目录，无法回滚: {}", backupDir);
            return 0;
        }

        int rollbackCount = 0;
        Path projectRoot = Path.of(projectPath);

        try {
            // 遍历备份目录，恢复所有文件
            final String finalProjectPath = projectPath;
            Files.walkFileTree(backupDir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path backupFile, BasicFileAttributes attrs) throws IOException {
                    Path relativePath = backupDir.relativize(backupFile);
                    Path targetPath = projectRoot.resolve(relativePath);

                    Files.createDirectories(targetPath.getParent());
                    Files.copy(backupFile, targetPath, StandardCopyOption.REPLACE_EXISTING);

                    auditLogService.logFileOperation(taskId, "ROLLBACK",
                            relativePath.toString(), "从备份恢复");
                    log.info("文件已回滚: {}", targetPath);
                    return FileVisitResult.CONTINUE;
                }
            });

            // 统计回滚文件数
            try (var stream = Files.walk(backupDir)) {
                rollbackCount = (int) stream.filter(Files::isRegularFile).count();
            }

            log.info("回滚完成: taskId={}, 恢复文件数={}", taskId, rollbackCount);
        } catch (IOException e) {
            log.error("回滚失败: taskId={}", taskId, e);
        }

        return rollbackCount;
    }

    /**
     * 获取指定任务的备份目录路径
     */
    public String getBackupDir(String taskId, String projectPath) {
        if (projectPath == null || projectPath.isBlank()) {
            projectPath = workspacePath;
        }
        return Path.of(projectPath, BACKUP_DIR, taskId).toString();
    }

    /**
     * 安全写入单个文件
     */
    public FileChange writeFile(String targetPath, String content) {
        if (!PathValidator.isWithinWorkspaceNormalized(workspacePath, targetPath)) {
            throw new SecurityException("文件写入路径不在工作空间内: " + targetPath);
        }

        String fileName = Path.of(targetPath).getFileName().toString();
        if (!PathValidator.isSafeFileName(fileName)) {
            throw new SecurityException("不安全的文件名: " + fileName);
        }

        try {
            Path path = Path.of(targetPath);
            boolean isNew = !Files.exists(path);

            Files.createDirectories(path.getParent());
            Files.writeString(path, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

            FileChange.ChangeType changeType = isNew ? FileChange.ChangeType.ADDED : FileChange.ChangeType.MODIFIED;
            String description = isNew ? "新增文件" : "修改文件";

            log.info("文件写入成功: {} ({})", targetPath, changeType);
            return new FileChange(targetPath, changeType, description);

        } catch (IOException e) {
            log.error("文件写入失败: {}", targetPath, e);
            throw new RuntimeException("文件写入失败: " + e.getMessage());
        }
    }

    /**
     * 安全删除文件
     */
    public FileChange deleteFile(String targetPath) {
        if (!PathValidator.isWithinWorkspace(workspacePath, targetPath)) {
            throw new SecurityException("文件删除路径不在工作空间内: " + targetPath);
        }

        try {
            Files.deleteIfExists(Path.of(targetPath));
            log.info("文件删除成功: {}", targetPath);
            auditLogService.logFileOperation("", "DELETE", targetPath, "删除文件");
            return new FileChange(targetPath, FileChange.ChangeType.DELETED, "删除文件");
        } catch (IOException e) {
            log.error("文件删除失败: {}", targetPath, e);
            throw new RuntimeException("文件删除失败: " + e.getMessage());
        }
    }
}
