# CodeGenius Backend - 智能代码生成助手后端服务

## 项目概述

CodeGenius 后端服务基于 Spring Boot 3 构建，采用多 Agent 协同架构，通过可配置工作流编排实现从需求解析到编译验证的全流程自动化代码生成。核心亮点包括：**智能编译验证双模式**（Docker/本地自动切换）、**三层代码审核体系**（静态规则 + AI 审查 + 质量门禁）、**源代码语义分析**（JavaParser AST 解析）、**版本控制与回滚**（自动备份 + 一键回滚）、**自动生成单元测试**。

## 技术栈

| 组件 | 版本 | 用途 |
|------|------|------|
| Java | 17 | 开发语言（LTS） |
| Spring Boot | 3.2.5 | 应用框架 |
| Spring WebSocket | - | STOMP + SockJS 实时通信 |
| Spring Data Redis | - | 速率限制后端存储 |
| Spring Boot Actuator | - | 健康检查和运维指标 |
| DashScope SDK | 2.14.0 | 百炼大模型 API（Qwen-Max/Coder/VL） |
| JavaParser | 3.25.10 | Java 源代码 AST 语义分析 |
| java-diff-utils | 4.12 | 代码差异对比（Unified Diff 格式） |
| SpringDoc OpenAPI | 2.5.0 | Swagger UI 自动 API 文档 |
| Bucket4j | 8.10.1 | 令牌桶限流（API 速率限制） |
| Apache POI | 5.2.5 | DOCX 文档解析 |
| Jackson | - | JSON 序列化 |
| Commons IO | 2.16.1 | IO 操作工具 |

## 前置依赖（重要）

### Redis（必需）

后端使用 Redis 支持速率限制功能。请确保 Redis 服务已启动：

```bash
# Docker 方式启动 Redis（推荐）
docker run -d --name codegenius-redis -p 6379:6379 redis:7-alpine

# 或者直接安装 Redis
# Windows: 下载 https://github.com/microsoftarchive/redis/releases
# Linux: sudo apt install redis-server && sudo systemctl start redis
# macOS: brew install redis && brew services start redis
```

Redis 配置（application.yaml 中已默认配置）：

```yaml
spring:
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
      password: ${REDIS_PASSWORD:}     # 无密码可留空
      database: 0
```

如无法提供 Redis，可在 `RateLimitFilter` 中禁用速率限制（注释 `@Component` 注解）。

## 快速开始

### 环境要求

- JDK 17+
- Maven 3.8+
- Redis 6+（用于速率限制）
- （可选）Docker 20.10+（用于容器隔离编译）

### 启动步骤

```bash
# 1. 确保 Redis 已启动
redis-cli ping   # 应返回 PONG

# 2. 编译项目
mvn clean compile -DskipTests

# 3. 配置环境变量
export BAILEI_API_KEY=sk-your-api-key
export WORKSPACE_PATH=/projects/user-projects

# 4. 启动服务
mvn spring-boot:run
```

服务默认监听 `http://localhost:8080`。
Swagger UI 地址：`http://localhost:8080/swagger-ui.html`

### 配置说明

核心配置文件：`src/main/resources/application.yaml`

```yaml
workspace:
  path: "${WORKSPACE_PATH:D:/CodeGeniusWorkspace}"

bailei:
  api-key: "${BAILEI_API_KEY:sk-xxx}"
  model:
    architect: "qwen-max"        # 架构设计 + AI代码审查模型
    coder: "qwen-coder"          # 代码生成 + 测试生成 + 错误修复模型
    vl: "qwen-vl-max"            # 图片识别模型

# 工作流配置
workflow:
  default-mode: full             # 可选: full / code-only / quick-prototype
  interactive-confirm: false     # 架构设计后是否等待用户确认
  parallel-codegen: true         # 是否并行生成前后端代码

# 代码审查配置
code-review:
  ai-review-enabled: true        # 是否启用 AI 代码审查
  quality-gate-threshold: 10     # 质量门禁：问题数超过此值则阻断

# 速率限制
rate-limit:
  requests-per-minute: 20
  tasks-per-hour: 10

# 资源监控阈值
resource-monitor:
  cpu-warning-percent: 80
  memory-max-per-task-mb: 1024
  disk-min-free-gb: 5

# 审计日志
audit:
  enabled: true
  log-dir: "${workspace.path}/.codegenius/audit"

compile-validation:
  timeout:
    backend: 300                 # 后端编译超时（秒）
    frontend: 180                # 前端编译超时（秒）
  max-retry: 2                   # 编译失败最大重试次数
```

## 项目结构

