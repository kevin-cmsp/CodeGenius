package com.codegenius.model;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 编译结果
 */
public class CompileResult {

    private boolean success;
    private CompileMode mode;
    private ProjectType projectType;
    private String output;
    private List<CompileError> errors;
    private long durationMs;
    private boolean timeout;
    private LocalDateTime timestamp;

    /** 智能修复建议列表 */
    private List<String> fixSuggestions;

    /** AI 生成的修复建议 */
    private String aiFixSuggestion;

    /** 本地环境要求说明（仅在本地编译失败时提供） */
    private String environmentRequirements;

    /** 后端环境具体要求 */
    private String backendRequirements;

    /** 前端环境具体要求 */
    private String frontendRequirements;

    public CompileResult() {
        this.timestamp = LocalDateTime.now();
    }

    public static CompileResult success(CompileMode mode, ProjectType projectType, String output, long durationMs) {
        CompileResult result = new CompileResult();
        result.success = true;
        result.mode = mode;
        result.projectType = projectType;
        result.output = output;
        result.durationMs = durationMs;
        result.timeout = false;
        return result;
    }

    public static CompileResult failure(CompileMode mode, ProjectType projectType, String output,
                                        List<CompileError> errors, long durationMs) {
        CompileResult result = new CompileResult();
        result.success = false;
        result.mode = mode;
        result.projectType = projectType;
        result.output = output;
        result.errors = errors;
        result.durationMs = durationMs;
        result.timeout = false;
        return result;
    }

    public static CompileResult timeout(CompileMode mode, ProjectType projectType) {
        CompileResult result = new CompileResult();
        result.success = false;
        result.mode = mode;
        result.projectType = projectType;
        result.output = "编译超时";
        result.timeout = true;
        return result;
    }

    // Getters and Setters
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public CompileMode getMode() { return mode; }
    public void setMode(CompileMode mode) { this.mode = mode; }
    public ProjectType getProjectType() { return projectType; }
    public void setProjectType(ProjectType projectType) { this.projectType = projectType; }
    public String getOutput() { return output; }
    public void setOutput(String output) { this.output = output; }
    public List<CompileError> getErrors() { return errors; }
    public void setErrors(List<CompileError> errors) { this.errors = errors; }
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
    public boolean isTimeout() { return timeout; }
    public void setTimeout(boolean timeout) { this.timeout = timeout; }
    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
    public List<String> getFixSuggestions() { return fixSuggestions; }
    public void setFixSuggestions(List<String> fixSuggestions) { this.fixSuggestions = fixSuggestions; }
    public String getAiFixSuggestion() { return aiFixSuggestion; }
    public void setAiFixSuggestion(String aiFixSuggestion) { this.aiFixSuggestion = aiFixSuggestion; }
    
    public String getEnvironmentRequirements() { return environmentRequirements; }
    public void setEnvironmentRequirements(String environmentRequirements) { this.environmentRequirements = environmentRequirements; }
    
    public String getBackendRequirements() { return backendRequirements; }
    public void setBackendRequirements(String backendRequirements) { this.backendRequirements = backendRequirements; }
    
    public String getFrontendRequirements() { return frontendRequirements; }
    public void setFrontendRequirements(String frontendRequirements) { this.frontendRequirements = frontendRequirements; }
}
