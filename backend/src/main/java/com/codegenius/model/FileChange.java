package com.codegenius.model;

/**
 * 文件变更记录
 */
public class FileChange {

    public enum ChangeType {
        /** 新增 */
        ADDED,
        /** 修改 */
        MODIFIED,
        /** 删除 */
        DELETED
    }

    private String filePath;
    private ChangeType changeType;
    private String description;

    public FileChange() {}

    public FileChange(String filePath, ChangeType changeType, String description) {
        this.filePath = filePath;
        this.changeType = changeType;
        this.description = description;
    }

    // Getters and Setters
    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }
    public ChangeType getChangeType() { return changeType; }
    public void setChangeType(ChangeType changeType) { this.changeType = changeType; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @Override
    public String toString() {
        String icon = switch (changeType) {
            case ADDED -> "+";
            case MODIFIED -> "~";
            case DELETED -> "-";
        };
        return String.format("[%s] %s - %s", icon, filePath, description);
    }
}