```
backend/
├── src/main/java/com/codegenius/
│   ├── CodeGeniusApplication.java          # 启动类
│   ├── agent/                              # Agent 模块（核心）
│   │   ├── EnvironmentDetector.java        # 环境检测器（Docker/本地自动识别）
│   │   ├── CompileValidatorAgent.java      # 编译验证Agent（智能错误分类+AI修复建议）
│   │   ├── LocalCompiler.java              # 本地编译执行器（安全三重保障）
│   │   ├── DockerCompiler.java             # Docker编译执行器（容器隔离）
│   │   ├── WorkflowCoordinatorAgent.java   # 工作流协调器（可配置模式+并行执行）
│   │   ├── MultiModalParserAgent.java      # 多模态解析Agent（文档+图片）
│   │   ├── ProjectAnalysisAgent.java       # 工程分析Agent（集成AST深度分析）
│   │   ├── SourceCodeAnalyzer.java         # 源代码语义分析器（JavaParser/TS正则）
│   │   ├── ArchitectAgent.java             # AI架构师Agent
│   │   ├── JavaBackendEngineerAgent.java   # Java后端工程师Agent
│   │   ├── FrontendEngineerAgent.java      # 前端工程师Agent
│   │   ├── CodeReviewAgent.java            # 代码审核Agent（三层审核体系）
│   │   ├── TestGeneratorAgent.java         # 测试代码生成Agent（JUnit5/Vitest）
│   │   ├── FileSystemAgent.java            # 文件系统Agent（自动备份+回滚）
│   │   └── UserInteractionAgent.java       # 用户交互Agent
│   ├── security/                           # 安全模块
│   │   ├── CommandWhitelist.java           # 命令硬编码白名单
│   │   ├── PathValidator.java              # 路径沙箱校验器
│   │   └── RateLimitFilter.java            # IP限流过滤器（Bucket4j令牌桶）
│   ├── model/                              # 数据模型
│   │   ├── CompileMode.java                # 编译模式枚举（DOCKER/LOCAL）
│   │   ├── ProjectType.java                # 项目类型枚举（BACKEND/FRONTEND）
│   │   ├── TaskStatus.java                 # 任务状态枚举
│   │   ├── CompileResult.java              # 编译结果（含修复建议）
│   │   ├── CompileError.java               # 编译错误定位
│   │   ├── TaskContext.java                # 任务执行上下文
│   │   ├── TaskStep.java                   # 任务步骤
│   │   └── FileChange.java                # 文件变更记录
│   ├── controller/                         # REST API 控制器（含OpenAPI注解）
│   │   ├── TaskController.java             # 任务管理接口（创建/查询/回滚/差异/资源）
│   │   └── FileUploadController.java       # 文件上传接口
│   ├── service/                            # 业务服务
│   │   ├── TaskService.java                # 任务管理服务
│   │   ├── BailianService.java             # 百炼 DashScope API 调用基础服务
│   │   ├── WebSocketNotificationService.java # WebSocket 消息推送（含步骤进度）
│   │   ├── FileUploadService.java          # 文件上传服务
│   │   ├── DiffService.java                # 代码差异对比服务（Unified Diff）
│   │   ├── AuditLogService.java            # 审计日志服务（按天归档）
│   │   └── ResourceMonitorService.java     # 资源监控服务（CPU/内存/磁盘）
│   └── config/                             # 配置类
│       ├── WebSocketConfig.java            # WebSocket 配置
│       ├── WebConfig.java                  # CORS 配置
│       └── AsyncConfig.java                # 异步线程池配置
├── src/main/resources/
│   ├── application.yaml                    # 应用配置（含Redis/SpringDoc/审计等）
│   └── alibaba-checkstyle.xml              # 阿里巴巴编码规范检查配置
└── pom.xml                                 # Maven 构建配置
```

## 架构设计

### 多 Agent 协同工作流（可配置）

系统支持三种工作流模式：

| 模式 | 步骤 | 说明 |
|------|------|------|
| **full**（默认） | 解析->分析->架构->编码->审核->测试->写入->编译 | 完整流程，包含质量保障 |
| **code-only** | 解析->架构->编码->审核->写入 | 跳过分析和编译验证 |
| **quick-prototype** | 解析->编码->写入 | 最快速度生成原型代码 |

**Full 模式完整流程（支持前后端并行生成）：**

```
用户需求输入
    |
    v
[1] MultiModalParserAgent       -- 多模态解析（文档/图片/DOCX）
    |
    v
[2] ProjectAnalysisAgent        -- 工程分析 + 源代码AST深度分析
    |
    v
[3] ArchitectAgent              -- AI 架构方案设计
    |
    v
[4] JavaBackendEngineerAgent ----+
    |                            |  <- 并行执行（parallel-codegen: true）
[5] FrontendEngineerAgent   ----+
    |
    v
[6] CodeReviewAgent             -- 三层审核（静态规则+AI审查+质量门禁）
    |
    v
[7] TestGeneratorAgent          -- 自动生成单元测试（JUnit5/Vitest）
    |
    v
[8] FileSystemAgent             -- 自动备份 + 安全写入（路径沙箱）
    |
    v
[9] CompileValidatorAgent       -- 编译验证 + 智能错误分析 + AI修复建议
    |
    v
完成 --> WebSocket 推送变更摘要 + 步骤进度（Step N/M）
```

