package com.codegenius.model;

/**
 * 编译错误定位信息
 */
public class CompileError {

    private String filePath;
    private int line;
    private int column;
    private String message;
    private String severity;

    public CompileError() {}

    public CompileError(String filePath, int line, int column, String message, String severity) {
        this.filePath = filePath;
        this.line = line;
        this.column = column;
        this.message = message;
        this.severity = severity;
    }

    // Getters and Setters
    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }
    public int getLine() { return line; }
    public void setLine(int line) { this.line = line; }
    public int getColumn() { return column; }
    public void setColumn(int column) { this.column = column; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    @Override
    public String toString() {
        return String.format("[%s] %s:%d:%d - %s", severity, filePath, line, column, message);
    }
}
