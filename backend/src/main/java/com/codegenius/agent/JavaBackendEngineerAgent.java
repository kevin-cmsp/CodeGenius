package com.codegenius.agent;

import com.codegenius.model.TaskContext;
import com.codegenius.service.BailianService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java后端工程师Agent
 * <p>
 * 根据架构方案调用百炼 qwen-coder 模型生成后端代码。
 * 输出：后端 Java 源码 + /doc/ 数据库脚本，以文件路径->内容映射的形式存入 TaskContext。
 * 代码严格遵循阿里巴巴 Java 编码规范。
 * </p>
 */
@Component
public class JavaBackendEngineerAgent {

    private static final Logger log = LoggerFactory.getLogger(JavaBackendEngineerAgent.class);

    private final BailianService bailianService;

    @Value("${bailei.model.coder:qwen-coder}")
    private String coderModel;

    /** 用于从模型输出中提取文件块的正则：--- FILE: path --- ... --- END FILE --- */
    private static final Pattern FILE_BLOCK_PATTERN = Pattern.compile(
            "---\\s*FILE:\\s*(.+?)\\s*---\\s*\\n(.*?)\\n---\\s*END\\s*FILE\\s*---",
            Pattern.DOTALL
    );

    /** 默认的 pom.xml 模板（兜底方案） */
    private static final String DEFAULT_POM_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0"
                     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                     xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                <modelVersion>4.0.0</modelVersion>
                <parent>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-parent</artifactId>
                    <version>3.2.5</version>
                    <relativePath/>
                </parent>
                <groupId>com.example</groupId>
                <artifactId>demo</artifactId>
                <version>0.0.1-SNAPSHOT</version>
                <name>demo</name>
                <properties>
                    <java.version>17</java.version>
                </properties>
                <dependencies>
                    <dependency>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-web</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>com.baomidou</groupId>
                        <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
                        <version>3.5.5</version>
                    </dependency>
                    <dependency>
                        <groupId>com.mysql</groupId>
                        <artifactId>mysql-connector-j</artifactId>
                        <version>8.3.0</version>
                    </dependency>
                    <dependency>
                        <groupId>org.projectlombok</groupId>
                        <artifactId>lombok</artifactId>
                        <optional>true</optional>
                    </dependency>
                    <dependency>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-validation</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-test</artifactId>
                        <scope>test</scope>
                    </dependency>
                </dependencies>
                <build>
                    <plugins>
                        <plugin>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-maven-plugin</artifactId>
                            <configuration>
                                <excludes>
                                    <exclude>
                                        <groupId>org.projectlombok</groupId>
                                        <artifactId>lombok</artifactId>
                                    </exclude>
                                </excludes>
                            </configuration>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

    /** 默认的 application.yml 模板（兜底方案） */
    private static final String DEFAULT_APPLICATION_YML = """
            server:
              port: 8080
            
            spring:
              datasource:
                url: jdbc:mysql://localhost:3306/demo?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf-8
                username: root
                password: root
                driver-class-name: com.mysql.cj.jdbc.Driver
            
            mybatis-plus:
              configuration:
                log-impl: org.apache.ibatis.logging.stdout.StdOutImpl
                map-underscore-to-camel-case: true
              global-config:
                db-config:
                  id-type: auto
                  logic-delete-field: deleted
                  logic-delete-value: 1
                  logic-not-delete-value: 0
            """;

    /** 常见注解/类 -> 需要导入的包（用于自动补全 import） */
    private static final Map<String, String> IMPORT_MAPPING = new LinkedHashMap<>();

