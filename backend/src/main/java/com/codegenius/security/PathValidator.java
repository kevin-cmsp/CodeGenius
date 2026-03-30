package com.codegenius.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;

/**
 * 路径沙箱校验器
 * <p>
 * 确保所有文件操作和编译操作的工作目录严格限定在 workspace.path 子目录内，
 * 防止路径穿越攻击。
 * </p>
 */
public final class PathValidator {

    private static final Logger log = LoggerFactory.getLogger(PathValidator.class);

    private PathValidator() {
        // 工具类禁止实例化
    }

    /**
     * 校验目标路径是否在工作空间内
     *
     * @param workspacePath 工作空间根目录
     * @param targetPath    目标路径
     * @return 是否合法
     */
    public static boolean isWithinWorkspace(String workspacePath, String targetPath) {
        if (workspacePath == null || workspacePath.isBlank() || targetPath == null || targetPath.isBlank()) {
            log.warn("路径校验失败：workspacePath={}, targetPath={}", workspacePath, targetPath);
            return false;
        }
        
        try {
            Path workspace = Path.of(workspacePath).toRealPath().normalize();
            Path target = Path.of(targetPath).toRealPath().normalize();
            boolean valid = target.startsWith(workspace);
            if (!valid) {
                log.warn("路径穿越检测：target={} 不在 workspace={} 内", target, workspace);
            }
            return valid;
        } catch (IOException e) {
            log.error("路径校验失败：workspace={}, target={}", workspacePath, targetPath, e);
            return false;
        }
    }

    public static boolean isWithinWorkspaceNormalized(String workspacePath, String targetPath) {
        if (workspacePath == null || workspacePath.isBlank() || targetPath == null || targetPath.isBlank()) {
            log.warn("路径校验失败（归一化模式）: workspacePath={}, targetPath={}", workspacePath, targetPath);
            return false;
        }
        
        try {
            Path workspace = Path.of(workspacePath).normalize().toAbsolutePath();
            Path target = Path.of(targetPath).normalize().toAbsolutePath();
            boolean valid = target.startsWith(workspace);
            if (!valid) {
                log.warn("路径穿越检测（归一化模式）: target={} 不在 workspace={} 内", target, workspace);
            }
            return valid;
        } catch (Exception e) {
            log.error("路径校验失败（归一化模式）: workspace={}, target={}", workspacePath, targetPath, e);
            return false;
        }
    }

    /**
     * 校验文件名安全性（禁止特殊字符）
     *
     * @param fileName 文件名
     * @return 是否安全
     */
    public static boolean isSafeFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return false;
        }
        // 禁止路径穿越字符和特殊字符
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            log.warn("不安全的文件名: {}", fileName);
            return false;
        }
        // 禁止以点开头的隐藏文件（除 .gitignore 等常规文件）
        if (fileName.startsWith(".") && !isAllowedDotFile(fileName)) {
            log.warn("不允许的隐藏文件: {}", fileName);
            return false;
        }
        return true;
    }

    private static boolean isAllowedDotFile(String fileName) {
        return fileName.equals(".gitignore")
                || fileName.equals(".editorconfig")
                || fileName.equals(".env.example");
    }
}
