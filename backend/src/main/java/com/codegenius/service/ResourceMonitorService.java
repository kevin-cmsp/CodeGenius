package com.codegenius.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 资源监控服务
 * <p>
 * 监控系统资源使用情况（CPU、内存、磁盘），
 * 在资源不足时发出告警，防止资源耗尽攻击。
 * </p>
 */
@Service
public class ResourceMonitorService {

    private static final Logger log = LoggerFactory.getLogger(ResourceMonitorService.class);

    @Value("${resource-monitor.cpu-warning-percent:80}")
    private int cpuWarningPercent;

    @Value("${resource-monitor.memory-max-per-task-mb:1024}")
    private int memoryMaxPerTaskMb;

    @Value("${resource-monitor.disk-min-free-gb:5}")
    private int diskMinFreeGb;

    @Value("${workspace.path}")
    private String workspacePath;

    /**
     * 执行资源检查，返回告警列表
     *
     * @return 告警信息列表（空表示一切正常）
     */
    public List<String> checkResources() {
        List<String> warnings = new ArrayList<>();

        // CPU 检查
        double cpuLoad = getCpuLoad();
        if (cpuLoad > cpuWarningPercent) {
            String msg = String.format("CPU 使用率过高: %.1f%% (阈值: %d%%)", cpuLoad, cpuWarningPercent);
            warnings.add(msg);
            log.warn(msg);
        }

        // 内存检查
        MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
        long usedMb = memBean.getHeapMemoryUsage().getUsed() / (1024 * 1024);
        long maxMb = memBean.getHeapMemoryUsage().getMax() / (1024 * 1024);
        double memPercent = (double) usedMb / maxMb * 100;
        if (memPercent > 85) {
            String msg = String.format("JVM 堆内存使用率过高: %.1f%% (%dMB/%dMB)", memPercent, usedMb, maxMb);
            warnings.add(msg);
            log.warn(msg);
        }

        // 磁盘空间检查
        File workspace = new File(workspacePath);
        if (workspace.exists()) {
            long freeGb = workspace.getFreeSpace() / (1024 * 1024 * 1024);
            if (freeGb < diskMinFreeGb) {
                String msg = String.format("工作空间磁盘空间不足: %dGB 剩余 (最低要求: %dGB)", freeGb, diskMinFreeGb);
                warnings.add(msg);
                log.warn(msg);
            }
        }

        return warnings;
    }

    /**
     * 获取完整的资源状态报告
     */
    public Map<String, Object> getResourceStatus() {
        Map<String, Object> status = new LinkedHashMap<>();

        // CPU
        double cpuLoad = getCpuLoad();
        status.put("cpuLoadPercent", Math.round(cpuLoad * 10.0) / 10.0);
        status.put("cpuWarningThreshold", cpuWarningPercent);
        status.put("availableProcessors", Runtime.getRuntime().availableProcessors());

        // 内存
        MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
        long usedMb = memBean.getHeapMemoryUsage().getUsed() / (1024 * 1024);
        long maxMb = memBean.getHeapMemoryUsage().getMax() / (1024 * 1024);
        status.put("heapUsedMb", usedMb);
        status.put("heapMaxMb", maxMb);
        status.put("heapUsagePercent", Math.round((double) usedMb / maxMb * 1000.0) / 10.0);

        // 磁盘
        File workspace = new File(workspacePath);
        if (workspace.exists()) {
            status.put("diskTotalGb", workspace.getTotalSpace() / (1024 * 1024 * 1024));
            status.put("diskFreeGb", workspace.getFreeSpace() / (1024 * 1024 * 1024));
            status.put("diskMinFreeGb", diskMinFreeGb);
        }

        // 告警
        status.put("warnings", checkResources());

        return status;
    }

    /**
     * 检查是否有足够资源执行任务
     *
     * @throws IllegalStateException 资源不足时抛出异常
     */
    public void ensureSufficientResources() {
        List<String> warnings = checkResources();
        List<String> critical = warnings.stream()
                .filter(w -> w.contains("磁盘空间不足"))
                .toList();

        if (!critical.isEmpty()) {
            throw new IllegalStateException("系统资源不足，无法执行任务: " + String.join("; ", critical));
        }
    }

    private double getCpuLoad() {
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        double load = osBean.getSystemLoadAverage();
        if (load < 0) {
            // Windows 不支持 getSystemLoadAverage，使用可用处理器数估算
            return 0;
        }
        int processors = Runtime.getRuntime().availableProcessors();
        return (load / processors) * 100;
    }
}
