package com.codegenius.agent;

import com.codegenius.model.CompileResult;
import com.codegenius.model.ProjectType;
import com.codegenius.model.TaskContext;
import com.codegenius.model.TaskStatus;
import com.codegenius.model.TaskStep;
import com.codegenius.service.AuditLogService;
import com.codegenius.service.ResourceMonitorService;
import com.codegenius.service.WebSocketNotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;

/**
 * 工作流协调器
 * <p>
 * 核心增强：
 * 1. 可配置工作流模式（full / code-only / quick-prototype）
 * 2. 支持前后端代码并行生成
 * 3. 集成资源监控（任务前检查系统资源）
 * 4. 集成测试代码生成Agent
 * 5. 增强进度推送（步骤序号 + 总步骤数）
 * 6. 编译失败后自动修复循环：编译失败 -> 定位错误 -> 工程师修正代码 -> 重新写入 -> 重新编译
 * </p>
 */
@Component
public class WorkflowCoordinatorAgent {

    private static final Logger log = LoggerFactory.getLogger(WorkflowCoordinatorAgent.class);

    private final MultiModalParserAgent multiModalParserAgent;
    private final ProjectAnalysisAgent projectAnalysisAgent;
    private final ArchitectAgent architectAgent;
    private final JavaBackendEngineerAgent javaBackendEngineerAgent;
    private final FrontendEngineerAgent frontendEngineerAgent;
    private final CodeReviewAgent codeReviewAgent;
    private final CompileValidatorAgent compileValidatorAgent;
    private final FileSystemAgent fileSystemAgent;
    private final TestGeneratorAgent testGeneratorAgent;
    private final ResourceMonitorService resourceMonitorService;
    private final WebSocketNotificationService notificationService;
    private final AuditLogService auditLogService;

    @Value("${workflow.default-mode:full}")
    private String defaultWorkflowMode;

    @Value("${workflow.parallel-codegen:true}")
    private boolean parallelCodegen;

    @Value("${workflow.interactive-confirm:false}")
    private boolean interactiveConfirm;

    /** 编译失败后自动修复的最大重试次数 */
    @Value("${workflow.compile-fix-max-retries:3}")
    private int compileFixMaxRetries;

    private final ExecutorService codegenExecutor = Executors.newFixedThreadPool(2);

    public WorkflowCoordinatorAgent(MultiModalParserAgent multiModalParserAgent,
                                     ProjectAnalysisAgent projectAnalysisAgent,
                                     ArchitectAgent architectAgent,
                                     JavaBackendEngineerAgent javaBackendEngineerAgent,
                                     FrontendEngineerAgent frontendEngineerAgent,
                                     CodeReviewAgent codeReviewAgent,
                                     CompileValidatorAgent compileValidatorAgent,
                                     FileSystemAgent fileSystemAgent,
                                     TestGeneratorAgent testGeneratorAgent,
                                     ResourceMonitorService resourceMonitorService,
                                     WebSocketNotificationService notificationService,
                                     AuditLogService auditLogService) {
        this.multiModalParserAgent = multiModalParserAgent;
        this.projectAnalysisAgent = projectAnalysisAgent;
        this.architectAgent = architectAgent;
        this.javaBackendEngineerAgent = javaBackendEngineerAgent;
        this.frontendEngineerAgent = frontendEngineerAgent;
        this.codeReviewAgent = codeReviewAgent;
        this.compileValidatorAgent = compileValidatorAgent;
        this.fileSystemAgent = fileSystemAgent;
        this.testGeneratorAgent = testGeneratorAgent;
        this.resourceMonitorService = resourceMonitorService;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
    }

    /**
     * 执行工作流（使用默认模式）
     */
    public void execute(TaskContext context) {
        execute(context, defaultWorkflowMode);
    }