### 新增功能详解

#### 1. 源代码语义分析（SourceCodeAnalyzer）

- **Java**：使用 JavaParser 3.25.10 解析 AST，提取类声明、方法签名、注解、REST 路径、继承关系
- **TypeScript/Vue**：使用正则表达式提取 exports、imports、props、emits、API 端点
- **代码知识图谱**：自动分类 Controller/Service/Entity，构建项目理解

#### 2. 三层代码审核体系（CodeReviewAgent）

| 层级 | 检查项 | 说明 |
|------|--------|------|
| 第一层：构建文件安全 | pom.xml 危险插件、package.json 危险脚本 | 阻断高风险操作 |
| 第二层：静态规则扫描 | Java 规则（System.exit/Runtime.exec 等）、TS 规则（eval/innerHTML 等） | 逐行匹配 |
| 第三层：AI 代码审查 | 调用 qwen-max 模型分析安全/性能/规范/逻辑问题 | 智能发现深层问题 |

质量门禁：严重问题（CRITICAL）直接阻断，总问题数超过阈值（默认10）不通过。

#### 3. 智能编译错误处理（CompileValidatorAgent）

- **错误分类**：语法错误、符号未找到、缺少依赖、类型不匹配、注解错误、访问权限
- **错误知识库**：内置常见编译错误的快速修复建议（16+ 条目）
- **AI 自动修复**：调用 qwen-coder 模型分析错误并生成修复方案

#### 4. 版本控制与回滚（FileSystemAgent）

- 修改文件前自动备份到 `.codegenius/backup/{taskId}/` 目录
- 支持按任务 ID 一键回滚所有文件变更
- 支持备份目录与当前目录的差异对比（DiffService）

#### 5. 测试代码自动生成（TestGeneratorAgent）

- **后端**：JUnit 5 + Mockito + MockMvc，覆盖 Controller 和 Service
- **前端**：Vitest + Vue Test Utils + createTestingPinia

#### 6. 安全增强

- **IP 限流**：Bucket4j 令牌桶算法，每分钟 20 次 API 请求
- **审计日志**：文件操作、任务操作、安全事件分类记录，按天归档
- **资源监控**：CPU/内存/磁盘实时监控，磁盘不足时阻断任务

## REST API 接口

### 任务管理

| 方法 | 端点 | 功能 | 请求体 |
|------|------|------|--------|
| POST | `/api/task/create` | 创建代码生成任务 | `{ "requirement": "...", "projectPath": "...", "filePaths": [...], "workflowMode": "full" }` |
| GET | `/api/task/{taskId}` | 查询任务状态和详情 | - |
| POST | `/api/task/{taskId}/rollback` | 回滚任务文件变更 | - |
| GET | `/api/task/{taskId}/diff` | 查看代码差异（Unified Diff） | - |
| GET | `/api/task/environment` | 获取环境信息 | - |
| GET | `/api/task/system/resources` | 获取系统资源状态 | - |
| GET | `/api/task/workflow/modes` | 获取工作流模式列表 | - |

### 文件上传

| 方法 | 端点 | 功能 | 格式 |
|------|------|------|------|
| POST | `/api/upload` | 上传附件（文档/图片） | multipart/form-data |

### API 文档

启动后访问 Swagger UI 查看完整 API 文档：

```
http://localhost:8080/swagger-ui.html
http://localhost:8080/v3/api-docs
```

### 响应示例

**创建任务：**
```json
{
  "taskId": "a1b2c3d4e5f67890",
  "status": "PENDING",
  "compileMode": "LOCAL"
}
```

**回滚任务：**
```json
{
  "taskId": "a1b2c3d4e5f67890",
  "rollbackCount": 5,
  "message": "已成功回滚 5 个文件"
}
```

**系统资源状态：**
```json
{
  "cpuLoadPercent": 25.3,
  "cpuWarningThreshold": 80,
  "availableProcessors": 8,
  "heapUsedMb": 256,
  "heapMaxMb": 1024,
  "heapUsagePercent": 25.0,
  "diskTotalGb": 500,
  "diskFreeGb": 200,
  "diskMinFreeGb": 5,
  "warnings": []
}
```

## WebSocket 通信

### 连接端点

```
ws://localhost:8080/ws   (STOMP over SockJS)
```

### 消息格式

```json
{
  "taskId": "a1b2c3d4e5f67890",
  "type": "progress",
  "stepName": "代码质量审核",
  "status": "RUNNING",
  "agentName": "Step 6/9",
  "timestamp": "2026-03-27T10:30:50"
}
```

**消息类型（type）**：`info` | `warning` | `success` | `error` | `progress`

进度消息中 `agentName` 字段包含步骤序号信息（如 `Step 3/9`）。

## 编译验证

```bash
# 编译后端项目
mvn clean compile -DskipTests

# 预期输出
[INFO] BUILD SUCCESS
[INFO] Compiling 39 source files with javac [debug release 17]
```
