package com.codegenius.agent;

import com.codegenius.model.CompileError;
import com.codegenius.model.CompileMode;
import com.codegenius.model.CompileResult;
import com.codegenius.model.ProjectType;
import com.codegenius.service.BailianService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 编译验证Agent
 * <p>
 * 核心增强：
 * 1. 启动时自动检测 Docker 环境，智能选择编译模式
 * 2. 编译错误智能分类（语法、类型、依赖、配置等）
 * 3. AI 自动修复建议（调用 qwen-coder 分析错误并给出修复方案）
 * 4. 错误知识库匹配（常见错误快速修复）
 * </p>
 */
@Component
public class CompileValidatorAgent {

    private static final Logger log = LoggerFactory.getLogger(CompileValidatorAgent.class);

    private final EnvironmentDetector environmentDetector;
    private final LocalCompiler localCompiler;
    private final DockerCompiler dockerCompiler;
    private final BailianService bailianService;

    @Value("${compile-validation.max-retry:2}")
    private int maxRetry;

    @Value("${bailei.model.coder:qwen-coder}")
    private String coderModel;

    /** 错误知识库：常见错误 -> 快速修复建议 */
    private static final Map<String, String> ERROR_KNOWLEDGE_BASE = new LinkedHashMap<>();

    static {
        // Java 常见编译错误
        ERROR_KNOWLEDGE_BASE.put("cannot find symbol", "缺少导入语句或依赖包。请检查 import 声明和 pom.xml 中的依赖。");
        ERROR_KNOWLEDGE_BASE.put("package does not exist", "缺少 Maven 依赖。请在 pom.xml 中添加相应的 dependency。");
        ERROR_KNOWLEDGE_BASE.put("incompatible types", "类型不匹配。请检查变量赋值、方法参数和返回值的类型是否一致。");
        ERROR_KNOWLEDGE_BASE.put("method does not override", "方法签名与父类/接口不匹配。请检查方法名、参数类型和返回值类型。");
        ERROR_KNOWLEDGE_BASE.put("unreported exception", "未处理的受检异常。请添加 try-catch 块或在方法签名上添加 throws。");
        ERROR_KNOWLEDGE_BASE.put("duplicate class", "类名重复。请检查是否有同名类在不同包中被错误引入。");
        ERROR_KNOWLEDGE_BASE.put("annotation type not applicable", "注解使用位置不正确。请检查注解的 @Target 声明。");
        ERROR_KNOWLEDGE_BASE.put("cannot be applied to", "方法参数不匹配。请检查方法调用时传入的参数类型和数量。");

        // TypeScript/前端常见编译错误
        ERROR_KNOWLEDGE_BASE.put("TS2304", "找不到名称。可能缺少导入语句或类型声明文件 (.d.ts)。");
        ERROR_KNOWLEDGE_BASE.put("TS2307", "找不到模块。请检查 import 路径和 tsconfig.json 中的 paths 配置。");
        ERROR_KNOWLEDGE_BASE.put("TS2322", "类型不可赋值。请检查赋值两侧的类型是否兼容。");
        ERROR_KNOWLEDGE_BASE.put("TS2339", "属性不存在于该类型上。请检查对象的类型定义是否包含该属性。");
        ERROR_KNOWLEDGE_BASE.put("TS7006", "参数隐式具有 'any' 类型。请为参数添加显式类型标注。");
        ERROR_KNOWLEDGE_BASE.put("Module not found", "模块未找到。请运行 npm install 安装依赖。");
    }

    public CompileValidatorAgent(EnvironmentDetector environmentDetector,
                                  LocalCompiler localCompiler,
                                  DockerCompiler dockerCompiler,
                                  BailianService bailianService) {
        this.environmentDetector = environmentDetector;
        this.localCompiler = localCompiler;
        this.dockerCompiler = dockerCompiler;
        this.bailianService = bailianService;
    }