    /**
     * 执行工作流（指定模式）
     *
     * @param context 任务上下文
     * @param mode    工作流模式：full / code-only / quick-prototype
     */
    public void execute(TaskContext context, String mode) {
        log.info("工作流启动: taskId={}, mode={}", context.getTaskId(), mode);
        context.setStatus(TaskStatus.RUNNING);
        auditLogService.logTaskOperation(context.getTaskId(), "WORKFLOW_START", "mode=" + mode);

        try {
            // 资源预检
            preCheckResources(context);

            switch (mode) {
                case "code-only" -> executeCodeOnlyWorkflow(context);
                case "quick-prototype" -> executeQuickPrototypeWorkflow(context);
                default -> executeFullWorkflow(context);
            }

            context.setStatus(TaskStatus.COMPLETED);
            auditLogService.logTaskOperation(context.getTaskId(), "WORKFLOW_COMPLETE", "mode=" + mode);
            log.info("工作流完成: taskId={}, mode={}", context.getTaskId(), mode);

        } catch (Exception e) {
            context.setStatus(TaskStatus.FAILED);
            auditLogService.logTaskOperation(context.getTaskId(), "WORKFLOW_FAILED", e.getMessage());
            log.error("工作流失败: taskId={}, mode={}", context.getTaskId(), mode, e);
        }
    }

    /**
     * 全流程工作流（解析 -> 分析 -> 架构 -> 编码 -> 审核 -> 测试 -> 写入 -> 编译 -> [自动修复循环]）
     */
    private void executeFullWorkflow(TaskContext context) {
        int totalSteps = parallelCodegen ? 9 : 10;
        int step = 0;

        // Step 1: 多模态解析
        step++;
        executeStep(context, "多模态需求解析", "MultiModalParser", step, totalSteps,
                () -> multiModalParserAgent.parse(context));

        // Step 2: 工程分析
        step++;
        executeStep(context, "工程结构分析", "ProjectAnalysis", step, totalSteps,
                () -> projectAnalysisAgent.analyze(context));

        // Step 3: 架构设计
        step++;
        executeStep(context, "架构方案设计", "Architect", step, totalSteps,
                () -> architectAgent.design(context));

        // Step 4 & 5: 代码生成（支持并行）
        if (parallelCodegen) {
            step++;
            executeStepParallel(context, "前后端代码并行生成", step, totalSteps);
        } else {
            step++;
            executeStep(context, "后端代码生成", "JavaBackendEngineer", step, totalSteps,
                    () -> javaBackendEngineerAgent.generate(context));
            step++;
            executeStep(context, "前端代码生成", "FrontendEngineer", step, totalSteps,
                    () -> frontendEngineerAgent.generate(context));
        }

        // Step 6: 代码审核（支持暂停等待用户确认）
        step++;
        executeCodeReviewStep(context, step, totalSteps);

        // Step 7: 测试代码生成
        step++;
        executeStep(context, "测试代码生成", "TestGenerator", step, totalSteps,
                () -> testGeneratorAgent.generateTests(context));

        // Step 8: 文件落地
        step++;
        executeStep(context, "文件写入", "FileSystem", step, totalSteps,
                () -> fileSystemAgent.writeFiles(context));

        // Step 9: 编译验证（带自动修复循环）
        step++;
        executeCompileWithAutoFix(context, step, totalSteps);
    }

