package com.codegenius.model;

/**
 * 任务状态枚举
 */
public enum TaskStatus {
    /** 等待执行 */
    PENDING,
    /** 执行中 */
    RUNNING,
    /** 已完成 */
    COMPLETED,
    /** 失败 */
    FAILED,
    /** 重试中 */
    RETRYING,
    /** 等待用户确认 */
    WAITING_CONFIRMATION
}
