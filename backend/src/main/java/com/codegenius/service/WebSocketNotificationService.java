package com.codegenius.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * WebSocket 消息推送服务
 * <p>
 * 向前端实时推送任务进度、编译状态、环境提示等消息。
 * 增强：支持步骤序号（Step N/M）格式推送。
 * </p>
 */
@Service
public class WebSocketNotificationService {

    private static final Logger log = LoggerFactory.getLogger(WebSocketNotificationService.class);

    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketNotificationService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * 推送消息到指定任务频道
     *
     * @param taskId  任务ID
     * @param type    消息类型（info/warning/success/error/progress）
     * @param content 消息内容
     */
    public void sendMessage(String taskId, String type, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("taskId", taskId);
        message.put("type", type);
        message.put("content", content);
        message.put("timestamp", LocalDateTime.now().toString());

        messagingTemplate.convertAndSend("/topic/task/" + taskId, message);
        log.debug("WebSocket 消息推送: taskId={}, type={}", taskId, type);
    }

    /**
     * 推送任务步骤进度（增强版：含步骤序号）
     *
     * @param taskId    任务ID
     * @param stepName  步骤名称
     * @param status    步骤状态
     * @param agentName Agent名称或进度信息（如 "Step 3/8"）
     */
    public void sendProgress(String taskId, String stepName, String status, String agentName) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("taskId", taskId);
        message.put("type", "progress");
        message.put("stepName", stepName);
        message.put("status", status);
        message.put("agentName", agentName);
        message.put("timestamp", LocalDateTime.now().toString());

        messagingTemplate.convertAndSend("/topic/task/" + taskId, message);
        log.debug("进度推送: taskId={}, step={}, status={}, agent={}", taskId, stepName, status, agentName);
    }
}
