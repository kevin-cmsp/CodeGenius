package com.codegenius.agent;

import com.codegenius.model.TaskContext;
import com.codegenius.service.BailianService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * AI架构师Agent
 * <p>
 * 根据增强需求和项目分析结果，调用百炼 qwen-max 模型生成架构方案。
 * 输出 JSON 格式的架构设计，包含模块划分、实体设计、API 接口和数据库表结构。
 * </p>
 */
@Component
public class ArchitectAgent {

    private static final Logger log = LoggerFactory.getLogger(ArchitectAgent.class);

    private final BailianService bailianService;

    @Value("${bailei.model.architect:qwen-max}")
    private String architectModel;

    public ArchitectAgent(BailianService bailianService) {
        this.bailianService = bailianService;
    }

    /**
     * 生成架构方案并存入上下文
     */
    public void design(TaskContext context) {
        log.info("架构设计开始: taskId={}", context.getTaskId());

        String enhancedRequirement = context.getEnhancedRequirement();
        if (enhancedRequirement == null || enhancedRequirement.isBlank()) {
            throw new IllegalStateException("增强需求为空，无法进行架构设计");
        }

        // 拼接项目分析结果（如果有）
        String analysisInfo = buildAnalysisInfo(context);

        String systemPrompt = buildSystemPrompt();
        String userPrompt = buildUserPrompt(enhancedRequirement, analysisInfo);

        // 调用百炼 qwen-max 模型
        String architecturePlan = bailianService.callGeneration(architectModel, systemPrompt, userPrompt);

        // 将架构方案存入上下文
        context.setArchitecturePlan(architecturePlan);

        log.info("架构设计完成: taskId={}, planLength={}", context.getTaskId(), architecturePlan.length());
    }

    /**
     * 从项目分析结果构建补充信息
     */
    private String buildAnalysisInfo(TaskContext context) {
        Map<String, Object> analysis = context.getProjectAnalysis();
        if (analysis == null || analysis.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("\n\n=== 现有项目分析结果 ===\n");
        for (Map.Entry<String, Object> entry : analysis.entrySet()) {
            sb.append("- ").append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
        }
        return sb.toString();
    }

    /**
     * 构建系统提示词
     */
    private String buildSystemPrompt() {
        return """
                你是一位资深软件架构师，拥有丰富的全栈项目设计经验。
                你的任务是根据用户需求生成完整、可落地的架构方案。
                
                技术栈固定要求：
                - 后端：Spring Boot 3 + Java 17（严格遵循阿里巴巴编码规范）
                - 前端：Vue 3 + TypeScript + Vite + Element Plus + Pinia
                - 数据库：MySQL 5.7
                
                =============================================
                【后端代码层次结构 - 架构设计必须覆盖】
                =============================================
                后端代码必须包含以下完整的层次结构，backendFileList 中必须列出所有文件：
                1. common 公共层：ResponseResult（统一返回格式）、PageResult（分页结果）
                2. entity 实体层：所有数据库表对应的实体类
                3. mapper 数据访问层：每个实体的 Mapper 接口
                4. service 服务接口层：每个模块的 Service 接口（继承 IService）
                5. service/impl 服务实现层：每个 Service 接口的实现类（继承 ServiceImpl）
                6. controller 控制器层：RESTful API 控制器
                7. config 配置层：MybatisPlusConfig（分页插件）、CorsConfig（跨域配置）
                8. exception 异常处理层：GlobalExceptionHandler（全局异常处理）、BusinessException（业务异常）
                9. Application 启动类
                
                ⚠️ 重要：backendFileList 必须列出以上所有层次的文件，不能遗漏 service/impl、common、config、exception！
                
                你必须输出严格的 JSON 格式（不要包含 markdown 代码块标记），包含以下字段：
                {
                  "projectName": "项目名称",
                  "description": "项目简述",
                  "modules": [
                    {
                      "name": "模块名",
                      "description": "模块职责",
                      "backendPackage": "后端包路径",
                      "frontendPath": "前端目录路径"
                    }
                  ],
                  "entities": [
                    {
                      "name": "实体名（PascalCase）",
                      "tableName": "数据库表名（snake_case）",
                      "fields": [
                        { "name": "字段名", "type": "Java类型", "dbType": "数据库类型", "comment": "字段说明", "nullable": false }
                      ]
                    }
                  ],
                  "apis": [
                    {
                      "method": "GET/POST/PUT/DELETE",
                      "path": "/api/xxx",
                      "description": "接口说明",
                      "module": "所属模块",
                      "requestBody": "请求体说明（可选）",
                      "responseBody": "响应体说明（统一使用 ResponseResult 包装）"
                    }
                  ],
                  "dbTables": [
                    {
                      "tableName": "表名",
                      "comment": "表说明",
                      "columns": [
                        { "name": "列名", "type": "MySQL类型", "comment": "说明", "primaryKey": false, "autoIncrement": false, "nullable": false }
                      ]
                    }
                  ],
                  "backendFileList": [
                    "src/main/java/com/example/XxxApplication.java",
                    "src/main/java/com/example/common/ResponseResult.java",
                    "src/main/java/com/example/common/PageResult.java",
                    "src/main/java/com/example/config/MybatisPlusConfig.java",
                    "src/main/java/com/example/config/CorsConfig.java",
                    "src/main/java/com/example/exception/GlobalExceptionHandler.java",
                    "src/main/java/com/example/exception/BusinessException.java",
                    "src/main/java/com/example/entity/User.java",
                    "src/main/java/com/example/mapper/UserMapper.java",
                    "src/main/java/com/example/service/UserService.java",
                    "src/main/java/com/example/service/impl/UserServiceImpl.java",
                    "src/main/java/com/example/controller/UserController.java"
                  ],
                  "frontendFileList": [
                    "src/main.ts",
                    "src/App.vue",
                    "src/router/index.ts",
                    "src/api/user.ts",
                    "src/views/UserListView.vue",
                    "src/store/user.ts",
                    "src/types/index.ts"
                  ]
                }
                
                【backendFileList 自检】
                □ 是否包含 Application 启动类？
                □ 是否包含 common/ResponseResult.java？
                □ 每个 Service 接口是否都有对应的 service/impl/XxxServiceImpl.java？
                □ 是否包含 config/MybatisPlusConfig.java 和 config/CorsConfig.java？
                □ 是否包含 exception/GlobalExceptionHandler.java？
                """;
    }

    /**
     * 构建用户提示词
     */
    private String buildUserPrompt(String enhancedRequirement, String analysisInfo) {
        return "请根据以下需求生成完整的架构方案：\n\n" + enhancedRequirement + analysisInfo;
    }
}