    /**
     * 编译验证 + 自动修复循环
     * <p>
     * 流程：编译验证 -> 失败 -> 精准定位错误 -> 工程师修正代码 -> 重新写入 -> 重新编译
     * 最多重试 compileFixMaxRetries 次（默认 3 次）
     * </p>
     */
    private void executeCompileWithAutoFix(TaskContext context, int stepNum, int totalSteps) {
        String backendPath = Path.of(context.getProjectPath(), "backend").toString();
        String frontendPath = Path.of(context.getProjectPath(), "frontend").toString();

        log.info("编译验证路径：backend={}, frontend={}", backendPath, frontendPath);

        for (int attempt = 0; attempt <= compileFixMaxRetries; attempt++) {
            String stepName;
            if (attempt == 0) {
                stepName = "编译验证 (" + compileValidatorAgent.getCurrentMode() + ")";
            } else {
                stepName = String.format("自动修复第 %d/%d 轮 -> 重新编译", attempt, compileFixMaxRetries);
                context.setStatus(TaskStatus.RETRYING);
            }

            TaskStep compileStep = new TaskStep(stepName, "CompileValidator");
            context.addStep(compileStep);
            compileStep.start();

            String progressInfo = String.format("Step %d/%d", stepNum, totalSteps);
            notificationService.sendProgress(context.getTaskId(), stepName, "RUNNING", progressInfo);
            log.info("步骤开始: [{}/{}] {} (第 {} 次尝试)", stepNum, totalSteps, stepName, attempt + 1);

            try {
                // 执行编译
                CompileResult backendResult = compileValidatorAgent.validate(backendPath, ProjectType.BACKEND);
                CompileResult frontendResult = compileValidatorAgent.validate(frontendPath, ProjectType.FRONTEND);

                boolean backendSuccess = backendResult.isSuccess();
                boolean frontendSuccess = frontendResult.isSuccess();

                if (backendSuccess && frontendSuccess) {
                    // 编译成功
                    compileStep.complete("编译验证通过");
                    notificationService.sendProgress(context.getTaskId(), stepName, "COMPLETED", progressInfo);
                    notificationService.sendMessage(context.getTaskId(), "success",
                            attempt == 0 ? "编译验证通过！" : String.format("编译验证通过！（经过 %d 轮自动修复）", attempt));
                    log.info("编译验证通过: taskId={}, 尝试次数={}", context.getTaskId(), attempt + 1);
                    context.setStatus(TaskStatus.RUNNING);
                    return; // 编译成功，退出循环
                }

                // 编译失败，收集错误信息
                StringBuilder errorInfo = new StringBuilder();
                if (!backendSuccess) {
                    errorInfo.append("=== 后端编译错误 ===\n");
                    errorInfo.append(backendResult.getOutput() != null ? backendResult.getOutput() : "未知错误");
                    if (backendResult.getAiFixSuggestion() != null) {
                        errorInfo.append("\nAI 修复建议:\n").append(backendResult.getAiFixSuggestion());
                    }
                    errorInfo.append("\n\n");
                }
                if (!frontendSuccess) {
                    errorInfo.append("=== 前端编译错误 ===\n");
                    errorInfo.append(frontendResult.getOutput() != null ? frontendResult.getOutput() : "未知错误");
                    if (frontendResult.getAiFixSuggestion() != null) {
                        errorInfo.append("\nAI 修复建议:\n").append(frontendResult.getAiFixSuggestion());
                    }
                    errorInfo.append("\n\n");
                }

                String errorString = errorInfo.toString();

                // 如果已达最大重试次数，记录失败信息并终止
                if (attempt >= compileFixMaxRetries) {
                    compileStep.fail("编译验证失败，已达最大修复次数 (" + compileFixMaxRetries + ")");
                    notificationService.sendProgress(context.getTaskId(), stepName, "FAILED", progressInfo);

                    String failMsg = String.format("编译验证失败（已自动修复 %d 次仍未通过）\n\n%s", compileFixMaxRetries, errorString);
                    if (!backendSuccess && backendResult.getEnvironmentRequirements() != null) {
                        failMsg += "\n" + backendResult.getEnvironmentRequirements();
                    }
                    if (!frontendSuccess && frontendResult.getEnvironmentRequirements() != null) {
                        failMsg += "\n" + frontendResult.getEnvironmentRequirements();
                    }
                    notificationService.sendMessage(context.getTaskId(), "error", failMsg);
                    log.error("编译验证最终失败: taskId={}, 已重试 {} 次", context.getTaskId(), compileFixMaxRetries);
                    throw new RuntimeException("编译验证失败（已自动修复 " + compileFixMaxRetries + " 次仍未通过）");
                }

                // 还有重试机会 -> 进入自动修复流程
                compileStep.complete("编译失败，开始第 " + (attempt + 1) + " 轮自动修复");
                notificationService.sendProgress(context.getTaskId(), stepName, "COMPLETED", progressInfo);

                String fixMsg = String.format("编译失败，启动第 %d/%d 轮自动修复...\n%s",
                        attempt + 1, compileFixMaxRetries, errorString);
                notificationService.sendMessage(context.getTaskId(), "warning", fixMsg);
                auditLogService.logTaskOperation(context.getTaskId(), "COMPILE_FIX_RETRY",
                        "第 " + (attempt + 1) + " 轮自动修复");

                log.info("编译失败，进入自动修复流程: taskId={}, 第 {} 轮", context.getTaskId(), attempt + 1);

                // ---- 自动修复流程 ----
                // Step A: 定位错误文件并调用对应工程师修复代码
                if (!backendSuccess) {
                    TaskStep fixBackendStep = new TaskStep("后端代码自动修复（第 " + (attempt + 1) + " 轮）", "JavaBackendEngineer");
                    context.addStep(fixBackendStep);
                    fixBackendStep.start();
                    notificationService.sendProgress(context.getTaskId(), fixBackendStep.getStepName(), "RUNNING", "自动修复中");

                    try {
                        javaBackendEngineerAgent.fixCode(context, errorString);
                        fixBackendStep.complete("后端代码修复完成");
                        notificationService.sendProgress(context.getTaskId(), fixBackendStep.getStepName(), "COMPLETED", "自动修复中");
                        log.info("后端代码自动修复完成: taskId={}", context.getTaskId());
                    } catch (Exception e) {
                        fixBackendStep.fail("后端代码修复失败: " + e.getMessage());
                        notificationService.sendProgress(context.getTaskId(), fixBackendStep.getStepName(), "FAILED", "自动修复中");
                        log.error("后端代码自动修复失败: taskId={}", context.getTaskId(), e);
                    }
                }

                if (!frontendSuccess) {
                    TaskStep fixFrontendStep = new TaskStep("前端代码自动修复（第 " + (attempt + 1) + " 轮）", "FrontendEngineer");
                    context.addStep(fixFrontendStep);
                    fixFrontendStep.start();
                    notificationService.sendProgress(context.getTaskId(), fixFrontendStep.getStepName(), "RUNNING", "自动修复中");

                    try {
                        frontendEngineerAgent.fixCode(context, errorString);
                        fixFrontendStep.complete("前端代码修复完成");
                        notificationService.sendProgress(context.getTaskId(), fixFrontendStep.getStepName(), "COMPLETED", "自动修复中");
                        log.info("前端代码自动修复完成: taskId={}", context.getTaskId());
                    } catch (Exception e) {
                        fixFrontendStep.fail("前端代码修复失败: " + e.getMessage());
                        notificationService.sendProgress(context.getTaskId(), fixFrontendStep.getStepName(), "FAILED", "自动修复中");
                        log.error("前端代码自动修复失败: taskId={}", context.getTaskId(), e);
                    }
                }

                // Step B: 重新写入修复后的文件
                TaskStep rewriteStep = new TaskStep("重新写入修复后的文件（第 " + (attempt + 1) + " 轮）", "FileSystem");
                context.addStep(rewriteStep);
                rewriteStep.start();
                notificationService.sendProgress(context.getTaskId(), rewriteStep.getStepName(), "RUNNING", "重新写入");

                try {
                    fileSystemAgent.writeFiles(context);
                    rewriteStep.complete("文件重新写入完成");
                    notificationService.sendProgress(context.getTaskId(), rewriteStep.getStepName(), "COMPLETED", "重新写入");
                    log.info("修复后文件重新写入完成: taskId={}", context.getTaskId());
                } catch (Exception e) {
                    rewriteStep.fail("文件重新写入失败: " + e.getMessage());
                    notificationService.sendProgress(context.getTaskId(), rewriteStep.getStepName(), "FAILED", "重新写入");
                    log.error("修复后文件重新写入失败: taskId={}", context.getTaskId(), e);
                }

                // Step C: 继续循环 -> 重新编译（循环回到 for 的下一次迭代）
                log.info("自动修复第 {} 轮完成，准备重新编译验证", attempt + 1);

            } catch (RuntimeException e) {
                // 如果是最终失败的异常，直接抛出
                if (e.getMessage() != null && e.getMessage().contains("已自动修复")) {
                    throw e;
                }
                // 其他运行时异常
                compileStep.fail(e.getMessage());
                notificationService.sendProgress(context.getTaskId(), stepName, "FAILED", 
                        String.format("Step %d/%d", stepNum, totalSteps));
                throw e;
            }
        }
    }

