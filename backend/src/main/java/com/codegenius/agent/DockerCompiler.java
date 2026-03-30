package com.codegenius.agent;

import com.codegenius.model.CompileError;
import com.codegenius.model.CompileMode;
import com.codegenius.model.CompileResult;
import com.codegenius.model.ProjectType;
import com.codegenius.security.PathValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Docker 编译执行器
 * <p>
 * 在 Docker 容器中隔离执行编译命令。
 * 安全措施：挂载目录仅限 workspace.path、资源限制、禁用 privileged。
 * </p>
 */
@Component
public class DockerCompiler {

    private static final Logger log = LoggerFactory.getLogger(DockerCompiler.class);

    private static final String MAVEN_IMAGE = "maven:3.9-eclipse-temurin-17";
    private static final String NODE_IMAGE = "node:18-alpine";
    private static final String CPU_LIMIT = "1.0";
    private static final String MEMORY_LIMIT = "2g";

    @Value("${workspace.path}")
    private String workspacePath;

    @Value("${compile-validation.timeout.backend:300}")
    private int backendTimeout;

    @Value("${compile-validation.timeout.frontend:180}")
    private int frontendTimeout;

    /**
     * 在 Docker 容器中执行编译
     *
     * @param projectPath 项目路径（必须在 workspace 内）
     * @param projectType 项目类型
     * @return 编译结果
     */
    public CompileResult compile(String projectPath, ProjectType projectType) {
        long startTime = System.currentTimeMillis();

        // 路径沙箱校验
        if (!PathValidator.isWithinWorkspace(workspacePath, projectPath)) {
            throw new SecurityException("编译路径不在工作空间内: " + projectPath);
        }

        String image = projectType == ProjectType.BACKEND ? MAVEN_IMAGE : NODE_IMAGE;
        String[] compileCmd = projectType == ProjectType.BACKEND
                ? new String[]{"mvn", "clean", "compile", "-DskipTests"}
                : new String[]{"sh", "-c", "npm install && npm run build"};
        int timeout = projectType == ProjectType.BACKEND ? backendTimeout : frontendTimeout;

        log.info("Docker 编译启动: type={}, image={}, path={}", projectType, image, projectPath);

        try {
            List<String> dockerCmd = buildDockerCommand(image, projectPath, compileCmd);

            ProcessBuilder pb = new ProcessBuilder(dockerCmd);
            pb.redirectErrorStream(true);
            Process process = pb.start();

            StringBuilder outputBuilder = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    outputBuilder.append(line).append("\n");
                }
            }

            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                log.warn("Docker 编译超时: type={}, timeout={}s", projectType, timeout);
                return CompileResult.timeout(CompileMode.DOCKER, projectType);
            }

            long duration = System.currentTimeMillis() - startTime;
            String output = outputBuilder.toString();

            if (process.exitValue() == 0) {
                log.info("Docker 编译成功: type={}, duration={}ms", projectType, duration);
                return CompileResult.success(CompileMode.DOCKER, projectType, output, duration);
            } else {
                List<CompileError> errors = parseErrors(output, projectType);
                log.warn("Docker 编译失败: type={}, errors={}", projectType, errors.size());
                return CompileResult.failure(CompileMode.DOCKER, projectType, output, errors, duration);
            }
        } catch (SecurityException e) {
            throw e;
        } catch (Exception e) {
            log.error("Docker 编译异常: type={}", projectType, e);
            long duration = System.currentTimeMillis() - startTime;
            return CompileResult.failure(CompileMode.DOCKER, projectType, e.getMessage(), List.of(), duration);
        }
    }

    /**
     * 构建 Docker 运行命令
     * <p>
     * 安全限制：
     * - 仅挂载项目目录到 /workspace
     * - CPU 限制 1 核
     * - 内存限制 2GB
     * - 禁用 privileged
     * - 使用 --rm 自动清理容器
     * </p>
     */
    private List<String> buildDockerCommand(String image, String projectPath, String[] compileCmd) {
        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        cmd.add("run");
        cmd.add("--rm");
        cmd.add("--cpus=" + CPU_LIMIT);
        cmd.add("--memory=" + MEMORY_LIMIT);
        cmd.add("--security-opt=no-new-privileges");
        cmd.add("-v");
        cmd.add(projectPath + ":/workspace");
        cmd.add("-w");
        cmd.add("/workspace");
        cmd.add(image);
        for (String c : compileCmd) {
            cmd.add(c);
        }
        return cmd;
    }

    /**
     * 解析编译错误（与 LocalCompiler 共享逻辑）
     */
    private List<CompileError> parseErrors(String output, ProjectType projectType) {
        List<CompileError> errors = new ArrayList<>();
        String[] lines = output.split("\n");
        for (String line : lines) {
            if (projectType == ProjectType.BACKEND && line.contains("[ERROR]") && line.contains(".java:")) {
                parseJavaError(line, errors);
            } else if (projectType == ProjectType.FRONTEND && line.contains("error TS")) {
                parseTsError(line, errors);
            }
        }
        return errors;
    }

    private void parseJavaError(String line, List<CompileError> errors) {
        try {
            String content = line.substring(line.indexOf("[ERROR]") + 7).trim();
            int fileEnd = content.indexOf(".java:") + 5;
            String filePath = content.substring(0, fileEnd);
            String rest = content.substring(fileEnd + 1);

            int bracketStart = rest.indexOf('[');
            int bracketEnd = rest.indexOf(']');
            int errorLine = 0;
            int errorCol = 0;
            String message = rest;

            if (bracketStart >= 0 && bracketEnd > bracketStart) {
                String[] parts = rest.substring(bracketStart + 1, bracketEnd).split(",");
                errorLine = Integer.parseInt(parts[0].trim());
                if (parts.length > 1) {
                    errorCol = Integer.parseInt(parts[1].trim());
                }
                message = rest.substring(bracketEnd + 1).trim();
            }
            errors.add(new CompileError(filePath, errorLine, errorCol, message, "ERROR"));
        } catch (Exception e) {
            log.debug("Java 错误行解析失败: {}", line);
        }
    }

    private void parseTsError(String line, List<CompileError> errors) {
        try {
            int parenStart = line.indexOf('(');
            int parenEnd = line.indexOf(')');
            if (parenStart > 0 && parenEnd > parenStart) {
                String filePath = line.substring(0, parenStart).trim();
                String[] pos = line.substring(parenStart + 1, parenEnd).split(",");
                int errorLine = Integer.parseInt(pos[0].trim());
                int errorCol = pos.length > 1 ? Integer.parseInt(pos[1].trim()) : 0;
                String message = line.substring(line.indexOf("error TS")).trim();
                errors.add(new CompileError(filePath, errorLine, errorCol, message, "ERROR"));
            }
        } catch (Exception e) {
            log.debug("TS 错误行解析失败: {}", line);
        }
    }
}
