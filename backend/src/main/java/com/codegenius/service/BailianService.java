package com.codegenius.service;

import com.alibaba.dashscope.aigc.generation.Generation;
import com.alibaba.dashscope.aigc.generation.GenerationParam;
import com.alibaba.dashscope.aigc.generation.GenerationResult;
import com.alibaba.dashscope.aigc.multimodalconversation.MultiModalConversation;
import com.alibaba.dashscope.aigc.multimodalconversation.MultiModalConversationParam;
import com.alibaba.dashscope.aigc.multimodalconversation.MultiModalConversationResult;
import com.alibaba.dashscope.common.Message;
import com.alibaba.dashscope.common.MultiModalMessage;
import com.alibaba.dashscope.common.Role;
import com.alibaba.dashscope.exception.InputRequiredException;
import com.alibaba.dashscope.exception.NoApiKeyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.util.*;

/**
 * 百炼 DashScope API 调用基础服务
 * <p>
 * 封装通义千问系列模型的调用逻辑，供各 Agent 使用。
 * 支持文本生成（qwen-max / qwen-code）和多模态（qwen-vl-max）。
 * 增强功能：
 * - API 调用超时自动重试（指数退避）
 * - 可配置最大重试次数
 * </p>
 */
@Service
public class BailianService {

    private static final Logger log = LoggerFactory.getLogger(BailianService.class);

    @Value("${bailei.api-key:sk-xxx}")
    private String apiKey;

    /** API 调用最大重试次数 */
    @Value("${bailei.max-retries:3}")
    private int maxRetries;

    /** 重试初始等待时间（毫秒） */
    @Value("${bailei.retry-initial-delay-ms:3000}")
    private long retryInitialDelayMs;

    /**
     * 调用文本生成模型（通用对话），带超时重试机制
     *
     * @param model       模型名称（如 qwen-max, qwen-coder）
     * @param systemPrompt 系统提示词
     * @param userPrompt   用户提示词
     * @return 模型生成的文本
     */
    public String callGeneration(String model, String systemPrompt, String userPrompt) {
        log.info("调用文本生成模型: model={}, promptLength={}", model, userPrompt.length());

        Exception lastException = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                if (attempt > 0) {
                    long delayMs = retryInitialDelayMs * (long) Math.pow(2, attempt - 1);
                    log.warn("模型调用重试: model={}, 第 {}/{} 次, 等待 {}ms", model, attempt, maxRetries, delayMs);
                    Thread.sleep(delayMs);
                }

                Generation generation = new Generation();

                Message systemMsg = Message.builder()
                        .role(Role.SYSTEM.getValue())
                        .content(systemPrompt)
                        .build();

                Message userMsg = Message.builder()
                        .role(Role.USER.getValue())
                        .content(userPrompt)
                        .build();

                GenerationParam param = GenerationParam.builder()
                        .apiKey(apiKey)
                        .model(model)
                        .messages(Arrays.asList(systemMsg, userMsg))
                        .resultFormat(GenerationParam.ResultFormat.MESSAGE)
                        .topP(0.8)
                        .build();

                GenerationResult result = generation.call(param);

                String content = result.getOutput().getChoices().get(0).getMessage().getContent();
                log.info("文本生成完成: model={}, outputLength={}, attempts={}", model, content.length(), attempt + 1);
                return content;

            } catch (NoApiKeyException e) {
                log.error("百炼 API Key 未配置或无效", e);
                throw new RuntimeException("百炼 API Key 未配置，请在 application.yaml 中设置 bailei.api-key", e);
            } catch (InputRequiredException e) {
                log.error("输入参数缺失", e);
                throw new RuntimeException("模型调用输入参数缺失: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("模型调用重试被中断", e);
            } catch (Exception e) {
                lastException = e;
                String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                boolean isRetryable = isRetryableError(errorMsg);

                if (isRetryable && attempt < maxRetries) {
                    log.warn("模型调用失败（可重试）: model={}, attempt={}/{}, error={}",
                            model, attempt + 1, maxRetries + 1, errorMsg);
                } else if (isRetryable) {
                    log.error("模型调用失败（已耗尽重试次数）: model={}, attempts={}", model, attempt + 1, e);
                } else {
                    // 不可重试的错误，直接抛出
                    log.error("模型调用失败（不可重试）: model={}", model, e);
                    throw new RuntimeException("模型调用失败: " + errorMsg, e);
                }
            }
        }