    /**
     * 仅代码生成工作流（跳过分析和编译验证）
     */
    private void executeCodeOnlyWorkflow(TaskContext context) {
        int totalSteps = 5;

        executeStep(context, "多模态需求解析", "MultiModalParser", 1, totalSteps,
                () -> multiModalParserAgent.parse(context));

        executeStep(context, "架构方案设计", "Architect", 2, totalSteps,
                () -> architectAgent.design(context));

        if (parallelCodegen) {
            executeStepParallel(context, "前后端代码并行生成", 3, totalSteps);
        } else {
            executeStep(context, "后端代码生成", "JavaBackendEngineer", 3, totalSteps,
                    () -> javaBackendEngineerAgent.generate(context));
            executeStep(context, "前端代码生成", "FrontendEngineer", 4, totalSteps,
                    () -> frontendEngineerAgent.generate(context));
        }

        executeCodeReviewStep(context, 4, totalSteps);

        executeStep(context, "文件写入", "FileSystem", 5, totalSteps,
                () -> fileSystemAgent.writeFiles(context));
    }

    /**
     * 快速原型工作流（最精简流程）
     */
    private void executeQuickPrototypeWorkflow(TaskContext context) {
        int totalSteps = 3;

        executeStep(context, "多模态需求解析", "MultiModalParser", 1, totalSteps,
                () -> multiModalParserAgent.parse(context));

        if (parallelCodegen) {
            executeStepParallel(context, "前后端代码并行生成", 2, totalSteps);
        } else {
            executeStep(context, "后端代码生成", "JavaBackendEngineer", 2, totalSteps,
                    () -> javaBackendEngineerAgent.generate(context));
            executeStep(context, "前端代码生成", "FrontendEngineer", 2, totalSteps,
                    () -> frontendEngineerAgent.generate(context));
        }

        executeStep(context, "文件写入", "FileSystem", 3, totalSteps,
                () -> fileSystemAgent.writeFiles(context));
    }

