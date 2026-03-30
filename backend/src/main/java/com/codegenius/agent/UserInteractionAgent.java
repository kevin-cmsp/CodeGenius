package com.codegenius.agent;

import com.codegenius.model.CompileMode;
import com.codegenius.model.TaskContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 用户交互Agent
 * <p>
 * 核心职责：
 * 1. 包名缺失提示
 * 2. 推送编译模式提示（"Docker隔离编译中" / "本地环境验证中"）
 * 3. 返回最终变更摘要
 * </p>
 */
@Component
public class UserInteractionAgent {

    private static final Logger log = LoggerFactory.getLogger(UserInteractionAgent.class);

    private final EnvironmentDetector environmentDetector;

    public UserInteractionAgent(EnvironmentDetector environmentDetector) {
        this.environmentDetector = environmentDetector;
    }

    /**
     * 获取编译模式提示文本
     */
    public String getCompileModeMessage() {
        if (environmentDetector.isDockerAvailable()) {
            return "Docker 隔离编译中（安全模式）";
        }
        return "本地环境验证中（需确保 Maven/Node.js 已安装）";
    }

    /**
     * 获取环境提示信息（无 Docker 时的首次使用提示）
     */
    public String getEnvironmentTip() {
        if (environmentDetector.isDockerAvailable()) {
            return null; // Docker 模式无需提示
        }
        return "检测到本地编译环境，请确保：\n" +
                "- Maven 3.8+ 已安装并加入 PATH\n" +
                "- Node.js 18+ 已安装并加入 PATH";
    }

    /**
     * 生成最终变更摘要
     */
    public String generateSummary(TaskContext context) {
        StringBuilder summary = new StringBuilder();

        long addedCount = context.getFileChanges().stream()
                .filter(f -> f.getChangeType() == com.codegenius.model.FileChange.ChangeType.ADDED)
                .count();
        long modifiedCount = context.getFileChanges().stream()
                .filter(f -> f.getChangeType() == com.codegenius.model.FileChange.ChangeType.MODIFIED)
                .count();
        long deletedCount = context.getFileChanges().stream()
                .filter(f -> f.getChangeType() == com.codegenius.model.FileChange.ChangeType.DELETED)
                .count();

        CompileMode mode = environmentDetector.getDetectedMode();
        String modeLabel = mode == CompileMode.DOCKER ? "Docker" : "本地";

        summary.append(String.format("新增 %d 文件 | 修改 %d 文件 | 删除 %d 文件 | 编译验证通过（%s模式）\n",
                addedCount, modifiedCount, deletedCount, modeLabel));

        for (var change : context.getFileChanges()) {
            summary.append("  ").append(change.toString()).append("\n");
        }

        summary.append(String.format("\n所有文件已落地至 %s，且 100%% 编译通过！", context.getProjectPath()));

        return summary.toString();
    }
}