    static {
        // Spring 框架注解
        IMPORT_MAPPING.put("@RestController", "import org.springframework.web.bind.annotation.RestController;");
        IMPORT_MAPPING.put("@Controller", "import org.springframework.stereotype.Controller;");
        IMPORT_MAPPING.put("@Service", "import org.springframework.stereotype.Service;");
        IMPORT_MAPPING.put("@Component", "import org.springframework.stereotype.Component;");
        IMPORT_MAPPING.put("@Repository", "import org.springframework.stereotype.Repository;");
        IMPORT_MAPPING.put("@Configuration", "import org.springframework.context.annotation.Configuration;");
        IMPORT_MAPPING.put("@Bean", "import org.springframework.context.annotation.Bean;");
        IMPORT_MAPPING.put("@Autowired", "import org.springframework.beans.factory.annotation.Autowired;");
        IMPORT_MAPPING.put("@RequestMapping", "import org.springframework.web.bind.annotation.RequestMapping;");
        IMPORT_MAPPING.put("@GetMapping", "import org.springframework.web.bind.annotation.GetMapping;");
        IMPORT_MAPPING.put("@PostMapping", "import org.springframework.web.bind.annotation.PostMapping;");
        IMPORT_MAPPING.put("@PutMapping", "import org.springframework.web.bind.annotation.PutMapping;");
        IMPORT_MAPPING.put("@DeleteMapping", "import org.springframework.web.bind.annotation.DeleteMapping;");
        IMPORT_MAPPING.put("@PathVariable", "import org.springframework.web.bind.annotation.PathVariable;");
        IMPORT_MAPPING.put("@RequestBody", "import org.springframework.web.bind.annotation.RequestBody;");
        IMPORT_MAPPING.put("@RequestParam", "import org.springframework.web.bind.annotation.RequestParam;");
        IMPORT_MAPPING.put("@CrossOrigin", "import org.springframework.web.bind.annotation.CrossOrigin;");
        IMPORT_MAPPING.put("@RestControllerAdvice", "import org.springframework.web.bind.annotation.RestControllerAdvice;");
        IMPORT_MAPPING.put("@ExceptionHandler", "import org.springframework.web.bind.annotation.ExceptionHandler;");
        IMPORT_MAPPING.put("ResponseEntity", "import org.springframework.http.ResponseEntity;");
        IMPORT_MAPPING.put("HttpStatus", "import org.springframework.http.HttpStatus;");
        IMPORT_MAPPING.put("@Transactional", "import org.springframework.transaction.annotation.Transactional;");

        // 参数校验注解（Spring Boot 3 使用 Jakarta EE）
        IMPORT_MAPPING.put("@Valid", "import jakarta.validation.Valid;");
        IMPORT_MAPPING.put("@NotNull", "import jakarta.validation.constraints.NotNull;");
        IMPORT_MAPPING.put("@NotBlank", "import jakarta.validation.constraints.NotBlank;");
        IMPORT_MAPPING.put("@NotEmpty", "import jakarta.validation.constraints.NotEmpty;");
        IMPORT_MAPPING.put("@Size", "import jakarta.validation.constraints.Size;");
        IMPORT_MAPPING.put("@Min", "import jakarta.validation.constraints.Min;");
        IMPORT_MAPPING.put("@Max", "import jakarta.validation.constraints.Max;");
        IMPORT_MAPPING.put("@Email", "import jakarta.validation.constraints.Email;");

        // Lombok 注解
        IMPORT_MAPPING.put("@Data", "import lombok.Data;");
        IMPORT_MAPPING.put("@Getter", "import lombok.Getter;");
        IMPORT_MAPPING.put("@Setter", "import lombok.Setter;");
        IMPORT_MAPPING.put("@NoArgsConstructor", "import lombok.NoArgsConstructor;");
        IMPORT_MAPPING.put("@AllArgsConstructor", "import lombok.AllArgsConstructor;");
        IMPORT_MAPPING.put("@Builder", "import lombok.Builder;");
        IMPORT_MAPPING.put("@Slf4j", "import lombok.extern.slf4j.Slf4j;");
        IMPORT_MAPPING.put("@RequiredArgsConstructor", "import lombok.RequiredArgsConstructor;");

        // MyBatis-Plus 注解
        IMPORT_MAPPING.put("@TableName", "import com.baomidou.mybatisplus.annotation.TableName;");
        IMPORT_MAPPING.put("@TableId", "import com.baomidou.mybatisplus.annotation.TableId;");
        IMPORT_MAPPING.put("@TableField", "import com.baomidou.mybatisplus.annotation.TableField;");
        IMPORT_MAPPING.put("IdType", "import com.baomidou.mybatisplus.annotation.IdType;");
        IMPORT_MAPPING.put("@Mapper", "import org.apache.ibatis.annotations.Mapper;");
        IMPORT_MAPPING.put("BaseMapper", "import com.baomidou.mybatisplus.core.mapper.BaseMapper;");
        IMPORT_MAPPING.put("IService", "import com.baomidou.mybatisplus.extension.service.IService;");
        IMPORT_MAPPING.put("ServiceImpl", "import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;");
        IMPORT_MAPPING.put("QueryWrapper", "import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;");
        IMPORT_MAPPING.put("LambdaQueryWrapper", "import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;");

        // Spring Security
        IMPORT_MAPPING.put("PasswordEncoder", "import org.springframework.security.crypto.password.PasswordEncoder;");
        IMPORT_MAPPING.put("BCryptPasswordEncoder", "import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;");

        // Java 标准库常用类型
        IMPORT_MAPPING.put("LocalDateTime", "import java.time.LocalDateTime;");
        IMPORT_MAPPING.put("LocalDate", "import java.time.LocalDate;");
        IMPORT_MAPPING.put("BigDecimal", "import java.math.BigDecimal;");
        IMPORT_MAPPING.put("Serializable", "import java.io.Serializable;");

        // Java 集合类型（AI 生成代码最常遗漏的 import）
        IMPORT_MAPPING.put("List<", "import java.util.List;");
        IMPORT_MAPPING.put("Map<", "import java.util.Map;");
        IMPORT_MAPPING.put("Set<", "import java.util.Set;");
        IMPORT_MAPPING.put("ArrayList<", "import java.util.ArrayList;");
        IMPORT_MAPPING.put("HashMap<", "import java.util.HashMap;");
        IMPORT_MAPPING.put("HashSet<", "import java.util.HashSet;");
        IMPORT_MAPPING.put("LinkedHashMap<", "import java.util.LinkedHashMap;");
        IMPORT_MAPPING.put("Optional<", "import java.util.Optional;");
        IMPORT_MAPPING.put("Collections.", "import java.util.Collections;");
        IMPORT_MAPPING.put("Arrays.", "import java.util.Arrays;");
        IMPORT_MAPPING.put("Collectors.", "import java.util.stream.Collectors;");
        IMPORT_MAPPING.put(".stream()", "import java.util.stream.Collectors;");
        IMPORT_MAPPING.put("Date ", "import java.util.Date;");
        IMPORT_MAPPING.put("Objects.", "import java.util.Objects;");
        IMPORT_MAPPING.put("new Date()", "import java.util.Date;");
        IMPORT_MAPPING.put("Map.Entry", "import java.util.Map;");

        // MyBatis-Plus 分页和拦截器
        IMPORT_MAPPING.put("Page<", "import com.baomidou.mybatisplus.extension.plugins.pagination.Page;");
        IMPORT_MAPPING.put("IPage<", "import com.baomidou.mybatisplus.core.metadata.IPage;");
        IMPORT_MAPPING.put("MybatisPlusInterceptor", "import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;");
        IMPORT_MAPPING.put("PaginationInnerInterceptor", "import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;");
        IMPORT_MAPPING.put("@MapperScan", "import org.mybatis.spring.annotation.MapperScan;");
        IMPORT_MAPPING.put("TableLogic", "import com.baomidou.mybatisplus.annotation.TableLogic;");

        // Spring Boot 启动类相关
        IMPORT_MAPPING.put("@SpringBootApplication", "import org.springframework.boot.autoconfigure.SpringBootApplication;");
        IMPORT_MAPPING.put("SpringApplication", "import org.springframework.boot.SpringApplication;");
        IMPORT_MAPPING.put("@EnableScheduling", "import org.springframework.scheduling.annotation.EnableScheduling;");
        IMPORT_MAPPING.put("@Value", "import org.springframework.beans.factory.annotation.Value;");
        IMPORT_MAPPING.put("@Resource", "import jakarta.annotation.Resource;");

        // Spring Web 补充
        IMPORT_MAPPING.put("CorsRegistry", "import org.springframework.web.servlet.config.annotation.CorsRegistry;");
        IMPORT_MAPPING.put("WebMvcConfigurer", "import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;");
    }