    /**
     * 执行编译验证（自动适配 Docker/本地模式 + 智能错误处理）
     *
     * @param projectPath 项目路径
     * @param projectType 项目类型
     * @return 编译结果（包含分类错误和修复建议）
     */
    public CompileResult validate(String projectPath, ProjectType projectType) {
        CompileMode mode = environmentDetector.getDetectedMode();
        log.info("编译验证开始：mode={}, type={}, path={}", mode, projectType, projectPath);

        // 编译前检查：验证必要的配置文件是否存在
        if (!checkNecessaryFiles(projectPath, projectType)) {
            String errorMsg = String.format("缺少必要的配置文件，无法进行编译验证。项目路径：%s", projectPath);
            log.error(errorMsg);
            return CompileResult.failure(mode, projectType, errorMsg, List.of(), 0);
        }

        // 前端项目先执行 npm install 安装依赖
        if (projectType == ProjectType.FRONTEND && mode == CompileMode.LOCAL) {
            log.info("前端项目编译前依赖安装：path={}", projectPath);
            CompileResult installResult = executeNpmInstall(projectPath);
            if (!installResult.isSuccess()) {
                log.error("前端依赖安装失败：{}", installResult.getOutput());
                return installResult;
            }
            log.info("前端依赖安装完成");
        }

        CompileResult result = executeCompile(projectPath, projectType, mode);

        // 编译失败时进行智能错误分析
        int retryCount = 0;
        while (!result.isSuccess() && !result.isTimeout() && retryCount < maxRetry) {
            retryCount++;

            // 智能分析错误
            ErrorAnalysis analysis = analyzeErrors(result);
            log.info("编译错误分析 ({}/{}): 分类={}", retryCount, maxRetry, analysis.getCategories());

            // 将修复建议附加到结果中
            result.setFixSuggestions(analysis.getFixSuggestions());

            // 尝试 AI 自动修复建议
            if (analysis.hasAutoFixable()) {
                String aiFixSuggestion = getAiFixSuggestion(result, projectType);
                if (aiFixSuggestion != null && !aiFixSuggestion.isEmpty()) {
                    result.setAiFixSuggestion(aiFixSuggestion);
                }
            }

            log.info("编译重试 ({}/{}): type={}", retryCount, maxRetry, projectType);
            result = executeCompile(projectPath, projectType, mode);
        }

        // 最终失败时补充 AI 修复建议
        if (!result.isSuccess() && !result.isTimeout()) {
            ErrorAnalysis finalAnalysis = analyzeErrors(result);
            result.setFixSuggestions(finalAnalysis.getFixSuggestions());

            String aiSuggestion = getAiFixSuggestion(result, projectType);
            if (aiSuggestion != null) {
                result.setAiFixSuggestion(aiSuggestion);
            }
            
            // 增强：如果是本地编译失败，补充环境要求说明
            if (mode == CompileMode.LOCAL) {
                String envInfo = buildEnvironmentInfo(result, projectType);
                if (envInfo != null && !envInfo.isEmpty()) {
                    result.setEnvironmentRequirements(envInfo);
                }
            }
        }

        log.info("编译验证完成：success={}, mode={}, type={}, retries={}",
                result.isSuccess(), mode, projectType, retryCount);
        return result;
    }

    /**
     * 智能分析编译错误 - 分类 + 知识库匹配 + 生成修复建议
     */
    private ErrorAnalysis analyzeErrors(CompileResult result) {
        ErrorAnalysis analysis = new ErrorAnalysis();

        if (result.getErrors() == null || result.getErrors().isEmpty()) {
            // 从原始输出中尝试提取错误信息
            if (result.getOutput() != null) {
                analysis.addSuggestion("请检查编译输出日志获取详细错误信息");
            }
            return analysis;
        }

        for (CompileError error : result.getErrors()) {
            // 错误分类
            ErrorCategory category = classifyError(error);
            analysis.addCategory(category);

            // 知识库匹配
            String knowledgeBaseFix = matchKnowledgeBase(error.getMessage());
            if (knowledgeBaseFix != null) {
                analysis.addSuggestion(String.format("[%s:%d] %s -> 建议: %s",
                        error.getFilePath(), error.getLine(), error.getMessage(), knowledgeBaseFix));
                analysis.markAutoFixable();
            } else {
                analysis.addSuggestion(String.format("[%s:%d] %s -> 分类: %s",
                        error.getFilePath(), error.getLine(), error.getMessage(), category.label));
            }
        }

        return analysis;
    }

