package com.codegenius.service;

import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.github.difflib.patch.Patch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * 代码差异对比服务
 * <p>
 * 使用 java-diff-utils 库生成代码差异报告。
 * 支持文件级别和目录级别的差异对比。
 * </p>
 */
@Service
public class DiffService {

    private static final Logger log = LoggerFactory.getLogger(DiffService.class);

    /**
     * 对比两个文件的差异，生成 Unified Diff 格式
     *
     * @param originalPath 原始文件路径
     * @param revisedPath  修改后文件路径
     * @return Unified Diff 文本
     */
    public String diffFiles(String originalPath, String revisedPath) {
        try {
            List<String> original = Files.readAllLines(Path.of(originalPath));
            List<String> revised = Files.readAllLines(Path.of(revisedPath));
            return generateUnifiedDiff(originalPath, revisedPath, original, revised);
        } catch (IOException e) {
            log.error("文件差异对比失败: {} vs {}", originalPath, revisedPath, e);
            return "差异对比失败: " + e.getMessage();
        }
    }

    /**
     * 对比原始内容与新内容的差异
     *
     * @param filePath        文件路径（用于显示）
     * @param originalContent 原始内容
     * @param revisedContent  新内容
     * @return Unified Diff 文本
     */
    public String diffContent(String filePath, String originalContent, String revisedContent) {
        List<String> original = originalContent == null
                ? Collections.emptyList()
                : Arrays.asList(originalContent.split("\n", -1));
        List<String> revised = revisedContent == null
                ? Collections.emptyList()
                : Arrays.asList(revisedContent.split("\n", -1));
        return generateUnifiedDiff(filePath + " (原始)", filePath + " (修改后)", original, revised);
    }

    /**
     * 对比备份目录与当前目录的差异
     *
     * @param backupDir  备份目录
     * @param currentDir 当前目录
     * @return 各文件的差异报告列表
     */
    public List<Map<String, String>> diffDirectories(String backupDir, String currentDir) {
        List<Map<String, String>> diffs = new ArrayList<>();

        try {
            Path backup = Path.of(backupDir);
            Path current = Path.of(currentDir);

            if (!Files.exists(backup)) {
                log.warn("备份目录不存在: {}", backupDir);
                return diffs;
            }

            Files.walk(backup, 20)
                    .filter(Files::isRegularFile)
                    .forEach(backupFile -> {
                        try {
                            Path relativePath = backup.relativize(backupFile);
                            Path currentFile = current.resolve(relativePath);

                            Map<String, String> diffInfo = new LinkedHashMap<>();
                            diffInfo.put("filePath", relativePath.toString());

                            if (Files.exists(currentFile)) {
                                List<String> original = Files.readAllLines(backupFile);
                                List<String> revised = Files.readAllLines(currentFile);
                                String diff = generateUnifiedDiff(
                                        "a/" + relativePath, "b/" + relativePath, original, revised);
                                diffInfo.put("status", diff.isEmpty() ? "unchanged" : "modified");
                                diffInfo.put("diff", diff);
                            } else {
                                diffInfo.put("status", "deleted");
                                diffInfo.put("diff", "文件已被删除");
                            }

                            if (!"unchanged".equals(diffInfo.get("status"))) {
                                diffs.add(diffInfo);
                            }
                        } catch (IOException e) {
                            log.debug("对比文件失败: {}", backupFile, e);
                        }
                    });

        } catch (IOException e) {
            log.error("目录差异对比失败: {} vs {}", backupDir, currentDir, e);
        }

        return diffs;
    }

    /**
     * 生成 Unified Diff 格式
     */
    private String generateUnifiedDiff(String originalName, String revisedName,
                                        List<String> original, List<String> revised) {
        Patch<String> patch = DiffUtils.diff(original, revised);
        if (patch.getDeltas().isEmpty()) {
            return "";
        }

        List<String> unifiedDiff = UnifiedDiffUtils.generateUnifiedDiff(
                originalName, revisedName, original, patch, 3);
        return String.join("\n", unifiedDiff);
    }
}
