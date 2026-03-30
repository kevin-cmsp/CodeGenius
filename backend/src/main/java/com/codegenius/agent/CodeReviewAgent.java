package com.codegenius.agent;

import com.codegenius.model.TaskContext;
import com.codegenius.service.BailianService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 代码审核工程师 Agent
 * <p>
 * 三层审核体系：
 * 1. 静态规则扫描（构建文件安全检测、代码规范检查）
 * 2. AI 代码审查（调用 qwen-max 模型进行代码质量评审）
 * 3. 质量门禁（问题数超过阈值则阻断流程）
 * </p>
 */
@Component
public class CodeReviewAgent {

    private static final Logger log = LoggerFactory.getLogger(CodeReviewAgent.class);

    private final BailianService bailianService;

    @Value("${code-review.ai-review-enabled:true}")
    private boolean aiReviewEnabled;

    @Value("${code-review.quality-gate-threshold:10}")
    private int qualityGateThreshold;

    @Value("${bailei.model.architect:qwen-max}")
    private String reviewModel;

    @Value("${workspace.path}")
    private String workspacePath;

    /** pom.xml 中需要检测的危险插件 */
    private static final List<String> DANGEROUS_PLUGINS = List.of(
            "exec-maven-plugin",
            "maven-antrun-plugin",
            "groovy-maven-plugin"
    );

    /** package.json scripts 中需要检测的危险命令 */
    private static final List<Pattern> DANGEROUS_SCRIPT_PATTERNS = List.of(
            Pattern.compile("rm\\s+-rf"),
            Pattern.compile("rmdir\\s+/s"),
            Pattern.compile("del\\s+/f"),
            Pattern.compile("curl\\s+.*\\|\\s*sh"),
            Pattern.compile("wget\\s+.*\\|\\s*sh"),
            Pattern.compile("eval\\s*\\("),
            Pattern.compile("exec\\s*\\(")
    );

    /** Java 代码静态检查规则 */
    private static final List<CodeRule> JAVA_RULES = List.of(
            new CodeRule("System\\.exit\\s*\\(", "禁止调用 System.exit()", "CRITICAL"),
            new CodeRule("Runtime\\.getRuntime\\(\\)\\.exec\\(", "禁止使用 Runtime.exec()，存在命令注入风险", "CRITICAL"),
            new CodeRule("new\\s+Thread\\s*\\(", "建议使用线程池代替直接创建线程", "WARNING"),
            new CodeRule("e\\.printStackTrace\\s*\\(\\)", "禁止使用 printStackTrace()，应使用日志框架", "WARNING"),
            new CodeRule("catch\\s*\\(\\s*Exception\\s+", "不建议直接捕获 Exception，应捕获具体异常", "INFO"),
            new CodeRule("\\bString\\s*\\+\\s*String\\b|\"\\s*\\+\\s*\"", "循环内字符串拼接建议使用 StringBuilder", "INFO")
    );

    /** TypeScript/Vue 代码静态检查规则 */
    private static final List<CodeRule> TS_RULES = List.of(
            new CodeRule("\\beval\\s*\\(", "禁止使用 eval()，存在代码注入风险", "CRITICAL"),
            new CodeRule("innerHTML\\s*=", "禁止直接操作 innerHTML，存在 XSS 风险", "CRITICAL"),
            new CodeRule("\\bany\\b", "避免使用 any 类型，应使用具体类型", "WARNING"),
            new CodeRule("console\\.(log|debug|info)\\s*\\(", "生产代码不应包含 console 输出", "INFO"),
            new CodeRule("document\\.cookie", "直接操作 cookie 存在安全风险", "WARNING")
    );

    public CodeReviewAgent(BailianService bailianService) {
        this.bailianService = bailianService;
    }