    /**
     * 错误分类
     */
    private ErrorCategory classifyError(CompileError error) {
        String msg = error.getMessage().toLowerCase();

        if (msg.contains("cannot find symbol") || msg.contains("TS2304") || msg.contains("TS2339")) {
            return ErrorCategory.SYMBOL_NOT_FOUND;
        }
        if (msg.contains("package does not exist") || msg.contains("TS2307") || msg.contains("module not found")) {
            return ErrorCategory.MISSING_DEPENDENCY;
        }
        if (msg.contains("incompatible types") || msg.contains("TS2322") || msg.contains("TS2345")) {
            return ErrorCategory.TYPE_MISMATCH;
        }
        if (msg.contains("';' expected") || msg.contains("illegal start") || msg.contains("unexpected token")) {
            return ErrorCategory.SYNTAX_ERROR;
        }
        if (msg.contains("annotation") || msg.contains("@")) {
            return ErrorCategory.ANNOTATION_ERROR;
        }
        if (msg.contains("access") || msg.contains("private") || msg.contains("protected")) {
            return ErrorCategory.ACCESS_ERROR;
        }

        return ErrorCategory.OTHER;
    }

    /**
     * 从错误知识库匹配修复建议
     */
    private String matchKnowledgeBase(String errorMessage) {
        if (errorMessage == null) {
            return null;
        }

        for (Map.Entry<String, String> entry : ERROR_KNOWLEDGE_BASE.entrySet()) {
            if (errorMessage.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * 调用 AI 模型生成修复建议
     */
    private String getAiFixSuggestion(CompileResult result, ProjectType projectType) {
        try {
            String errorSummary = buildErrorSummary(result);
            if (errorSummary.isEmpty()) {
                return null;
            }

            String systemPrompt = """
                    你是一位编译错误修复专家。根据编译错误输出，给出精简、可操作的修复建议。
                    
                    要求：
                    1. 每个错误给出一行修复建议
                    2. 格式：错误文件:行号 -> 修复操作
                    3. 优先给出代码级别的修复方案
                    4. 不要重复错误信息，直接给修复方案
                    5. 最多给出 10 条修复建议
                    """;

            String userPrompt = String.format("项目类型: %s\n编译错误:\n%s", projectType, errorSummary);

            return bailianService.callGeneration(coderModel, systemPrompt, userPrompt);
        } catch (Exception e) {
            log.warn("AI 修复建议生成失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 构建错误摘要
     */
    private String buildErrorSummary(CompileResult result) {
        if (result.getErrors() != null && !result.getErrors().isEmpty()) {
            return result.getErrors().stream()
                    .limit(15)
                    .map(CompileError::toString)
                    .collect(Collectors.joining("\n"));
        }

        // 从原始输出提取错误行
        if (result.getOutput() != null) {
            return Arrays.stream(result.getOutput().split("\n"))
                    .filter(line -> line.contains("[ERROR]") || line.contains("error TS") || line.contains("ERROR in"))
                    .limit(15)
                    .collect(Collectors.joining("\n"));
        }

        return "";
    }

    /**
     * 根据检测到的模式执行编译
     */
    private CompileResult executeCompile(String projectPath, ProjectType projectType, CompileMode mode) {
        if (mode == CompileMode.DOCKER) {
            return dockerCompiler.compile(projectPath, projectType);
        } else {
            return localCompiler.compile(projectPath, projectType);
        }
    }

    /**
     * 执行 npm install 安装依赖
     */
    private CompileResult executeNpmInstall(String projectPath) {
        try {
            String[] installCommand = new String[]{"npm", "install"};
            
            // 通过 LocalCompiler 执行（会使用 cmd.exe /c 方式执行）
            return localCompiler.executeNpmInstall(projectPath, installCommand);
        } catch (Exception e) {
            log.error("npm install 执行异常：path={}", projectPath, e);
            return CompileResult.failure(CompileMode.LOCAL, ProjectType.FRONTEND, e.getMessage(), List.of(), 0);
        }
    }

    /**
     * 构建环境信息说明
     */
    private String buildEnvironmentInfo(CompileResult result, ProjectType projectType) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n\n========================================\n");
        sb.append("⚠️  本地编译环境要求说明\n");
        sb.append("========================================\n\n");
        
        // 获取 LocalCompiler 生成的环境要求
        if (projectType == ProjectType.BACKEND && result.getBackendRequirements() != null) {
            sb.append(result.getBackendRequirements());
        } else if (projectType == ProjectType.FRONTEND && result.getFrontendRequirements() != null) {
            sb.append(result.getFrontendRequirements());
        }
        
        // 附加 AI 修复建议
        if (result.getAiFixSuggestion() != null && !result.getAiFixSuggestion().isEmpty()) {
            sb.append("\n=== AI 智能修复建议 ===\n");
            sb.append(result.getAiFixSuggestion());
            sb.append("\n");
        }
        
        sb.append("\n========================================\n");
        sb.append("提示：如果多次编译失败，建议使用 Docker 模式进行隔离编译\n");
        sb.append("========================================\n");
        
        return sb.toString();
    }

    public CompileMode getCurrentMode() {
        return environmentDetector.getDetectedMode();
    }

    public String getModeDisplayText() {
        if (environmentDetector.isDockerAvailable()) {
            return "Docker 隔离编译中（安全模式）";
        }
        return "本地环境验证中（需确保 Maven/Node.js 已安装）";
    }

    private boolean checkNecessaryFiles(String projectPath, ProjectType projectType) {
        if (projectType == ProjectType.BACKEND) {
            java.io.File pomFile = new java.io.File(projectPath, "pom.xml");
            if (!pomFile.exists()) {
                log.error("后端项目缺少 pom.xml 文件：{}", projectPath);
                return false;
            }
        } else if (projectType == ProjectType.FRONTEND) {
            java.io.File packageJson = new java.io.File(projectPath, "package.json");
            if (!packageJson.exists()) {
                log.error("前端项目缺少 package.json 文件：{}", projectPath);
                return false;
            }
        }
        return true;
    }

    // --- 内部类 ---

    /** 错误分类枚举 */
    public enum ErrorCategory {
        SYNTAX_ERROR("语法错误"),
        SYMBOL_NOT_FOUND("符号未找到"),
        MISSING_DEPENDENCY("缺少依赖"),
        TYPE_MISMATCH("类型不匹配"),
        ANNOTATION_ERROR("注解错误"),
        ACCESS_ERROR("访问权限错误"),
        OTHER("其他错误");

        final String label;

        ErrorCategory(String label) {
            this.label = label;
        }
    }

    /** 错误分析结果 */
    public static class ErrorAnalysis {
        private final Set<ErrorCategory> categories = new LinkedHashSet<>();
        private final List<String> fixSuggestions = new ArrayList<>();
        private boolean autoFixable = false;

        public void addCategory(ErrorCategory cat) { categories.add(cat); }
        public void addSuggestion(String suggestion) { fixSuggestions.add(suggestion); }
        public void markAutoFixable() { autoFixable = true; }

        public Set<ErrorCategory> getCategories() { return categories; }
        public List<String> getFixSuggestions() { return fixSuggestions; }
        public boolean hasAutoFixable() { return autoFixable; }
    }
}
