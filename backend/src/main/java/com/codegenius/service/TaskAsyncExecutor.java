package com.codegenius.service;

import com.codegenius.agent.UserInteractionAgent;
import com.codegenius.agent.WorkflowCoordinatorAgent;
import com.codegenius.model.TaskContext;
import com.codegenius.model.TaskStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 任务异步执行器
 * <p>
 * 独立 Service 解决 @Async 自调用不经过代理的问题。
 * </p>
 */
@Service
public class TaskAsyncExecutor {

    private static final Logger log = LoggerFactory.getLogger(TaskAsyncExecutor.class);

    private final WorkflowCoordinatorAgent workflowCoordinator;
    private final UserInteractionAgent userInteractionAgent;
    private final WebSocketNotificationService notificationService;

    public TaskAsyncExecutor(WorkflowCoordinatorAgent workflowCoordinator,
                             UserInteractionAgent userInteractionAgent,
                             WebSocketNotificationService notificationService) {
        this.workflowCoordinator = workflowCoordinator;
        this.userInteractionAgent = userInteractionAgent;
        this.notificationService = notificationService;
    }

    @Async("taskExecutor")
    public void executeAsync(TaskContext context, String workflowMode) {
        log.info("异步任务启动: taskId={}, mode={}", context.getTaskId(), workflowMode);

        // 推送编译模式提示
        notificationService.sendMessage(context.getTaskId(), "info",
                userInteractionAgent.getCompileModeMessage());

        // 如果是本地模式，推送环境提示
        String envTip = userInteractionAgent.getEnvironmentTip();
        if (envTip != null) {
            notificationService.sendMessage(context.getTaskId(), "warning", envTip);
        }

        try {
            workflowCoordinator.execute(context, workflowMode);

            if (context.getStatus() == TaskStatus.COMPLETED) {
                String summary = userInteractionAgent.generateSummary(context);
                notificationService.sendMessage(context.getTaskId(), "success", summary);
            }
        } catch (Exception e) {
            log.error("任务执行失败: taskId={}", context.getTaskId(), e);
            context.setStatus(TaskStatus.FAILED);
            notificationService.sendMessage(context.getTaskId(), "error",
                    "任务执行失败: " + e.getMessage());
        }
    }
}