    /**
     * 并行执行前后端代码生成
     */
    private void executeStepParallel(TaskContext context, String stepName, int stepNum, int totalSteps) {
        TaskStep step = new TaskStep(stepName, "ParallelCodegen");
        context.addStep(step);
        step.start();

        notificationService.sendProgress(context.getTaskId(), stepName, "RUNNING",
                String.format("Step %d/%d", stepNum, totalSteps));

        log.info("并行代码生成开始: [{}/{}] {}", stepNum, totalSteps, stepName);

        try {
            Future<?> backendFuture = codegenExecutor.submit(() -> {
                log.info("后端代码生成（并行）开始");
                javaBackendEngineerAgent.generate(context);
                log.info("后端代码生成（并行）完成");
            });

            Future<?> frontendFuture = codegenExecutor.submit(() -> {
                log.info("前端代码生成（并行）开始");
                frontendEngineerAgent.generate(context);
                log.info("前端代码生成（并行）完成");
            });

            // 等待两者完成（超时 10 分钟）
            backendFuture.get(10, TimeUnit.MINUTES);
            frontendFuture.get(10, TimeUnit.MINUTES);

            step.complete("前后端代码并行生成完成");
            notificationService.sendProgress(context.getTaskId(), stepName, "COMPLETED",
                    String.format("Step %d/%d", stepNum, totalSteps));
            log.info("并行代码生成完成: [{}/{}]", stepNum, totalSteps);

        } catch (TimeoutException e) {
            step.fail("代码生成超时");
            throw new RuntimeException("并行代码生成超时（10分钟）", e);
        } catch (ExecutionException e) {
            step.fail(e.getCause().getMessage());
            throw new RuntimeException("代码生成失败: " + e.getCause().getMessage(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            step.fail("代码生成被中断");
            throw new RuntimeException("代码生成被中断", e);
        }
    }

    /**
     * 资源预检
     */
    private void preCheckResources(TaskContext context) {
        List<String> warnings = resourceMonitorService.checkResources();
        if (!warnings.isEmpty()) {
            String warningMsg = "资源告警:\n" + String.join("\n", warnings);
            notificationService.sendMessage(context.getTaskId(), "warning", warningMsg);
            log.warn("资源告警: {}", warnings);
        }

        try {
            resourceMonitorService.ensureSufficientResources();
        } catch (IllegalStateException e) {
            notificationService.sendMessage(context.getTaskId(), "error", e.getMessage());
            throw new RuntimeException(e.getMessage());
        }
    }

    /**
     * 执行单个步骤（含进度推送）
     */
    private void executeStep(TaskContext context, String stepName, String agentName,
                              int stepNum, int totalSteps, Runnable action) {
        TaskStep step = new TaskStep(stepName, agentName);
        context.addStep(step);
        step.start();

        String progressInfo = String.format("Step %d/%d", stepNum, totalSteps);
        notificationService.sendProgress(context.getTaskId(), stepName, "RUNNING", progressInfo);
        log.info("步骤开始: [{}/{}] {}", stepNum, totalSteps, stepName);

        try {
            action.run();
            step.complete("完成");
            notificationService.sendProgress(context.getTaskId(), stepName, "COMPLETED", progressInfo);
            log.info("步骤完成: [{}/{}] {}", stepNum, totalSteps, stepName);
        } catch (Exception e) {
            step.fail(e.getMessage());
            notificationService.sendProgress(context.getTaskId(), stepName, "FAILED", progressInfo);
            log.error("步骤失败: [{}/{}] {} - {}", stepNum, totalSteps, stepName, e.getMessage());
            throw new RuntimeException("步骤 [" + stepName + "] 执行失败: " + e.getMessage(), e);
        }
    }

    /**
     * 执行代码审核步骤（支持安全风险暂停等待用户确认）
     */
    private void executeCodeReviewStep(TaskContext context, int stepNum, int totalSteps) {
        String stepName = "代码质量审核";
        TaskStep step = new TaskStep(stepName, "CodeReview");
        context.addStep(step);
        step.start();

        String progressInfo = String.format("Step %d/%d", stepNum, totalSteps);
        notificationService.sendProgress(context.getTaskId(), stepName, "RUNNING", progressInfo);
        log.info("步骤开始: [{}/{}] {}", stepNum, totalSteps, stepName);

        try {
            CodeReviewAgent.ReviewResult result = codeReviewAgent.review(context);

            if (result.hasCriticalIssues()) {
                // 发现安全风险，暂停等待用户确认
                String confirmMsg = "代码审核发现安全风险，需要您确认：\n" + result.getCriticalIssueDetails()
                        + "\n请选择：[继续执行] 忽略风险继续 / [取消任务] 终止工作流";

                log.info("代码审核发现安全风险，等待用户确认: taskId={}", context.getTaskId());
                notificationService.sendMessage(context.getTaskId(), "warning", confirmMsg);
                step.setMessage("等待用户确认安全风险...");
                notificationService.sendProgress(context.getTaskId(), stepName, "WAITING_CONFIRMATION", progressInfo);

                // 暂停工作流，等待用户确认（超时10分钟）
                Boolean confirmed = context.waitForConfirmation(confirmMsg, "SECURITY_REVIEW", 600_000);

                if (confirmed == null) {
                    // 超时
                    step.fail("用户确认超时");
                    notificationService.sendProgress(context.getTaskId(), stepName, "FAILED", progressInfo);
                    throw new RuntimeException("代码审核确认超时（10分钟），工作流终止");
                } else if (!confirmed) {
                    // 用户取消
                    step.fail("用户取消：存在安全风险");
                    notificationService.sendProgress(context.getTaskId(), stepName, "FAILED", progressInfo);
                    notificationService.sendMessage(context.getTaskId(), "info", "用户已取消任务，工作流终止");
                    throw new RuntimeException("用户取消：代码存在安全风险");
                } else {
                    // 用户确认继续
                    log.info("用户确认继续执行: taskId={}", context.getTaskId());
                    notificationService.sendMessage(context.getTaskId(), "info", "用户已确认，继续执行后续步骤...");
                    step.complete("审核完成（用户已确认安全风险）");
                    notificationService.sendProgress(context.getTaskId(), stepName, "COMPLETED", progressInfo);
                }
            } else {
                step.complete("审核通过: " + result.getSummary());
                notificationService.sendProgress(context.getTaskId(), stepName, "COMPLETED", progressInfo);
            }

            log.info("步骤完成: [{}/{}] {}", stepNum, totalSteps, stepName);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            step.fail(e.getMessage());
            notificationService.sendProgress(context.getTaskId(), stepName, "FAILED", progressInfo);
            log.error("步骤失败: [{}/{}] {} - {}", stepNum, totalSteps, stepName, e.getMessage());
            throw new RuntimeException("步骤 [" + stepName + "] 执行失败: " + e.getMessage(), e);
        }
    }

    /**
     * 获取支持的工作流模式列表
     */
    public List<WorkflowMode> getSupportedModes() {
        return List.of(
                new WorkflowMode("full", "全流程", "完整工作流：解析->分析->架构->编码->审核->测试->写入->编译->自动修复"),
                new WorkflowMode("code-only", "仅代码生成", "精简流程：解析->架构->编码->审核->写入"),
                new WorkflowMode("quick-prototype", "快速原型", "最快流程：解析->编码->写入")
        );
    }

    /**
     * 获取当前默认工作流模式
     */
    public String getDefaultMode() {
        return defaultWorkflowMode;
    }

    public record WorkflowMode(String id, String name, String description) {}
}