    /**
     * 执行完整的代码审核流程
     */
    public ReviewResult review(TaskContext context) {
        log.info("代码审核开始：taskId={}", context.getTaskId());

        List<ReviewIssue> allIssues = new ArrayList<>();

        String projectPath = context.getProjectPath();
        if (projectPath == null || projectPath.isBlank()) {
            log.warn("项目路径为空，使用工作空间路径：taskId={}", context.getTaskId());
            projectPath = workspacePath;
        }

        // === 第一层：构建文件安全扫描 ===
        File pomFile = new File(projectPath, "backend/pom.xml");
        if (pomFile.exists()) {
            allIssues.addAll(scanPomXml(pomFile));
        }

        File packageJson = new File(projectPath, "frontend/package.json");
        if (packageJson.exists()) {
            allIssues.addAll(scanPackageJson(packageJson));
        }

        // === 第二层：代码静态规则扫描 ===
        Map<String, String> generatedFiles = context.getGeneratedFiles();
        if (generatedFiles != null) {
            for (Map.Entry<String, String> entry : generatedFiles.entrySet()) {
                String filePath = entry.getKey();
                String content = entry.getValue();
                allIssues.addAll(staticAnalyze(filePath, content));
            }
        }

        // === 第三层：AI 代码审查 ===
        if (aiReviewEnabled && generatedFiles != null && !generatedFiles.isEmpty()) {
            allIssues.addAll(aiReview(generatedFiles));
        }

        // === 质量门禁判定 ===
        ReviewResult result = buildResult(allIssues);
        log.info("代码审核完成: taskId={}, 问题数={}, 通过={}", 
                context.getTaskId(), allIssues.size(), result.isPassed());

        // 安全问题记录但不直接阻断，由工作流协调器决定是否暂停
        List<ReviewIssue> criticalIssues = allIssues.stream()
                .filter(i -> "CRITICAL".equals(i.severity))
                .toList();

        if (!criticalIssues.isEmpty()) {
            log.warn("代码审核发现严重安全风险: {}", criticalIssues);
            result.setCriticalIssueDetails(formatIssues(criticalIssues));
        }

        return result;
    }

    /**
     * 静态规则扫描单个文件
     */
    private List<ReviewIssue> staticAnalyze(String filePath, String content) {
        List<ReviewIssue> issues = new ArrayList<>();
        List<CodeRule> rules;

        if (filePath.endsWith(".java")) {
            rules = JAVA_RULES;
        } else if (filePath.endsWith(".ts") || filePath.endsWith(".vue") || filePath.endsWith(".tsx")) {
            rules = TS_RULES;
        } else {
            return issues;
        }

        String[] lines = content.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            for (CodeRule rule : rules) {
                if (rule.pattern.matcher(line).find()) {
                    issues.add(new ReviewIssue(
                            "STATIC",
                            rule.severity,
                            filePath,
                            i + 1,
                            rule.message,
                            line.trim()
                    ));
                }
            }
        }

