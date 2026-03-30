package com.codegenius.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 任务执行上下文
 */
public class TaskContext {

    private String taskId;
    private String requirement;
    private String enhancedRequirement;
    private String projectPath;
    private ProjectType projectType;
    private CompileMode compileMode;
    private TaskStatus status;
    private List<TaskStep> steps;
    private List<FileChange> fileChanges;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 架构方案（由 ArchitectAgent 生成） */
    private String architecturePlan;

    /** 生成的文件内容：filePath -> content */
    private Map<String, String> generatedFiles;

    /** 用户上传的附件路径列表 */
    private List<String> uploadedFilePaths;

    /** 工程分析结果 */
    private Map<String, Object> projectAnalysis;

    /** 等待用户确认的消息 */
    private String confirmationMessage;

    /** 等待用户确认的类型（如 SECURITY_REVIEW） */
    private String confirmationType;

    /** 用于暂停/恢复工作流的锁 */
    @JsonIgnore
    private transient final Object confirmationLock = new Object();

    /** 用户确认结果：true=继续，false=取消 */
    private volatile Boolean confirmationResult;

    public TaskContext() {
        this.taskId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        this.status = TaskStatus.PENDING;
        this.steps = new ArrayList<>();
        this.fileChanges = new ArrayList<>();
        this.generatedFiles = new HashMap<>();
        this.uploadedFilePaths = new ArrayList<>();
        this.projectAnalysis = new HashMap<>();
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    public void addStep(TaskStep step) {
        this.steps.add(step);
        this.updatedAt = LocalDateTime.now();
    }

    public void addFileChange(FileChange change) {
        this.fileChanges.add(change);
        this.updatedAt = LocalDateTime.now();
    }

    public void putGeneratedFile(String filePath, String content) {
        this.generatedFiles.put(filePath, content);
        this.updatedAt = LocalDateTime.now();
    }

    // Getters and Setters
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    public String getRequirement() { return requirement; }
    public void setRequirement(String requirement) { this.requirement = requirement; }
    public String getEnhancedRequirement() { return enhancedRequirement; }
    public void setEnhancedRequirement(String enhancedRequirement) { this.enhancedRequirement = enhancedRequirement; }
    public String getProjectPath() { return projectPath; }
    public void setProjectPath(String projectPath) { this.projectPath = projectPath; }
    public ProjectType getProjectType() { return projectType; }
    public void setProjectType(ProjectType projectType) { this.projectType = projectType; }
    public CompileMode getCompileMode() { return compileMode; }
    public void setCompileMode(CompileMode compileMode) { this.compileMode = compileMode; }
    public TaskStatus getStatus() { return status; }
    public void setStatus(TaskStatus status) { this.status = status; this.updatedAt = LocalDateTime.now(); }
    public List<TaskStep> getSteps() { return steps; }
    public void setSteps(List<TaskStep> steps) { this.steps = steps; }
    public List<FileChange> getFileChanges() { return fileChanges; }
    public void setFileChanges(List<FileChange> fileChanges) { this.fileChanges = fileChanges; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public String getArchitecturePlan() { return architecturePlan; }
    public void setArchitecturePlan(String architecturePlan) { this.architecturePlan = architecturePlan; this.updatedAt = LocalDateTime.now(); }
    public Map<String, String> getGeneratedFiles() { return generatedFiles; }
    public void setGeneratedFiles(Map<String, String> generatedFiles) { this.generatedFiles = generatedFiles; }
    public List<String> getUploadedFilePaths() { return uploadedFilePaths; }
    public void setUploadedFilePaths(List<String> uploadedFilePaths) { this.uploadedFilePaths = uploadedFilePaths; }
    public Map<String, Object> getProjectAnalysis() { return projectAnalysis; }
    public void setProjectAnalysis(Map<String, Object> projectAnalysis) { this.projectAnalysis = projectAnalysis; this.updatedAt = LocalDateTime.now(); }

    public String getConfirmationMessage() { return confirmationMessage; }
    public void setConfirmationMessage(String confirmationMessage) { this.confirmationMessage = confirmationMessage; }
    public String getConfirmationType() { return confirmationType; }
    public void setConfirmationType(String confirmationType) { this.confirmationType = confirmationType; }
    public Boolean getConfirmationResult() { return confirmationResult; }
    public void setConfirmationResult(Boolean confirmationResult) { this.confirmationResult = confirmationResult; }
    @JsonIgnore
    public Object getConfirmationLock() { return confirmationLock; }

    /**
     * 暂停工作流等待用户确认
     * @param message 确认消息
     * @param type 确认类型
     * @param timeoutMs 超时毫秒数
     * @return 用户确认结果：true=继续，false=取消，null=超时
     */
    public Boolean waitForConfirmation(String message, String type, long timeoutMs) {
        synchronized (confirmationLock) {
            this.confirmationMessage = message;
            this.confirmationType = type;
            this.confirmationResult = null;
            this.status = TaskStatus.WAITING_CONFIRMATION;
            this.updatedAt = LocalDateTime.now();

            try {
                confirmationLock.wait(timeoutMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        this.confirmationMessage = null;
        this.confirmationType = null;
        this.updatedAt = LocalDateTime.now();
        return this.confirmationResult;
    }

    /**
     * 用户提交确认结果
     */
    public void submitConfirmation(boolean confirmed) {
        this.confirmationResult = confirmed;
        this.status = TaskStatus.RUNNING;
        this.updatedAt = LocalDateTime.now();
        synchronized (confirmationLock) {
            confirmationLock.notifyAll();
        }
    }
}
