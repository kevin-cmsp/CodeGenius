package com.codegenius.agent;

import com.codegenius.model.CompileError;
import com.codegenius.model.CompileMode;
import com.codegenius.model.CompileResult;
import com.codegenius.model.ProjectType;
import com.codegenius.security.CommandWhitelist;
import com.codegenius.security.PathValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 本地编译执行器
 * <p>
 * 在无 Docker 环境下安全执行编译命令。
 * 安全三重保障：路径沙箱校验 + 命令硬编码白名单 + 超时熔断。
 * </p>
 */
@Component
public class LocalCompiler {

    private static final Logger log = LoggerFactory.getLogger(LocalCompiler.class);

    @Value("${workspace.path}")
    private String workspacePath;

    @Value("${compile-validation.timeout.backend:300}")
    private int backendTimeout;

    @Value("${compile-validation.timeout.frontend:180}")
    private int frontendTimeout;

    /**
     * 执行本地编译
     *
     * @param projectPath 项目路径（必须在 workspace 内）
     * @param projectType 项目类型
     * @return 编译结果
     */
    public CompileResult compile(String projectPath, ProjectType projectType) {
        return compileWithCommand(projectPath, projectType, null);
    }

    /**
     * 执行 npm install
     *
     * @param projectPath 项目路径
     * @param command 命令数组
     * @return 编译结果
     */
    public CompileResult executeNpmInstall(String projectPath, String[] command) {
        return compileWithCommand(projectPath, ProjectType.FRONTEND, command);
    }