    public JavaBackendEngineerAgent(BailianService bailianService) {
        this.bailianService = bailianService;
    }

    /**
     * 生成后端代码并存入上下文
     */
    public void generate(TaskContext context) {
        log.info("后端代码生成开始: taskId={}", context.getTaskId());

        String architecturePlan = context.getArchitecturePlan();
        if (architecturePlan == null || architecturePlan.isBlank()) {
            throw new IllegalStateException("架构方案为空，无法生成后端代码");
        }

        String systemPrompt = buildSystemPrompt();
        String userPrompt = buildUserPrompt(architecturePlan, context.getEnhancedRequirement());

        // 调用百炼 qwen-coder 模型生成后端代码
        String generatedCode = bailianService.callGeneration(coderModel, systemPrompt, userPrompt);

        // 解析模型输出，提取各文件内容
        Map<String, String> files = parseFileBlocks(generatedCode);

        if (files.isEmpty()) {
            log.warn("模型未返回标准文件格式，将整体内容作为代码存入");
            files.put("backend/src/main/java/GeneratedCode.java", generatedCode);
        }

        // 后处理：修正路径前缀，确保所有后端文件都在 backend/ 目录下
        files = normalizeBackendPaths(files);

        // 后处理：检查并补充缺失的核心配置文件（pom.xml、application.yml）
        ensureCoreFiles(files);

        // 后处理：自动补全 Java 文件中缺失的 import 语句
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (entry.getKey().endsWith(".java")) {
                String fixedContent = autoFixImports(entry.getValue());
                entry.setValue(fixedContent);
            }
        }