        // 所有重试都失败
        String finalErrorMsg = lastException != null ? lastException.getMessage() : "未知错误";
        throw new RuntimeException(
                String.format("模型调用失败（已重试 %d 次）: %s", maxRetries, finalErrorMsg), lastException);
    }

    /**
     * 调用多模态视觉模型（图片识别），带超时重试机制
     *
     * @param model     模型名称（如 qwen-vl-max）
     * @param imageFile 图片文件
     * @param prompt    识别提示词
     * @return 识别结果文本
     */
    public String callVision(String model, File imageFile, String prompt) {
        log.info("调用多模态模型: model={}, file={}", model, imageFile.getName());

        Exception lastException = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                if (attempt > 0) {
                    long delayMs = retryInitialDelayMs * (long) Math.pow(2, attempt - 1);
                    log.warn("多模态模型调用重试: model={}, 第 {}/{} 次, 等待 {}ms", model, attempt, maxRetries, delayMs);
                    Thread.sleep(delayMs);
                }

                MultiModalConversation conversation = new MultiModalConversation();

                // 将图片转为 Base64
                byte[] imageBytes = Files.readAllBytes(imageFile.toPath());
                String base64Image = Base64.getEncoder().encodeToString(imageBytes);
                String mimeType = detectMimeType(imageFile.getName());
                String imageDataUrl = "data:" + mimeType + ";base64," + base64Image;

                // 构建多模态消息
                Map<String, Object> imageContent = new HashMap<>();
                imageContent.put("image", imageDataUrl);

                Map<String, Object> textContent = new HashMap<>();
                textContent.put("text", prompt);

                MultiModalMessage userMessage = MultiModalMessage.builder()
                        .role(Role.USER.getValue())
                        .content(Arrays.asList(imageContent, textContent))
                        .build();

                MultiModalConversationParam param = MultiModalConversationParam.builder()
                        .apiKey(apiKey)
                        .model(model)
                        .message(userMessage)
                        .build();

                MultiModalConversationResult result = conversation.call(param);

                String content = result.getOutput().getChoices().get(0).getMessage().getContent().get(0).get("text").toString();
                log.info("多模态识别完成: model={}, outputLength={}, attempts={}", model, content.length(), attempt + 1);
                return content;

            } catch (NoApiKeyException e) {
                log.error("百炼 API Key 未配置或无效", e);
                throw new RuntimeException("百炼 API Key 未配置，请在 application.yaml 中设置 bailei.api-key", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("多模态模型调用重试被中断", e);
            } catch (Exception e) {
                lastException = e;
                String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                boolean isRetryable = isRetryableError(errorMsg);

                if (isRetryable && attempt < maxRetries) {
                    log.warn("多模态模型调用失败（可重试）: model={}, attempt={}/{}, error={}",
                            model, attempt + 1, maxRetries + 1, errorMsg);
                } else {
                    log.error("多模态模型调用失败: model={}, file={}, attempts={}",
                            model, imageFile.getName(), attempt + 1, e);
                    if (!isRetryable) {
                        throw new RuntimeException("多模态模型调用失败: " + errorMsg, e);
                    }
                }
            }
        }

        String finalErrorMsg = lastException != null ? lastException.getMessage() : "未知错误";
        throw new RuntimeException(
                String.format("多模态模型调用失败（已重试 %d 次）: %s", maxRetries, finalErrorMsg), lastException);
    }

    /**
     * 判断错误是否可重试
     * 超时、服务器内部错误、限流等属于可重试错误
     */
    private boolean isRetryableError(String errorMessage) {
        if (errorMessage == null) {
            return true;
        }
        String lower = errorMessage.toLowerCase();
        return lower.contains("timeout") ||
                lower.contains("timed out") ||
                lower.contains("requesttimeout") ||
                lower.contains("statuscode\":500") ||
                lower.contains("statuscode\":502") ||
                lower.contains("statuscode\":503") ||
                lower.contains("statuscode\":429") ||
                lower.contains("rate limit") ||
                lower.contains("throttl") ||
                lower.contains("too many request") ||
                lower.contains("connection reset") ||
                lower.contains("connection refused") ||
                lower.contains("connect timed out") ||
                lower.contains("read timed out") ||
                lower.contains("server error") ||
                lower.contains("internal server error") ||
                lower.contains("service unavailable") ||
                lower.contains("bad gateway");
    }

    /**
     * 根据文件扩展名检测 MIME 类型
     */
    private String detectMimeType(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".bmp")) return "image/bmp";
        if (lower.endsWith(".webp")) return "image/webp";
        return "image/jpeg";
    }
}
