package com.codegenius.agent;

import com.codegenius.model.CompileMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.concurrent.TimeUnit;

/**
 * 环境检测器
 * <p>
 * 启动时自动检测 Docker 环境可用性，决定编译模式。
 * 检测结果缓存在内存中，无需重复检测。
 * </p>
 */
@Component
public class EnvironmentDetector {

    private static final Logger log = LoggerFactory.getLogger(EnvironmentDetector.class);
    private static final int DOCKER_DETECT_TIMEOUT_SECONDS = 5;

    private CompileMode detectedMode;
    private String dockerVersion;

    @PostConstruct
    public void init() {
        this.detectedMode = detectMode();
        log.info("环境检测完成, 编译模式: {}", detectedMode);
    }

    /**
     * 检测当前环境的编译模式
     *
     * @return Docker 可用返回 DOCKER，否则返回 LOCAL
     */
    public CompileMode detectMode() {
        try {
            ProcessBuilder pb = new ProcessBuilder("docker", "--version");
            pb.redirectErrorStream(true);
            Process process = pb.start();

            boolean finished = process.waitFor(DOCKER_DETECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (finished && process.exitValue() == 0) {
                byte[] output = process.getInputStream().readAllBytes();
                this.dockerVersion = new String(output).trim();
                log.info("Docker 已检测到: {}", dockerVersion);

                // 进一步验证 docker info 是否可用
                if (verifyDockerDaemon()) {
                    return CompileMode.DOCKER;
                }
            }
        } catch (Exception e) {
            log.warn("Docker 不可用, 将使用本地编译模式: {}", e.getMessage());
        }
        return CompileMode.LOCAL;
    }

    /**
     * 验证 Docker 守护进程是否正在运行
     */
    private boolean verifyDockerDaemon() {
        try {
            ProcessBuilder pb = new ProcessBuilder("docker", "info");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            boolean finished = process.waitFor(DOCKER_DETECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (finished && process.exitValue() == 0) {
                log.info("Docker 守护进程运行正常");
                return true;
            }
            log.warn("Docker 守护进程未运行");
        } catch (Exception e) {
            log.warn("Docker 守护进程检测失败: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 获取已检测的编译模式（缓存值）
     */
    public CompileMode getDetectedMode() {
        return detectedMode;
    }

    /**
     * 获取 Docker 版本信息
     */
    public String getDockerVersion() {
        return dockerVersion;
    }

    /**
     * 是否为 Docker 模式
     */
    public boolean isDockerAvailable() {
        return detectedMode == CompileMode.DOCKER;
    }
}