        // 后处理：修正 javax.validation -> jakarta.validation（Spring Boot 3 使用 Jakarta EE）
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (entry.getKey().endsWith(".java")) {
                String content = entry.getValue();
                if (content.contains("javax.validation")) {
                    content = content.replace("javax.validation", "jakarta.validation");
                    entry.setValue(content);
                    log.info("自动修正 javax.validation -> jakarta.validation: {}", entry.getKey());
                }
            }
        }

        // 存入上下文
        for (Map.Entry<String, String> entry : files.entrySet()) {
            context.putGeneratedFile(entry.getKey(), entry.getValue());
        }

        log.info("后端代码生成完成: taskId={}, fileCount={}", context.getTaskId(), files.size());
    }

    /**
     * 根据编译错误修复后端代码
     *
     * @param context    任务上下文
     * @param errorInfo  编译错误信息
     */
    public void fixCode(TaskContext context, String errorInfo) {
        log.info("后端代码修复开始: taskId={}", context.getTaskId());

        String architecturePlan = context.getArchitecturePlan();
        String systemPrompt = buildFixSystemPrompt();
        String userPrompt = buildFixUserPrompt(architecturePlan, context.getEnhancedRequirement(), errorInfo, context.getGeneratedFiles());

        // 调用模型修复代码
        String fixedCode = bailianService.callGeneration(coderModel, systemPrompt, userPrompt);

        // 解析修复后的文件
        Map<String, String> fixedFiles = parseFileBlocks(fixedCode);

        if (!fixedFiles.isEmpty()) {
            // 后处理：修正路径前缀
            fixedFiles = normalizeBackendPaths(fixedFiles);

            // 后处理：自动补全 import 和修正 javax -> jakarta
            for (Map.Entry<String, String> entry : fixedFiles.entrySet()) {
                if (entry.getKey().endsWith(".java")) {
                    String content = autoFixImports(entry.getValue());
                    content = content.replace("javax.validation", "jakarta.validation");
                    entry.setValue(content);
                }
            }

            // 后处理：确保核心配置文件存在（检查 context 全量文件集，避免覆盖已生成的配置）
            Map<String, String> allFiles = new LinkedHashMap<>(context.getGeneratedFiles());
            allFiles.putAll(fixedFiles);
            ensureCoreFiles(allFiles);
            // 只取新增的兜底文件（不在 fixedFiles 也不在 context 中的）
            for (Map.Entry<String, String> entry : allFiles.entrySet()) {
                if (!context.getGeneratedFiles().containsKey(entry.getKey()) && !fixedFiles.containsKey(entry.getKey())) {
                    fixedFiles.put(entry.getKey(), entry.getValue());
                }
            }

            // 更新修复的文件到上下文
            for (Map.Entry<String, String> entry : fixedFiles.entrySet()) {
                context.putGeneratedFile(entry.getKey(), entry.getValue());
            }
            log.info("后端代码修复完成: taskId={}, fixedFileCount={}", context.getTaskId(), fixedFiles.size());
        } else {
            log.warn("模型未返回修复后的文件: taskId={}", context.getTaskId());
        }
    }

    /**
     * 自动检测并补全 Java 源码中缺失的 import 语句
     */
    private String autoFixImports(String javaSource) {
        if (javaSource == null || javaSource.isBlank()) {
            return javaSource;
        }

        // 提取已有的 import 语句
        List<String> existingImports = new ArrayList<>();
        for (String line : javaSource.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("import ")) {
                existingImports.add(trimmed);
            }
        }

        // 扫描代码中使用的注解和类，检查是否缺少对应的 import
        List<String> missingImports = new ArrayList<>();
        for (Map.Entry<String, String> mapping : IMPORT_MAPPING.entrySet()) {
            String keyword = mapping.getKey();
            String importStatement = mapping.getValue();

            // 检查代码中是否使用了该关键字（排除 import 行和注释行）
            boolean usedInCode = false;
            for (String line : javaSource.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("import ") || trimmed.startsWith("//") || trimmed.startsWith("*")) {
                    continue;
                }
                if (trimmed.contains(keyword)) {
                    usedInCode = true;
                    break;
                }
            }

            if (usedInCode && !existingImports.contains(importStatement)) {
                // 检查是否已有同类的 import（避免重复）
                String importClass = importStatement.replace("import ", "").replace(";", "").trim();
                String simpleClassName = importClass.substring(importClass.lastIndexOf('.') + 1);
                boolean alreadyImported = existingImports.stream()
                        .anyMatch(imp -> imp.endsWith("." + simpleClassName + ";") || imp.contains(simpleClassName));
                if (!alreadyImported) {
                    missingImports.add(importStatement);
                }
            }
        }

        // 额外扫描：对 Java 常用集合类型做独立单词匹配（防止 AI 写 List list 而非 List<Type> list 时漏检）
        Map<String, String> wordBoundaryTypes = new LinkedHashMap<>();
        wordBoundaryTypes.put("List", "import java.util.List;");
        wordBoundaryTypes.put("Map", "import java.util.Map;");
        wordBoundaryTypes.put("Set", "import java.util.Set;");
        wordBoundaryTypes.put("ArrayList", "import java.util.ArrayList;");
        wordBoundaryTypes.put("HashMap", "import java.util.HashMap;");
        wordBoundaryTypes.put("HashSet", "import java.util.HashSet;");
        wordBoundaryTypes.put("Optional", "import java.util.Optional;");
        wordBoundaryTypes.put("Date", "import java.util.Date;");
        wordBoundaryTypes.put("Page", "import com.baomidou.mybatisplus.extension.plugins.pagination.Page;");

        for (Map.Entry<String, String> wbEntry : wordBoundaryTypes.entrySet()) {
            String typeName = wbEntry.getKey();
            String importStmt = wbEntry.getValue();

            if (missingImports.contains(importStmt)) {
                continue; // 已在上一步添加
            }

            // 使用正则匹配独立类型名（避免匹配 ArrayList 时误判为 List）
            Pattern typePattern = Pattern.compile("\\b" + typeName + "\\b");
            boolean usedInCode = false;
            for (String line : javaSource.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("import ") || trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("package ")) {
                    continue;
                }
                if (typePattern.matcher(trimmed).find()) {
                    usedInCode = true;
                    break;
                }
            }

            if (usedInCode) {
                String simpleClassName = typeName;
                boolean alreadyImported = existingImports.stream()
                        .anyMatch(imp -> imp.endsWith("." + simpleClassName + ";"));
                if (!alreadyImported && !missingImports.contains(importStmt)) {
                    missingImports.add(importStmt);
                }
            }
        }

        if (missingImports.isEmpty()) {
            return javaSource;
        }

        // 在 package 语句后插入缺失的 import
        log.info("自动补全 {} 条缺失的 import 语句", missingImports.size());
        StringBuilder sb = new StringBuilder();
        boolean inserted = false;
        for (String line : javaSource.split("\n")) {
            sb.append(line).append("\n");
            if (!inserted && line.trim().startsWith("package ")) {
                sb.append("\n");
                for (String imp : missingImports) {
                    sb.append(imp).append("\n");
                }
                inserted = true;
            }
        }

        if (!inserted) {
            StringBuilder header = new StringBuilder();
            for (String imp : missingImports) {
                header.append(imp).append("\n");
            }
            header.append("\n");
            return header + javaSource;
        }

        return sb.toString();
    }

    /**
     * 从模型输出中解析文件块
     */
    private Map<String, String> parseFileBlocks(String modelOutput) {
        Map<String, String> files = new LinkedHashMap<>();
        Matcher matcher = FILE_BLOCK_PATTERN.matcher(modelOutput);
        while (matcher.find()) {
            String filePath = matcher.group(1).trim();
            String fileContent = matcher.group(2).trim();
            // 去除可能的 markdown 代码块标记
            fileContent = stripCodeFence(fileContent);
            files.put(filePath, fileContent);
        }
        return files;
    }

    /**
     * 去除 markdown 代码块标记
     */
    private String stripCodeFence(String content) {
        // 去除 ```java ... ``` 或 ```sql ... ``` 等包裹
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
        }
        if (trimmed.endsWith("```")) {
            trimmed = trimmed.substring(0, trimmed.length() - 3).trim();
        }
        return trimmed;
    }

    /**
     * 构建系统提示词
     */
    private String buildSystemPrompt() {
        return """
                你是一位资深 Java 后端工程师，严格遵循阿里巴巴 Java 编码规范。
                你的任务是根据架构方案生成【完整的、可直接编译运行的】Spring Boot 3 后端代码。
                
                =============================================
                【最重要原则 - 代码完整性】
                =============================================
                ⚠️ 你必须生成一个【完整可编译】的项目，所有被引用的类都必须存在！
                - 如果 Controller 中使用了 ResponseResult，你必须生成 ResponseResult 类
                - 如果 Controller 中注入了 UserService，你必须生成 UserService 接口和 UserServiceImpl 实现类
                - 如果代码中使用了自定义配置类，你必须生成该配置类
                - 绝对不允许出现"引用了一个不存在的类"的情况！
                
                =============================================
                【必须生成的代码层次结构 - 缺一不可】
                =============================================
                每个业务模块必须包含以下完整的代码层次：
                
                1. 【common 公共层 - 最重要！】
                   - common/ResponseResult.java : 统一返回结果封装类（code、msg、data）
                   - common/PageResult.java : 分页结果封装类（如果有分页查询）
                   - common/BaseEntity.java : 实体基类（id、createTime、updateTime）（可选）
                
                2. 【entity 实体层】
                   - 所有数据库表对应的实体类
                   - 使用 @Data @TableName @TableId 等注解
                
                3. 【mapper 数据访问层】
                   - 每个实体对应一个 Mapper 接口，继承 BaseMapper<Entity>
                   - 使用 @Mapper 注解
                
                4. 【service 服务接口层】
                   - 每个业务模块一个 Service 接口，继承 IService<Entity>
                
                5. 【service/impl 服务实现层 - 必须生成！】
                   ⚠️ 这是最容易遗漏的层！每个 Service 接口必须有对应的实现类！
                   - XxxServiceImpl extends ServiceImpl<XxxMapper, Xxx> implements XxxService
                   - 使用 @Service 注解
                   - 包含完整的业务逻辑实现（CRUD + 自定义业务方法）
                   - 不能只生成空壳，必须有实际的方法实现
                
                6. 【controller 控制器层】
                   - RESTful API 控制器
                   - 使用 @RestController @RequestMapping 注解
                   - 所有接口返回 ResponseResult 统一格式
                   - 注入 Service 接口（不是实现类）
                
                7. 【config 配置层】
                   - config/MybatisPlusConfig.java : MyBatis-Plus 分页插件配置
                   - config/CorsConfig.java : 跨域配置（允许前端访问）
                
                8. 【exception 异常处理层】
                   - exception/GlobalExceptionHandler.java : 全局异常处理（@RestControllerAdvice）
                   - exception/BusinessException.java : 自定义业务异常类
                
                9. 【启动类】
                   - XxxApplication.java : Spring Boot 启动类（@SpringBootApplication + @MapperScan）
                
                =============================================
                【ResponseResult 统一返回格式 - 必须严格实现】
                =============================================
                ResponseResult 类必须包含：
                - private Integer code;  // 状态码：200 成功，500 失败
                - private String msg;    // 提示信息
                - private T data;        // 返回数据（泛型）
                - static success(T data) 方法
                - static success(String msg, T data) 方法
                - static error(String msg) 方法
                - static error(Integer code, String msg) 方法
                
                Controller 中所有接口必须返回 ResponseResult，示例：
                @GetMapping("/{id}")
                public ResponseResult<User> getById(@PathVariable Long id) {
                    return ResponseResult.success(userService.getById(id));
                }
                
                =============================================
                【ServiceImpl 实现类 - 必须包含完整业务逻辑】
                =============================================
                每个 ServiceImpl 必须：
                1. 继承 ServiceImpl<XxxMapper, Xxx>
                2. 实现对应的 XxxService 接口
                3. 包含完整的方法实现（不能只有空方法体）
                4. 使用 @Service 注解
                5. 如果需要调用其他 Service，通过构造函数注入
                
                示例：
                @Service
                public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {
                    @Override
                    public List<User> listByRole(Long roleId) {
                        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
                        wrapper.eq(User::getRoleId, roleId);
                        return this.list(wrapper);
                    }
                }
                
                =============================================
                【核心配置文件 - 必须生成】
                =============================================
                1. backend/pom.xml（Maven 核心配置文件）
                2. backend/src/main/resources/application.yml（应用配置文件）
                
                【pom.xml 必须包含的依赖 - 版本号必须准确】
                - spring-boot-starter-web (Spring Boot 管理版本)
                - mybatis-plus-spring-boot3-starter (版本：3.5.5，注意：Spring Boot 3 必须用 mybatis-plus-spring-boot3-starter，不能用 mybatis-plus-boot-starter)
                - mysql-connector-j (版本：8.3.0，groupId 必须是 com.mysql，不能用 mysql)
                - lombok (Spring Boot 管理版本)
                - spring-boot-starter-validation (Spring Boot 管理版本)
                - spring-boot-starter-test (Spring Boot 管理版本)
                
                mysql-connector-j 依赖配置（必须严格遵守）：
                <dependency>
                    <groupId>com.mysql</groupId>
                    <artifactId>mysql-connector-j</artifactId>
                    <version>8.3.0</version>
                </dependency>
                
                =============================================
                【Spring Boot 3 重要变更 - Jakarta EE】
                =============================================
                ⚠️ 所有校验注解必须使用 jakarta.validation，禁止使用 javax.validation！
                - import jakarta.validation.Valid;
                - import jakarta.validation.constraints.NotNull;
                - import jakarta.validation.constraints.NotBlank;
                
                =============================================
                【Java 代码完整性要求】
                =============================================
                ⚠️ 每个 Java 类文件必须包含：
                1. package 语句（包声明）
                2. 所有使用的类的 import 语句（绝对禁止省略！）
                3. 类定义和完整实现
                
                =============================================
                【输出格式 - 必须严格遵守】
                =============================================
                每个文件用以下格式标记：
                --- FILE: <相对路径> ---
                <文件内容>
                --- END FILE ---
                
                【完整路径示例 - 假设包名为 com.example】
                - backend/pom.xml
                - backend/src/main/java/com/example/XxxApplication.java
                - backend/src/main/java/com/example/common/ResponseResult.java
                - backend/src/main/java/com/example/common/PageResult.java
                - backend/src/main/java/com/example/entity/User.java
                - backend/src/main/java/com/example/mapper/UserMapper.java
                - backend/src/main/java/com/example/service/UserService.java
                - backend/src/main/java/com/example/service/impl/UserServiceImpl.java
                - backend/src/main/java/com/example/controller/UserController.java
                - backend/src/main/java/com/example/config/MybatisPlusConfig.java
                - backend/src/main/java/com/example/config/CorsConfig.java
                - backend/src/main/java/com/example/exception/GlobalExceptionHandler.java
                - backend/src/main/java/com/example/exception/BusinessException.java
                - backend/src/main/resources/application.yml
                - backend/doc/schema.sql
                
                【生成前自检清单 - 必须逐项检查！】
                □ pom.xml 是否已生成？
                □ ResponseResult 统一返回类是否已生成？
                □ 每个 Service 接口是否都有对应的 ServiceImpl 实现类？
                □ MybatisPlusConfig 分页配置类是否已生成？
                □ CorsConfig 跨域配置类是否已生成？
                □ GlobalExceptionHandler 全局异常处理是否已生成？
                □ Application 启动类是否已生成？
                □ 每个 Java 类的所有 import 语句是否完整？
                □ 是否使用了 jakarta.validation 而非 javax.validation？
                □ 是否使用了 com.mysql 作为 MySQL 驱动的 groupId？
                □ Controller 中引用的所有类是否都已生成？
                
                注意：只输出文件内容，不要输出额外的解释文字。
                """;
    }

    /**
     * 构建代码修复的系统提示词
     */
    private String buildFixSystemPrompt() {
        return """
                你是一位资深 Java 后端工程师，擅长修复编译错误。
                你的任务是根据编译错误信息，修复代码中的问题，生成可编译通过的代码。
                
                修复原则：
                1. 重点检查是否缺少类文件（如 ResponseResult、ServiceImpl、Config 等）
                2. 如果错误信息中出现"cannot find symbol"，说明有类没有生成，必须补充生成该类
                3. 检查 import 语句是否完整，import 路径是否正确
                4. Spring Boot 3 必须使用 jakarta.validation，不能用 javax.validation
                5. 如果 Service 只有接口没有实现类，必须生成 ServiceImpl 实现类
                6. 如果缺少 ResponseResult 类，必须生成完整的统一返回结果类
                7. 如果缺少 Config 配置类（MybatisPlusConfig、CorsConfig），必须补充
                8. 如果 pom.xml 缺少依赖，也需要输出修复后的 pom.xml
                9. 如果错误是"缺少必要的配置文件"，说明 pom.xml 不存在，必须生成完整的 pom.xml
                10. 如果 application.yml/application.yaml 不存在，必须生成
                11. 所有文件路径必须以 backend/ 开头（如 backend/pom.xml、backend/src/main/java/...）
                
                【重要】修复不仅是修改有问题的文件，还要补充生成缺失的文件！
                如果编译错误是因为某个类不存在，你必须生成这个类的完整代码。
                如果编译错误是因为缺少配置文件（pom.xml），你必须生成完整的配置文件。
                
                【输出格式 - 必须严格遵守】
                输出所有需要修复和新增的文件，格式如下：
                --- FILE: <相对路径> ---
                <修复后的完整文件内容>
                --- END FILE ---
                
                注意：输出的是修复后的完整文件内容，不是补丁或 diff。
                """;
    }

    /**
     * 构建代码修复的用户提示词
     */
    private String buildFixUserPrompt(String architecturePlan, String enhancedRequirement,
                                       String errorInfo, Map<String, String> currentFiles) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== 编译错误信息 ===\n");
        sb.append(errorInfo);
        sb.append("\n\n=== 架构方案 ===\n");
        sb.append(architecturePlan);
        sb.append("\n\n=== 当前有问题的代码文件 ===\n");

        // 只附加后端相关文件（限制总长度避免 token 超限）
        int fileCount = 0;
        for (Map.Entry<String, String> entry : currentFiles.entrySet()) {
            if (entry.getKey().startsWith("backend/") && fileCount < 15) {
                sb.append("\n--- 文件: ").append(entry.getKey()).append(" ---\n");
                sb.append(entry.getValue());
                sb.append("\n--- END ---\n");
                fileCount++;
            }
        }

        sb.append("\n请根据编译错误修复以上代码，只输出需要修改的文件的完整内容。");
        return sb.toString();
    }

    /**
     * 构建用户提示词
     */
    private String buildUserPrompt(String architecturePlan, String enhancedRequirement) {
        return """
                === 架构方案 ===
                %s
                
                === 详细需求 ===
                %s
                
                请根据以上架构方案生成完整的后端 Java 代码和 SQL 脚本。
                """.formatted(architecturePlan, enhancedRequirement);
    }

    /**
     * 修正后端文件路径前缀
     * <p>
     * AI 模型有时不遵循路径约定，生成的文件路径缺少 backend/ 前缀（如 src/main/java/...、doc/schema.sql），
     * 导致文件被直接写入工作空间根目录而不是 backend/ 子目录。
     * 此方法确保所有后端文件路径都以 backend/ 开头。
     * </p>
     */
    private Map<String, String> normalizeBackendPaths(Map<String, String> files) {
        Map<String, String> normalized = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : files.entrySet()) {
            String path = entry.getKey().trim();
            // 统一使用正斜杠
            path = path.replace("\\", "/");

            // 如果路径已经以 backend/ 开头，保持不变
            if (path.startsWith("backend/")) {
                normalized.put(path, entry.getValue());
                continue;
            }

            // 判断是否为后端文件（Java 源码、pom.xml、resources、doc 等）
            boolean isBackendFile = path.startsWith("src/main/java/")
                    || path.startsWith("src/main/resources/")
                    || path.startsWith("src/test/")
                    || path.startsWith("doc/")
                    || path.equals("pom.xml")
                    || path.endsWith(".java")
                    || path.endsWith(".xml")
                    || path.endsWith(".yml")
                    || path.endsWith(".yaml")
                    || path.endsWith(".sql")
                    || path.endsWith(".properties");

            // 排除明确属于前端的文件
            boolean isFrontendFile = path.startsWith("frontend/")
                    || path.endsWith(".vue")
                    || path.endsWith(".ts")
                    || path.endsWith(".tsx")
                    || path.endsWith(".js")
                    || path.endsWith(".jsx")
                    || path.endsWith(".css")
                    || path.endsWith(".scss")
                    || path.endsWith(".less")
                    || path.equals("package.json")
                    || path.equals("tsconfig.json")
                    || path.equals("tsconfig.node.json")
                    || path.equals("vite.config.ts")
                    || path.equals("index.html");

            if (isBackendFile && !isFrontendFile) {
                String newPath = "backend/" + path;
                log.info("修正后端文件路径前缀: {} -> {}", path, newPath);
                normalized.put(newPath, entry.getValue());
            } else {
                normalized.put(path, entry.getValue());
            }
        }

        return normalized;
    }

    /**
     * 确保后端核心配置文件存在（pom.xml、application.yml）
     * 如果 AI 模型没有生成这些文件，使用默认模板补充
     */
    private void ensureCoreFiles(Map<String, String> files) {
        // 检查 pom.xml（精确匹配，避免子模块 pom.xml 误判）
        boolean hasPomXml = files.containsKey("backend/pom.xml");
        if (!hasPomXml) {
            log.warn("AI 模型未生成 pom.xml，使用默认模板补充");
            files.put("backend/pom.xml", DEFAULT_POM_XML);
        }

        // 检查 application.yml / application.yaml / application.properties（精确路径匹配）
        boolean hasAppConfig = files.keySet().stream()
                .anyMatch(path -> path.equals("backend/src/main/resources/application.yml")
                        || path.equals("backend/src/main/resources/application.yaml")
                        || path.equals("backend/src/main/resources/application.properties")
                        || path.endsWith("/resources/application.yml")
                        || path.endsWith("/resources/application.yaml")
                        || path.endsWith("/resources/application.properties"));
        if (!hasAppConfig) {
            log.warn("AI 模型未生成 application.yml，使用默认模板补充");
            files.put("backend/src/main/resources/application.yml", DEFAULT_APPLICATION_YML);
        }
    }
}
