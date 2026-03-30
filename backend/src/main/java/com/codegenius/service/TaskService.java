package com.codegenius.service;

import com.codegenius.agent.EnvironmentDetector;
import com.codegenius.agent.UserInteractionAgent;
import com.codegenius.model.CompileMode;
import com.codegenius.model.TaskContext;
import com.codegenius.model.TaskStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 任务管理核心服务
 * <p>
 * 负责任务的创建、存储、状态查询和用户确认。
 * 工作流执行委托给 TaskAsyncExecutor。
 * </p>
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);

    private final TaskAsyncExecutor taskAsyncExecutor;
    private final EnvironmentDetector environmentDetector;
    private final UserInteractionAgent userInteractionAgent;
    private final AuditLogService auditLogService;

    @Value("${workspace.path}")
    private String workspacePath;

    /** 任务缓存 */
    private final Map<String, TaskContext> taskStore = new ConcurrentHashMap<>();

    public TaskService(TaskAsyncExecutor taskAsyncExecutor,
                       EnvironmentDetector environmentDetector,
                       UserInteractionAgent userInteractionAgent,
                       AuditLogService auditLogService) {
        this.taskAsyncExecutor = taskAsyncExecutor;
        this.environmentDetector = environmentDetector;
        this.userInteractionAgent = userInteractionAgent;
        this.auditLogService = auditLogService;
    }

    /**
     * 创建并启动任务（使用默认工作流模式）
     */
    public TaskContext createTask(String requirement, String projectPath, List<String> filePaths) {
        return createTask(requirement, projectPath, filePaths, null);
    }

    /**
     * 创建并启动任务
     * 立即返回任务上下文，工作流在后台异步执行
     */
    public TaskContext createTask(String requirement, String projectPath,
                                  List<String> filePaths, String workflowMode) {
        TaskContext context = new TaskContext();
        context.setRequirement(requirement);
        
        // 如果 projectPath 为空，使用配置文件中的工作空间路径
        if (projectPath == null || projectPath.isBlank()) {
            context.setProjectPath(workspacePath);
            log.info("未指定项目路径，使用工作空间路径：{}", workspacePath);
        } else {
            context.setProjectPath(projectPath);
        }
        
        context.setCompileMode(environmentDetector.getDetectedMode());

        // 设置上传的附件路径
        if (filePaths != null && !filePaths.isEmpty()) {
            context.setUploadedFilePaths(filePaths);
        }

        taskStore.put(context.getTaskId(), context);

        String mode = (workflowMode != null && !workflowMode.isBlank()) ? workflowMode : "full";

        auditLogService.logTaskOperation(context.getTaskId(), "CREATE",
                String.format("requirement=%d chars, mode=%s, projectPath=%s", 
                    requirement.length(), mode, context.getProjectPath()));

        // 通过独立 Service 异步执行，确保 @Async 代理生效
        taskAsyncExecutor.executeAsync(context, mode);

        return context;
    }

    /**
     * 查询任务状态
     */
    public TaskContext getTask(String taskId) {
        return taskStore.get(taskId);
    }

    /**
     * 用户确认（继续或取消工作流）
     */
    public boolean confirmTask(String taskId, boolean confirmed) {
        TaskContext context = taskStore.get(taskId);
        if (context == null) {
            return false;
        }
        if (context.getStatus() != TaskStatus.WAITING_CONFIRMATION) {
            log.warn("任务不在等待确认状态: taskId={}, status={}", taskId, context.getStatus());
            return false;
        }
        log.info("用户确认: taskId={}, confirmed={}", taskId, confirmed);
        context.submitConfirmation(confirmed);
        return true;
    }

    /**
     * 获取环境信息
     */
    public Map<String, Object> getEnvironmentInfo() {
        CompileMode mode = environmentDetector.getDetectedMode();
        Map<String, Object> info = new ConcurrentHashMap<>();
        info.put("compileMode", mode.name());
        info.put("dockerAvailable", environmentDetector.isDockerAvailable());
        info.put("dockerVersion", environmentDetector.getDockerVersion() != null
                ? environmentDetector.getDockerVersion()
                : "N/A");
        info.put("compileModeMessage", userInteractionAgent.getCompileModeMessage());

        String envTip = userInteractionAgent.getEnvironmentTip();
        if (envTip != null) {
            info.put("environmentTip", envTip);
        }

        return info;
    }
}