        return issues;
    }

    /**
     * AI 代码审查 - 调用 qwen-max 模型评审代码质量
     */
    private List<ReviewIssue> aiReview(Map<String, String> generatedFiles) {
        List<ReviewIssue> issues = new ArrayList<>();

        // 收集所有生成文件（截断过长内容）
        StringBuilder codeSnippets = new StringBuilder();
        int fileCount = 0;
        for (Map.Entry<String, String> entry : generatedFiles.entrySet()) {
            if (fileCount >= 10) {
                break; // 最多审查 10 个文件
            }
            String content = entry.getValue();
            if (content.length() > 3000) {
                content = content.substring(0, 3000) + "\n... (truncated)";
            }
            codeSnippets.append("=== ").append(entry.getKey()).append(" ===\n")
                    .append(content).append("\n\n");
            fileCount++;
        }

        String systemPrompt = """
                你是一位资深代码审查专家。请审查以下代码，找出潜在问题。
                
                审查维度：
                1. 安全漏洞（SQL注入、XSS、路径遍历、命令注入等）
                2. 性能问题（N+1查询、内存泄漏、不必要的对象创建等）
                3. 编码规范（命名规范、异常处理、日志规范等）
                4. 逻辑缺陷（空指针风险、边界条件、并发问题等）
                
                输出格式（每个问题一行，严格遵守）：
                [SEVERITY] FILE:行号 - 问题描述
                
                SEVERITY 取值：CRITICAL（必须修复）、WARNING（建议修复）、INFO（建议优化）
                
                如果代码质量良好没有问题，输出：[PASS] 代码审查通过，未发现明显问题。
                """;

        try {
            String result = bailianService.callGeneration(reviewModel, systemPrompt,
                    "请审查以下生成的代码：\n\n" + codeSnippets);
            issues.addAll(parseAiReviewResult(result));
        } catch (Exception e) {
            log.warn("AI 代码审查调用失败，跳过: {}", e.getMessage());
        }

        return issues;
    }

    /**
     * 解析 AI 审查结果
     */
    private List<ReviewIssue> parseAiReviewResult(String aiOutput) {
        List<ReviewIssue> issues = new ArrayList<>();
        if (aiOutput == null || aiOutput.contains("[PASS]")) {
            return issues;
        }

        Pattern pattern = Pattern.compile("\\[(CRITICAL|WARNING|INFO)]\\s+(.+?):(\\d+)?\\s*-\\s*(.+)");
        for (String line : aiOutput.split("\n")) {
            Matcher matcher = pattern.matcher(line.trim());
            if (matcher.find()) {
                String severity = matcher.group(1);
                String filePath = matcher.group(2).trim();
                int lineNum = matcher.group(3) != null ? Integer.parseInt(matcher.group(3)) : 0;
                String message = matcher.group(4).trim();
                issues.add(new ReviewIssue("AI", severity, filePath, lineNum, message, ""));
            }
        }

        return issues;
    }

    /**
     * 构建审查结果
     */
    private ReviewResult buildResult(List<ReviewIssue> issues) {
        long criticalCount = issues.stream().filter(i -> "CRITICAL".equals(i.severity)).count();
        long warningCount = issues.stream().filter(i -> "WARNING".equals(i.severity)).count();
        long infoCount = issues.stream().filter(i -> "INFO".equals(i.severity)).count();

        boolean passed = criticalCount == 0 && issues.size() <= qualityGateThreshold;

        return new ReviewResult(passed, issues, criticalCount, warningCount, infoCount);
    }

    /**
     * 格式化问题列表
     */
    private String formatIssues(List<ReviewIssue> issues) {
        StringBuilder sb = new StringBuilder();
        for (ReviewIssue issue : issues) {
            sb.append(String.format("[%s][%s] %s:%d - %s\n",
                    issue.source, issue.severity, issue.filePath, issue.line, issue.message));
        }
        return sb.toString();
    }

    // --- 构建文件安全扫描（保留原有逻辑） ---

    private List<ReviewIssue> scanPomXml(File pomFile) {
        List<ReviewIssue> issues = new ArrayList<>();
        try {
            String content = Files.readString(pomFile.toPath());
            for (String plugin : DANGEROUS_PLUGINS) {
                if (content.contains(plugin)) {
                    issues.add(new ReviewIssue("STATIC", "CRITICAL", "pom.xml", 0,
                            "检测到高风险插件: " + plugin, ""));
                }
            }
            if (content.contains("<executable>") && content.contains("<argument>")) {
                issues.add(new ReviewIssue("STATIC", "WARNING", "pom.xml", 0,
                        "检测到可执行命令配置，需人工审核 <executable> 节点", ""));
            }
        } catch (Exception e) {
            log.error("pom.xml 扫描失败", e);
        }
        return issues;
    }

    private List<ReviewIssue> scanPackageJson(File packageJson) {
        List<ReviewIssue> issues = new ArrayList<>();
        try {
            String content = Files.readString(packageJson.toPath());
            for (Pattern pattern : DANGEROUS_SCRIPT_PATTERNS) {
                Matcher matcher = pattern.matcher(content);
                if (matcher.find()) {
                    issues.add(new ReviewIssue("STATIC", "CRITICAL", "package.json", 0,
                            "检测到危险脚本命令: " + matcher.group(), ""));
                }
            }
            if (content.contains("\"preinstall\"") || content.contains("\"postinstall\"")) {
                issues.add(new ReviewIssue("STATIC", "WARNING", "package.json", 0,
                        "检测到 install 钩子脚本，需人工审核", ""));
            }
        } catch (Exception e) {
            log.error("package.json 扫描失败", e);
        }
        return issues;
    }

    // --- 内部数据类 ---

    public static class ReviewResult {
        private final boolean passed;
        private final List<ReviewIssue> issues;
        private final long criticalCount;
        private final long warningCount;
        private final long infoCount;
        private String criticalIssueDetails;

        public ReviewResult(boolean passed, List<ReviewIssue> issues,
                            long criticalCount, long warningCount, long infoCount) {
            this.passed = passed;
            this.issues = issues;
            this.criticalCount = criticalCount;
            this.warningCount = warningCount;
            this.infoCount = infoCount;
        }

        public boolean isPassed() { return passed; }
        public List<ReviewIssue> getIssues() { return issues; }
        public long getCriticalCount() { return criticalCount; }
        public long getWarningCount() { return warningCount; }
        public long getInfoCount() { return infoCount; }
        public String getCriticalIssueDetails() { return criticalIssueDetails; }
        public void setCriticalIssueDetails(String details) { this.criticalIssueDetails = details; }
        public boolean hasCriticalIssues() { return criticalCount > 0; }

        public String getSummary() {
            return String.format("代码审核%s: 严重=%d, 警告=%d, 建议=%d (阈值=%d)",
                    passed ? "通过" : "未通过",
                    criticalCount, warningCount, infoCount,
                    criticalCount + warningCount + infoCount);
        }
    }

    public record ReviewIssue(String source, String severity, String filePath,
                              int line, String message, String codeLine) {
        @Override
        public String toString() {
            return String.format("[%s][%s] %s:%d - %s", source, severity, filePath, line, message);
        }
    }

    private static class CodeRule {
        final Pattern pattern;
        final String message;
        final String severity;

        CodeRule(String regex, String message, String severity) {
            this.pattern = Pattern.compile(regex);
            this.message = message;
            this.severity = severity;
        }
    }
}