    /**
     * 通用编译执行方法
     */
    private CompileResult compileWithCommand(String projectPath, ProjectType projectType, String[] customCommand) {
        if (projectPath == null || projectPath.isBlank()) {
            log.error("编译路径为空：type={}", projectType);
            throw new SecurityException("编译路径不能为空：type=" + projectType);
        }
        
        long startTime = System.currentTimeMillis();

        // 第一重保障：路径沙箱校验
        if (!PathValidator.isWithinWorkspace(workspacePath, projectPath)) {
            throw new SecurityException("编译路径不在工作空间内：" + projectPath);
        }

        // 第二重保障：检查必要的配置文件是否存在
        if (!checkNecessaryFiles(projectPath, projectType)) {
            String errorMsg = String.format("缺少必要的配置文件：%s", 
                projectType == ProjectType.BACKEND ? "pom.xml" : "package.json");
            log.error(errorMsg);
            return CompileResult.failure(CompileMode.LOCAL, projectType, errorMsg, List.of(), 0);
        }

        // 第三重保障：获取硬编码白名单命令
        String typeKey = projectType.name();
        String[] command = (customCommand != null) ? customCommand : CommandWhitelist.getDefaultCompileCommand(typeKey);

        // 再次校验命令（防御性编程）
        if (customCommand == null && !CommandWhitelist.validate(typeKey, command)) {
            throw new SecurityException("编译命令校验失败");
        }

        int timeout = projectType == ProjectType.BACKEND ? backendTimeout : frontendTimeout;

        log.info("本地编译启动：type={}, path={}, command={}, timeout={}s",
                projectType, projectPath, String.join(" ", command), timeout);

        try {
            // 第三重保障：进程隔离 + 超时熔断
            // 修复 Windows 系统无法找到命令的问题：通过 cmd.exe 执行
            ProcessBuilder pb;
            String osName = System.getProperty("os.name").toLowerCase();
            if (osName.contains("win")) {
                // Windows 系统：通过 cmd.exe 执行命令以继承环境变量
                String[] cmdWithShell = new String[]{"cmd.exe", "/c"};
                String[] fullCommand = new String[cmdWithShell.length + command.length];
                System.arraycopy(cmdWithShell, 0, fullCommand, 0, cmdWithShell.length);
                System.arraycopy(command, 0, fullCommand, cmdWithShell.length, command.length);
                pb = new ProcessBuilder(fullCommand);
            } else {
                // Linux/Mac 系统：直接执行命令
                pb = new ProcessBuilder(command);
            }
            pb.directory(new File(projectPath));
            pb.redirectErrorStream(true);
            
            // 增强：在 Windows 上设置环境变量，确保能使用全局安装的 npm/mvn
            if (osName.contains("win")) {
                Map<String, String> env = pb.environment();
                // 如果系统环境变量中有 PATH，确保继承
                String systemPath = System.getenv("PATH");
                if (systemPath != null && !systemPath.isEmpty()) {
                    env.put("PATH", systemPath);
                }
            }

            // 路径二次校验（编译前再次确认）
            if (!PathValidator.isWithinWorkspace(workspacePath, pb.directory().getCanonicalPath())) {
                throw new SecurityException("编译前路径二次校验失败");
            }

            Process process = pb.start();
            StringBuilder outputBuilder = new StringBuilder();

            // 异步读取输出流（同时收集标准输出和错误输出）
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    outputBuilder.append(line).append("\n");
                    // 实时日志输出，便于调试
                    log.debug("编译输出：{}", line);
                }
            }

            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                log.warn("编译超时：type={}, timeout={}s", projectType, timeout);
                return CompileResult.timeout(CompileMode.LOCAL, projectType);
            }

            long duration = System.currentTimeMillis() - startTime;
            String output = outputBuilder.toString();
            
            // 增强：记录完整的编译输出，便于问题排查
            if (process.exitValue() != 0) {
                log.error("编译失败输出：type={}, output={}", projectType, output);
            } else {
                log.info("编译成功输出：type={}, output={}", projectType, output);
            }

            if (process.exitValue() == 0) {
                log.info("编译成功：type={}, duration={}ms", projectType, duration);
                return CompileResult.success(CompileMode.LOCAL, projectType, output, duration);
            } else {
                List<CompileError> errors = parseErrors(output, projectType);
                log.warn("编译失败：type={}, errors={}", projectType, errors.size());
                
                // 增强：如果没有解析出错误但编译失败，返回完整输出
                if (errors.isEmpty()) {
                    log.warn("编译失败但未解析出结构化错误，返回完整输出：type={}", projectType);
                }
                
                CompileResult result = CompileResult.failure(CompileMode.LOCAL, projectType, output, errors, duration);
                
                // 增强：生成本地环境要求说明
                String envRequirements = generateEnvironmentRequirements(output, projectType);
                if (projectType == ProjectType.BACKEND) {
                    result.setBackendRequirements(envRequirements);
                } else if (projectType == ProjectType.FRONTEND) {
                    result.setFrontendRequirements(envRequirements);
                }
                
                return result;
            }
        } catch (SecurityException e) {
            throw e;
        } catch (Exception e) {
            log.error("编译执行异常：type={}", projectType, e);
            long duration = System.currentTimeMillis() - startTime;
            return CompileResult.failure(CompileMode.LOCAL, projectType, e.getMessage(), List.of(), duration);
        }
    }

    /**
     * 解析编译错误输出，精准定位文件和行号
     */
    private List<CompileError> parseErrors(String output, ProjectType projectType) {
        List<CompileError> errors = new ArrayList<>();
        String[] lines = output.split("\n");

        for (String line : lines) {
            if (projectType == ProjectType.BACKEND) {
                parseMavenError(line, errors);
            } else {
                parseNpmError(line, errors);
            }
        }
        return errors;
    }

    /**
     * 解析 Maven 编译错误
     * 格式: [ERROR] /path/to/File.java:[line,col] error message
     */
    private void parseMavenError(String line, List<CompileError> errors) {
        if (!line.contains("[ERROR]")) {
            return;
        }
        try {
            // 匹配格式: [ERROR] /path/File.java:[10,5] message
            String content = line.substring(line.indexOf("[ERROR]") + 7).trim();
            if (content.contains(".java:")) {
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
            }
        } catch (Exception e) {
            log.debug("Maven 错误行解析失败: {}", line);
        }
    }

    /**
     * 解析 npm 构建错误
     */
    private void parseNpmError(String line, List<CompileError> errors) {
        if (!line.contains("ERROR") && !line.contains("error TS")) {
            return;
        }
        try {
            // TypeScript 错误格式: src/xxx.ts(10,5): error TS2304: message
            if (line.contains("error TS")) {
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
            }
        } catch (Exception e) {
            log.debug("npm 错误行解析失败: {}", line);
        }
    }

    /**
     * 检查必要的配置文件是否存在
     */
    private boolean checkNecessaryFiles(String projectPath, ProjectType projectType) {
        if (projectType == ProjectType.BACKEND) {
            java.io.File pomFile = new java.io.File(projectPath, "pom.xml");
            if (!pomFile.exists()) {
                log.error("后端项目缺少 pom.xml 文件：{}", projectPath);
                return false;
            }
        } else if (projectType == ProjectType.FRONTEND) {
            java.io.File packageJson = new java.io.File(projectPath, "package.json");
            if (!packageJson.exists()) {
                log.error("前端项目缺少 package.json 文件：{}", projectPath);
                return false;
            }
        }
        return true;
    }

    /**
     * 生成环境要求说明 - 根据编译错误输出分析需要的环境配置
     */
    private String generateEnvironmentRequirements(String output, ProjectType projectType) {
        StringBuilder requirements = new StringBuilder();
        
        if (projectType == ProjectType.BACKEND) {
            requirements.append("=== 后端编译环境要求 ===\n\n");
            
            // 检测 Maven 版本要求
            if (output.contains("mvn") || output.contains("Maven")) {
                requirements.append("【Maven 要求】\n");
                requirements.append("- 最低版本：Maven 3.8+\n");
                requirements.append("- 验证命令：mvn --version\n");
                requirements.append("- 安装指南：https://maven.apache.org/install.html\n\n");
            }
            
            // 检测 JDK 版本要求
            if (output.contains("Java") || output.contains("JDK") || output.contains("Unsupported class file")) {
                requirements.append("【JDK 版本要求】\n");
                requirements.append("- 需要 JDK 17 或更高版本\n");
                requirements.append("- 验证命令：java -version\n");
                requirements.append("- 下载：https://adoptium.net/\n\n");
            }
            
            // 检测 MySQL 驱动问题
            if (output.contains("mysql-connector") || output.contains("mysql")) {
                requirements.append("【MySQL 数据库要求】\n");
                requirements.append("- MySQL 版本：MySQL 8.0+\n");
                requirements.append("- MySQL 驱动：mysql-connector-j 8.3.0（pom.xml 中必须使用此版本）\n");
                requirements.append("- 注意：8.0.29 版本在阿里云仓库不存在，请使用 8.3.0\n\n");
            }
            
            // 检测 MyBatis-Plus 问题
            if (output.contains("mybatis")) {
                requirements.append("【MyBatis-Plus 要求】\n");
                requirements.append("- 版本：3.5.3+\n");
                requirements.append("- 确保 pom.xml 中配置了正确的版本\n\n");
            }
            
            // 检测依赖下载问题
            if (output.contains("Could not resolve dependencies") || output.contains("dependency")) {
                requirements.append("【依赖下载失败解决方案】\n");
                requirements.append("1. 检查 Maven settings.xml 中的镜像配置\n");
                requirements.append("2. 推荐使用阿里云 Maven 镜像：https://maven.aliyun.com/repository/public\n");
                requirements.append("3. 清理本地缓存：mvn clean -U\n");
                requirements.append("4. 强制更新依赖：mvn dependency:purge-local-repository\n\n");
            }
            
            // 检测版本不兼容问题
            if (output.contains("version") && (output.contains("incompatible") || output.contains("conflict"))) {
                requirements.append("【版本兼容性警告】\n");
                requirements.append("- 请确保 pom.xml 中所有依赖版本与 Spring Boot 3.2.5 兼容\n");
                requirements.append("- 检查是否有重复或冲突的依赖版本\n\n");
            }
            
            requirements.append("=== 快速验证命令 ===\n");
            requirements.append("mvn --version\n");
            requirements.append("java -version\n");
            requirements.append("mvn clean compile -DskipTests -U\n");
            
        } else if (projectType == ProjectType.FRONTEND) {
            requirements.append("=== 前端编译环境要求 ===\n\n");
            
            // 检测 Node.js 版本要求
            if (output.contains("npm") || output.contains("node")) {
                requirements.append("【Node.js 要求】\n");
                requirements.append("- Node.js 版本：18.x 或更高\n");
                requirements.append("- npm 版本：9.x 或更高\n");
                requirements.append("- 验证命令：node --version && npm --version\n");
                requirements.append("- 下载：https://nodejs.org/\n\n");
            }
            
            // 检测 Vite 版本问题（只在出现实际版本冲突错误时显示）
            if (output.contains("ERESOLVE") && output.contains("@vitejs/plugin-vue")) {
                requirements.append("【Vite 插件版本冲突】\n");
                requirements.append("- Vite 版本：^5.0.0\n");
                requirements.append("- @vitejs/plugin-vue: ^5.0.0（必须与 Vite 5 兼容）\n");
                requirements.append("- 注意：@vitejs/plugin-vue 2.x/3.x/4.x 不支持 Vite 5，必须使用 ^5.0.0\n\n");
            } else if (output.contains("vite") && (output.contains("ERR!") || output.contains("error"))) {
                requirements.append("【Vite 构建工具要求】\n");
                requirements.append("- Vite 版本：^5.0.0\n");
                requirements.append("- @vitejs/plugin-vue: ^5.0.0（必须与 Vite 5 兼容）\n\n");
            }
            
            // 检测 Vue 版本问题
            if (output.contains("vue")) {
                requirements.append("【Vue 框架要求】\n");
                requirements.append("- Vue 版本：^3.4.0\n");
                requirements.append("- 必须使用 Vue 3 Composition API\n\n");
            }
            
            // 检测 TypeScript 问题
            if (output.contains("typescript") || output.contains("TS")) {
                requirements.append("【TypeScript 要求】\n");
                requirements.append("- TypeScript 版本：^5.0.0\n");
                requirements.append("- 确保 tsconfig.json 配置正确\n\n");
            }
            
            // 检测依赖冲突问题
            if (output.contains("ERESOLVE") || output.contains("dependency conflict")) {
                requirements.append("【npm 依赖冲突解决方案】\n");
                requirements.append("1. 删除 node_modules 和 package-lock.json\n");
                requirements.append("2. 清理 npm 缓存：npm cache clean --force\n");
                requirements.append("3. 重新安装：npm install\n");
                requirements.append("4. 如果仍有冲突，尝试：npm install --legacy-peer-deps\n\n");
            }
            
            // 检测模块未找到问题
            if (output.contains("Module not found") || output.contains("Cannot find module")) {
                requirements.append("【模块缺失解决方案】\n");
                requirements.append("1. 检查 package.json 中是否定义了该依赖\n");
                requirements.append("2. 运行 npm install 安装所有依赖\n");
                requirements.append("3. 如果是私有包，确保已配置认证\n\n");
            }
            
            requirements.append("=== 快速验证命令 ===\n");
            requirements.append("node --version\n");
            requirements.append("npm --version\n");
            requirements.append("npm install\n");
            requirements.append("npm run build\n");
        }
        
        return requirements.toString();
    }

}
