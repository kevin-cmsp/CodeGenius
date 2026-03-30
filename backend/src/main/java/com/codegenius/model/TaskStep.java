package com.codegenius.model;

import java.time.LocalDateTime;

/**
 * 任务步骤
 */
public class TaskStep {

    private String stepName;
    private String agentName;
    private TaskStatus status;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime endTime;

    public TaskStep() {
        this.status = TaskStatus.PENDING;
    }

    public TaskStep(String stepName, String agentName) {
        this.stepName = stepName;
        this.agentName = agentName;
        this.status = TaskStatus.PENDING;
    }

    public void start() {
        this.status = TaskStatus.RUNNING;
        this.startTime = LocalDateTime.now();
    }

    public void complete(String message) {
        this.status = TaskStatus.COMPLETED;
        this.message = message;
        this.endTime = LocalDateTime.now();
    }

    public void fail(String message) {
        this.status = TaskStatus.FAILED;
        this.message = message;
        this.endTime = LocalDateTime.now();
    }

    // Getters and Setters
    public String getStepName() { return stepName; }
    public void setStepName(String stepName) { this.stepName = stepName; }
    public String getAgentName() { return agentName; }
    public void setAgentName(String agentName) { this.agentName = agentName; }
    public TaskStatus getStatus() { return status; }
    public void setStatus(TaskStatus status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public LocalDateTime getStartTime() { return startTime; }
    public LocalDateTime getEndTime() { return endTime; }
}
