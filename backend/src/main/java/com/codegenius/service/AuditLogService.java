package com.codegenius.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 审计日志服务
 * <p>
 * 记录所有文件操作和关键业务操作的审计日志。
 * 日志按天归档存储，支持追溯查询。
 * </p>
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Value("${audit.enabled:true}")
    private boolean auditEnabled;

    @Value("${audit.log-dir:${workspace.path}/.codegenius/audit}")
    private String auditLogDir;

    /**
     * 记录文件操作审计日志
     */
    public void logFileOperation(String taskId, String operation, String filePath, String detail) {
        if (!auditEnabled) return;

        String entry = String.format("[%s] TASK=%s OP=%s FILE=%s DETAIL=%s",
                LocalDateTime.now().format(TIME_FMT), taskId, operation, filePath, detail);
        writeAuditLog("file-operations", entry);
    }

    /**
     * 记录任务操作审计日志
     */
    public void logTaskOperation(String taskId, String operation, String detail) {
        if (!auditEnabled) return;

        String entry = String.format("[%s] TASK=%s OP=%s DETAIL=%s",
                LocalDateTime.now().format(TIME_FMT), taskId, operation, detail);
        writeAuditLog("task-operations", entry);
    }

    /**
     * 记录安全事件审计日志
     */
    public void logSecurityEvent(String event, String source, String detail) {
        if (!auditEnabled) return;

        String entry = String.format("[%s] EVENT=%s SOURCE=%s DETAIL=%s",
                LocalDateTime.now().format(TIME_FMT), event, source, detail);
        writeAuditLog("security-events", entry);
    }

    /**
     * 写入审计日志文件
     */
    private void writeAuditLog(String category, String entry) {
        try {
            String date = LocalDateTime.now().format(DATE_FMT);
            Path logDir = Path.of(auditLogDir, category);
            Files.createDirectories(logDir);

            Path logFile = logDir.resolve(date + ".log");
            Files.writeString(logFile, entry + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.error("审计日志写入失败: {}", entry, e);
        }
    }
}
