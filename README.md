# CodeGenius - 智能代码生成助手

生成的代码还存在问题，编译不通过。现在还在调试完善阶段！！！

> 基于多 Agent 协作架构的 AI 驱动代码生成平台，支持从自然语言需求到可编译运行的完整工程代码的自动化生成。

## 目录

- [项目简介](#项目简介)
- [系统架构](#系统架构)
- [技术栈](#技术栈)
- [项目结构](#项目结构)
- [核心模块说明](#核心模块说明)
- [工作流程](#工作流程)
- [API 接口](#api-接口)
- [安全机制](#安全机制)
- [环境要求](#环境要求)
- [快速启动](#快速启动)
- [配置说明](#配置说明)
- [Docker 部署](#docker-部署)

---

## 项目简介

CodeGenius 是一个智能代码生成助手，用户通过自然语言描述需求（可附带设计稿、文档等多模态附件），系统自动完成以下全流程：

1. **需求解析** - 多模态内容解析（文本 + 图片 + 文档）
2. **项目分析** - 已有代码库的技术栈和结构分析
3. **架构设计** - AI 驱动的系统架构方案生成
4. **代码生成** - 前后端代码并行生成
5. **代码审查** - 三层质量门禁（静态分析 + AI 审查 + 安全扫描）
6. **编译验证** - Docker 隔离编译或本地编译验证
7. **自动修复** - 编译失败时的智能错误修复循环

---

## 系统架构

### 整体架构图

```
┌─────────────────────────────────────────────────────────────────────┐
│                        Frontend (Vue 3 + TypeScript)                │
│  ┌──────────┐  ┌──────────────────┐  ┌─────────────────────────┐   │
│  │ ChatPanel │  │ TaskProgressPanel│  │ CodeDiffViewer/Mermaid  │   │
│  └────┬─────┘  └────────┬─────────┘  └────────────┬────────────┘   │
│       │                 │                          │                │
│  ┌────▼─────────────────▼──────────────────────────▼────────────┐  │
│  │              Pinia Store (taskStore)                          │  │
│  └────┬─────────────────────────────────────────────────────────┘  │
│       │  HTTP REST          │  WebSocket (STOMP/SockJS)            │
└───────┼─────────────────────┼──────────────────────────────────────┘
        │                     │
┌───────▼─────────────────────▼──────────────────────────────────────┐
│                     Backend (Spring Boot 3)                        │
│                                                                    │
│  ┌──────────────────── Controller Layer ────────────────────────┐  │
│  │  TaskController (/api/task/*)  │  FileUploadController       │  │
│  └──────────────────────┬──────────────────────────────────────┘  │
│                         │                                         │
│  ┌──────────────────── Service Layer ──────────────────────────┐  │
│  │  TaskService → TaskAsyncExecutor (异步执行)                  │  │
│  │  BailianService (百炼 AI API)                                │  │
│  │  WebSocketNotificationService (实时推送)                     │  │
│  │  AuditLogService | DiffService | ResourceMonitorService     │  │
│  └──────────────────────┬──────────────────────────────────────┘  │
│                         │                                         │
│  ┌──────────────────── Agent Layer (核心) ─────────────────────┐  │
│  │                                                              │  │
│  │  ┌─────────────────────────────────────────────────────┐    │  │
│  │  │         WorkflowCoordinatorAgent (编排器)            │    │  │
│  │  │                                                     │    │  │
│  │  │  Step 1: MultiModalParserAgent (多模态解析)          │    │  │
│  │  │  Step 2: ProjectAnalysisAgent (项目分析)             │    │  │
│  │  │  Step 3: ArchitectAgent (架构设计)                   │    │  │
│  │  │  Step 4: JavaBackendEngineerAgent (后端代码生成)     │    │  │
│  │  │  Step 5: FrontendEngineerAgent (前端代码生成)        │    │  │
│  │  │  Step 6: CodeReviewAgent (代码审查)                  │    │  │
│  │  │  Step 7: TestGeneratorAgent (测试生成)               │    │  │
│  │  │  Step 8: FileSystemAgent (文件写入)                  │    │  │
│  │  │  Step 9: CompileValidatorAgent (编译验证)            │    │  │
│  │  │          ↻ 失败自动修复循环 (最多3次)                │    │  │
│  │  └─────────────────────────────────────────────────────┘    │  │
│  │                                                              │  │
│  │  支撑 Agent:                                                 │  │
│  │  ├── EnvironmentDetector (环境检测)                          │  │
│  │  ├── LocalCompiler / DockerCompiler (编译执行)               │  │
│  │  ├── SourceCodeAnalyzer (AST 分析)                          │  │
│  │  └── UserInteractionAgent (用户交互)                        │  │
│  └──────────────────────────────────────────────────────────────┘  │
│                                                                    │
│  ┌──────────────────── Security Layer ─────────────────────────┐  │
│  │  RateLimitFilter (令牌桶限流)                                │  │
│  │  PathValidator (路径沙箱校验)                                │  │
│  │  CommandWhitelist (命令白名单)                               │  │
│  └──────────────────────────────────────────────────────────────┘  │
└────────────────────────────────────────────────────────────────────┘
        │                                    │
        ▼                                    ▼
┌───────────────────┐              ┌──────────────────┐
│  阿里云百炼 API    │              │  Docker Engine   │
│  (DashScope SDK)  │              │  (隔离编译环境)   │
│  - qwen-max       │              │  - maven:3.9     │
│  - qwen-coder     │              │  - node:18       │
│  - qwen-vl-max    │              └──────────────────┘
└───────────────────┘
```

### 分层架构说明

| 层级 | 职责 | 关键组件 |
|------|------|---------|
| **前端展示层** | 用户交互、实时进度展示、代码差异可视化 | Vue 3 + Element Plus + Pinia + WebSocket |
| **Controller 层** | REST API 入口、参数校验 | TaskController, FileUploadController |
| **Service 层** | 业务逻辑、异步执行、AI 调用 | TaskService, BailianService, WebSocketNotificationService |
| **Agent 层** | 工作流编排、代码生成、编译验证 | WorkflowCoordinatorAgent + 9 个专职 Agent |
| **Security 层** | 限流、路径校验、命令白名单 | RateLimitFilter, PathValidator, CommandWhitelist |
| **基础设施层** | AI 模型、Docker 引擎、文件系统 | DashScope SDK, Docker, 本地文件系统 |

---

## 技术栈

### 后端

| 技术 | 版本 | 用途 |
|------|------|------|
| Java | 17 | 运行时 |
| Spring Boot | 3.2.5 | 应用框架 |
| Spring WebSocket | - | 实时消息推送 (STOMP) |
| DashScope SDK | 2.14.0 | 阿里云百炼 AI 模型调用 |
| JavaParser | 3.25.10 | Java 源代码 AST 分析 |
| java-diff-utils | 4.12 | 代码差异对比 |
| Bucket4j | 8.10.1 | 令牌桶限流 |
| Apache POI | 5.2.5 | DOCX 文档解析 |
| Redis (Lettuce) | - | 速率限制、任务缓存 |
| SpringDoc OpenAPI | 2.5.0 | API 文档 (Swagger UI) |
| MySQL Connector | 8.3.0 | 数据库连接 |
| Lombok | - | 代码简化 |

### 前端

| 技术 | 版本 | 用途 |
|------|------|------|
| Vue | 3.4 | UI 框架 (Composition API) |
| TypeScript | 5.4 | 类型安全 |
| Vite | 5.2 | 构建工具 |
| Pinia | 2.1 | 状态管理 |
| Vue Router | 4.3 | 路由管理 |
| Element Plus | 2.6 | UI 组件库 |
| Axios | 1.6 | HTTP 客户端 |
| SockJS + STOMP | - | WebSocket 通信 |
| Mermaid | 10.9 | 架构图渲染 |
| diff2html | 3.4 | 代码差异展示 |

---

## 项目结构

```
CodeGenius/
├── backend/                              # Spring Boot 后端
│   ├── pom.xml                           # Maven 依赖配置
│   └── src/main/java/com/codegenius/
│       ├── CodeGeniusApplication.java    # 启动类
│       ├── agent/                        # Agent 层 (核心)
│       │   ├── WorkflowCoordinatorAgent  #   工作流编排器
│       │   ├── MultiModalParserAgent     #   多模态解析 Agent
│       │   ├── ProjectAnalysisAgent      #   项目分析 Agent
│       │   ├── ArchitectAgent            #   架构设计 Agent
│       │   ├── JavaBackendEngineerAgent  #   Java 后端工程师 Agent
│       │   ├── FrontendEngineerAgent     #   Vue 前端工程师 Agent
│       │   ├── CodeReviewAgent           #   代码审查 Agent
│       │   ├── TestGeneratorAgent        #   测试生成 Agent
│       │   ├── CompileValidatorAgent     #   编译验证 Agent
│       │   ├── FileSystemAgent           #   文件系统 Agent
│       │   ├── SourceCodeAnalyzer        #   源码 AST 分析器
│       │   ├── EnvironmentDetector       #   环境检测器
│       │   ├── DockerCompiler            #   Docker 编译器
│       │   ├── LocalCompiler             #   本地编译器
│       │   └── UserInteractionAgent      #   用户交互 Agent
│       ├── controller/                   # Controller 层
│       │   ├── TaskController            #   任务管理 API
│       │   └── FileUploadController      #   文件上传 API
│       ├── service/                      # Service 层
│       │   ├── TaskService               #   任务生命周期管理
│       │   ├── TaskAsyncExecutor         #   异步任务执行器
│       │   ├── BailianService            #   百炼 AI API 封装
│       │   ├── FileUploadService         #   文件上传服务
│       │   ├── WebSocketNotificationService  # WebSocket 推送
│       │   ├── AuditLogService           #   审计日志服务
│       │   ├── DiffService               #   代码差异服务
│       │   └── ResourceMonitorService    #   资源监控服务
│       ├── model/                        # 数据模型
│       │   ├── TaskContext               #   任务上下文 (核心数据容器)
│       │   ├── TaskStatus                #   任务状态枚举
│       │   ├── TaskStep                  #   任务步骤
│       │   ├── CompileResult             #   编译结果
│       │   ├── CompileError              #   编译错误
│       │   ├── CompileMode               #   编译模式枚举
│       │   ├── ProjectType               #   项目类型枚举
│       │   └── FileChange                #   文件变更记录
│       ├── security/                     # 安全模块
│       │   ├── PathValidator             #   路径沙箱校验
│       │   ├── CommandWhitelist          #   命令白名单
│       │   └── RateLimitFilter           #   速率限制过滤器
│       └── config/                       # 配置模块
│           ├── WebSocketConfig           #   WebSocket 配置
│           ├── AsyncConfig               #   异步线程池配置
│           └── WebConfig                 #   CORS 配置
│
├── frontend/                             # Vue 3 前端
│   ├── package.json                      # npm 依赖配置
│   ├── index.html                        # 入口 HTML
│   ├── tsconfig.json                     # TypeScript 配置
│   └── src/
│       ├── main.ts                       # 应用入口
│       ├── App.vue                       # 根组件
│       ├── router.ts                     # 路由配置
│       ├── style.css                     # 全局样式变量
│       ├── views/
│       │   └── HomeView.vue              #   主视图 (双面板布局)
│       ├── components/
│       │   ├── ChatPanel.vue             #   对话交互面板
│       │   ├── TaskProgressPanel.vue     #   任务进度面板
│       │   ├── CodeDiffViewer.vue        #   代码差异查看器
│       │   ├── MermaidDiagram.vue        #   Mermaid 架构图渲染
│       │   └── EnvironmentTip.vue        #   环境提示组件
│       ├── store/
│       │   └── taskStore.ts              #   Pinia 状态管理
│       ├── api/
│       │   └── taskApi.ts                #   API 调用封装
│       ├── utils/
│       │   ├── websocket.ts              #   WebSocket 工具
│       │   └── fileValidator.ts          #   文件校验工具
│       └── types/
│           └── index.ts                  #   TypeScript 类型定义
│
├── scripts/                              # 运维脚本
│   ├── init-workspace.sh                 # 工作空间初始化
│   └── check-environment.sh              # 环境检测脚本
├── docker-compose.yml                    # Docker 编排配置
├── SECURITY.md                           # 安全实践指南
└── .gitignore                            # Git 忽略规则
```

---

## 核心模块说明

### Agent 协作体系

CodeGenius 的核心是一个多 Agent 协作系统，每个 Agent 负责特定领域的职责：

```
┌──────────────────────────────────────────────────────────────┐
│                  WorkflowCoordinatorAgent                     │
│                     (中央编排器)                               │
│                                                              │
│   支持三种工作流模式:                                         │
│   ├── full          完整流程 (9步，含编译验证+自动修复)        │
│   ├── code-only     仅生成代码 (5步，跳过编译)                │
│   └── quick-prototype 快速原型 (3步，最小化流程)              │
└──────────────────────────┬───────────────────────────────────┘
                           │ 按顺序调度
        ┌──────────────────┼──────────────────┐
        ▼                  ▼                  ▼
┌───────────────┐ ┌───────────────┐ ┌───────────────┐
│ MultiModal    │ │ Project       │ │ Architect     │
│ ParserAgent   │ │ AnalysisAgent │ │ Agent         │
│               │ │               │ │               │
│ 解析文本/图片  │ │ 分析现有代码库 │ │ 生成架构方案   │
│ /DOCX附件     │ │ AST分析       │ │ 模块/API/DB   │
│ 调用Qwen-VL   │ │ 技术栈检测    │ │ 调用qwen-max  │
└───────────────┘ └───────────────┘ └───────────────┘
        │                  │                  │
        ▼                  ▼                  ▼
┌───────────────┐ ┌───────────────┐ ┌───────────────┐
│ JavaBackend   │ │ Frontend      │ │ CodeReview    │
│ EngineerAgent │ │ EngineerAgent │ │ Agent         │
│               │ │               │ │               │
│ 生成Spring    │ │ 生成Vue3+TS   │ │ 三层审查:     │
│ Boot代码      │ │ 代码          │ │ 1.构建文件扫描 │
│ 自动修复导入   │ │ 自动修复依赖  │ │ 2.静态分析    │
│ 调用qwen-coder│ │ 调用qwen-coder│ │ 3.AI语义审查  │
└───────────────┘ └───────────────┘ └───────────────┘
  (可并行执行 ↑)                          │
        │                  │              │ 发现安全问题?
        ▼                  ▼              ▼
┌───────────────┐ ┌───────────────┐ ┌───────────────┐
│ TestGenerator │ │ FileSystem    │ │ Compile       │
│ Agent         │ │ Agent         │ │ ValidatorAgent│
│               │ │               │ │               │
│ JUnit5+Mockito│ │ 安全文件写入   │ │ Docker/本地   │
│ Vitest+VTU   │ │ 自动备份      │ │ 编译验证      │
│ 调用qwen-coder│ │ 支持回滚      │ │ 错误分类+修复 │
└───────────────┘ └───────────────┘ └───────┬───────┘
                                            │
                                    编译失败? │
                                            ▼
                                   ┌───────────────┐
                                   │ 自动修复循环   │
                                   │               │
                                   │ 错误分析      │
                                   │ → AI修复建议  │
                                   │ → 重新生成代码 │
                                   │ → 重新写入文件 │
                                   │ → 重新编译    │
                                   │ (最多3次)     │
                                   └───────────────┘
```

### Agent 详细说明

| Agent | 职责 | AI 模型 | 关键能力 |
|-------|------|---------|---------|
| **MultiModalParserAgent** | 多模态输入解析 | qwen-vl-max | 文本/图片/DOCX 统一解析，UI设计稿识别 |
| **ProjectAnalysisAgent** | 现有项目分析 | - | pom.xml/package.json 解析，AST 分析，关键字匹配 |
| **ArchitectAgent** | 架构设计 | qwen-max | 生成模块划分、API 设计、数据库表结构、文件清单 |
| **JavaBackendEngineerAgent** | 后端代码生成 | qwen-coder | Spring Boot 3 代码生成，240+ 导入映射，自动补全 |
| **FrontendEngineerAgent** | 前端代码生成 | qwen-coder | Vue 3 + TS 代码生成，8+ 配置文件模板，依赖版本修复 |
| **CodeReviewAgent** | 代码审查 | qwen-max | 构建文件安全扫描 + 静态分析 + AI 语义审查 |
| **TestGeneratorAgent** | 测试生成 | qwen-coder | JUnit 5 + Mockito / Vitest + Vue Test Utils |
| **FileSystemAgent** | 文件操作 | - | 路径沙箱校验，自动备份，回滚支持，审计日志 |
| **CompileValidatorAgent** | 编译验证 | qwen-coder | 62+ 错误模式知识库，错误分类，AI 修复建议 |

---

## 工作流程

### 完整工作流程图 (full 模式)

```
┌─────────┐
│  用户    │
│  输入    │──── 需求文本 + 附件(可选)
│  需求    │
└────┬────┘
     │
     ▼
┌─────────────────────────────────────────────────────┐
│ Step 1: 多模态解析 (MultiModalParserAgent)           │
│                                                     │
│  文本需求 ─────────────────────┐                    │
│  文档附件 (TXT/MD/DOCX) ──────┼──→ 增强需求文本     │
│  图片附件 (JPG/PNG/...) ──────┘    (合并所有信息)    │
│       ↓ 调用 Qwen-VL 识别                          │
└─────────────────────┬───────────────────────────────┘
                      │
                      ▼
┌─────────────────────────────────────────────────────┐
│ Step 2: 项目分析 (ProjectAnalysisAgent)              │
│                                                     │
│  扫描项目目录 ──→ 检测技术栈                         │
│  解析 pom.xml ──→ 后端依赖分析                       │
│  解析 package.json ──→ 前端依赖分析                  │
│  AST 分析 ──→ 提取类/方法/接口信息                   │
│  关键字匹配 ──→ 查找关联代码文件                     │
└─────────────────────┬───────────────────────────────┘
                      │
                      ▼
┌─────────────────────────────────────────────────────┐
│ Step 3: 架构设计 (ArchitectAgent)                    │
│                                                     │
│  输入: 增强需求 + 项目分析结果                       │
│  输出: JSON 格式架构方案                             │
│  ├── 模块划分                                       │
│  ├── 实体设计                                       │
│  ├── API 接口设计                                   │
│  ├── 数据库表结构                                   │
│  └── 前后端文件清单                                 │
└─────────────────────┬───────────────────────────────┘
                      │
          ┌───────────┴───────────┐
          ▼                       ▼
┌──────────────────┐   ┌──────────────────┐
│ Step 4: 后端代码  │   │ Step 5: 前端代码  │
│ 生成 (并行)       │   │ 生成 (并行)       │
│                  │   │                  │
│ Spring Boot 3    │   │ Vue 3 + TS       │
│ MyBatis-Plus     │   │ Element Plus     │
│ Controller/      │   │ Composition API  │
│ Service/Mapper   │   │ Pinia/Router     │
│ Entity/Config    │   │ Vite 构建        │
└────────┬─────────┘   └────────┬─────────┘
         │                      │
         └──────────┬───────────┘
                    ▼
┌─────────────────────────────────────────────────────┐
│ Step 6: 代码审查 (CodeReviewAgent)                   │
│                                                     │
│  Layer 1: 构建文件安全扫描                           │
│  ├── pom.xml 危险插件检测                            │
│  └── package.json 危险脚本检测                       │
│                                                     │
│  Layer 2: 静态代码分析                               │
│  ├── Java: System.exit/Runtime.exec/反射检测         │
│  └── TS: eval/innerHTML/any类型检测                  │
│                                                     │
│  Layer 3: AI 语义审查                                │
│  └── 调用 qwen-max 进行深度质量评估                   │
│                                                     │
│  ┌──────────────────────────────────────────┐       │
│  │ 发现 CRITICAL 安全问题?                    │       │
│  │  YES → 暂停，等待用户确认是否继续          │       │
│  │  NO  → 继续执行                           │       │
│  └──────────────────────────────────────────┘       │
└─────────────────────┬───────────────────────────────┘
                      │
                      ▼
┌─────────────────────────────────────────────────────┐
│ Step 7: 测试生成 (TestGeneratorAgent)                │
│                                                     │
│  后端: JUnit 5 + Mockito + MockMvc                  │
│  前端: Vitest + Vue Test Utils + Pinia mock          │
└─────────────────────┬───────────────────────────────┘
                      │
                      ▼
┌─────────────────────────────────────────────────────┐
│ Step 8: 文件写入 (FileSystemAgent)                   │
│                                                     │
│  路径沙箱校验 → 自动备份已有文件 → 写入新文件         │
│  记录 FileChange → 审计日志                          │
└─────────────────────┬───────────────────────────────┘
                      │
                      ▼
┌─────────────────────────────────────────────────────┐
│ Step 9: 编译验证 (CompileValidatorAgent)             │
│                                                     │
│  ┌─ Docker 可用? ─┐                                 │
│  │ YES            │ NO                              │
│  ▼                ▼                                 │
│  Docker隔离编译   本地命令编译                        │
│  (安全沙箱)       (白名单校验)                       │
│  ├── CPU: 1核     ├── 超时熔断                      │
│  ├── 内存: 2GB    ├── 进程隔离                      │
│  └── --rm清理     └── 路径二次校验                   │
│                                                     │
│  ┌──────────────────────────────────────────┐       │
│  │ 编译成功?                                 │       │
│  │  YES → 任务完成，返回变更摘要              │       │
│  │  NO  → 进入自动修复循环 ↓                 │       │
│  └──────────────────────────────────────────┘       │
│                                                     │
│  ┌──── 自动修复循环 (最多 3 次) ─────────────┐      │
│  │                                           │      │
│  │  错误分类 (6种类型)                        │      │
│  │  ↓                                        │      │
│  │  知识库匹配 (62+ 模式)                    │      │
│  │  ↓                                        │      │
│  │  AI 修复建议 (qwen-coder)                 │      │
│  │  ↓                                        │      │
│  │  Engineer.fixCode() 重新生成              │      │
│  │  ↓                                        │      │
│  │  FileSystem.writeFiles() 重新写入         │      │
│  │  ↓                                        │      │
│  │  重新编译验证                              │      │
│  │  ↓                                        │      │
│  │  成功? → 结束 / 失败? → 下一轮            │      │
│  └───────────────────────────────────────────┘      │
└─────────────────────────────────────────────────────┘
                      │
                      ▼
┌─────────────────────────────────────────────────────┐
│ 任务完成                                             │
│                                                     │
│  输出:                                              │
│  ├── 变更摘要 (新增/修改/删除文件数)                  │
│  ├── 编译验证通过 (Docker/本地模式)                   │
│  ├── 可查看代码差异 (Unified Diff)                   │
│  └── 支持一键回滚                                    │
└─────────────────────────────────────────────────────┘
```

### 前后端交互流程

```
┌────────┐          ┌─────────┐          ┌──────────┐
│Frontend│          │ Backend │          │百炼AI API │
└───┬────┘          └────┬────┘          └────┬─────┘
    │                    │                    │
    │ POST /api/task/create                   │
    │ {requirement, files}                    │
    ├───────────────────→│                    │
    │                    │                    │
    │  {taskId, status}  │                    │
    │←───────────────────┤                    │
    │                    │                    │
    │ WebSocket 订阅     │                    │
    │ /topic/task/{id}   │                    │
    ├───────────────────→│                    │
    │                    │                    │
    │                    │ 异步执行工作流      │
    │                    │────────────────────│
    │                    │                    │
    │  WS: Step 1 开始   │  callGeneration()  │
    │←───────────────────┤───────────────────→│
    │                    │    AI 响应          │
    │  WS: Step 1 完成   │←───────────────────│
    │←───────────────────┤                    │
    │                    │                    │
    │  WS: Step 2 开始   │                    │
    │←───────────────────┤                    │
    │    ...             │    ...             │
    │                    │                    │
    │  WS: 需要确认      │                    │
    │←───────────────────┤                    │
    │                    │                    │
    │ POST /confirm      │                    │
    │ {confirmed: true}  │                    │
    │───────────────────→│                    │
    │                    │                    │
    │    ...继续执行...   │                    │
    │                    │                    │
    │  WS: 任务完成      │                    │
    │←───────────────────┤                    │
    │                    │                    │
    │ GET /task/{id}/diff│                    │
    │───────────────────→│                    │
    │   {diffData}       │                    │
    │←───────────────────┤                    │
    │                    │                    │
```

### 数据流转 (TaskContext)

```
TaskContext 是贯穿整个工作流的核心数据容器:

  用户输入                Agent 产出                    系统追踪
  ─────────────          ─────────────────           ──────────────
  requirement      →     enhancedRequirement          taskId
  projectPath      →     projectAnalysis              status
  uploadedFilePaths →    architecturePlan             steps[]
  workflowMode     →     generatedFiles{}             fileChanges[]
                         compileResult                timestamps
                         confirmationMessage
                         confirmationResult
```

---

## API 接口

### 任务管理

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/task/create` | 创建代码生成任务 |
| `GET` | `/api/task/{taskId}` | 查询任务状态和详情 |
| `POST` | `/api/task/{taskId}/confirm` | 提交用户确认（继续/取消） |
| `POST` | `/api/task/{taskId}/rollback` | 回滚文件变更 |
| `GET` | `/api/task/{taskId}/diff` | 查看代码差异 (Unified Diff) |
| `GET` | `/api/task/environment` | 获取编译模式和环境信息 |
| `GET` | `/api/task/system/resources` | 获取系统资源状态 |
| `GET` | `/api/task/workflow/modes` | 获取工作流模式列表 |

### 文件上传

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/upload` | 上传附件（文档/图片） |

### WebSocket

| 端点 | 订阅地址 | 说明 |
|------|---------|------|
| `/ws` | `/topic/task/{taskId}` | 任务实时进度推送 (STOMP/SockJS) |

### 请求/响应示例

**创建任务:**
```json
// POST /api/task/create
// Request:
{
  "requirement": "创建一个用户管理系统，包含注册、登录、角色权限管理",
  "projectPath": "/projects/user-system",
  "filePaths": ["/uploads/design.png"],
  "workflowMode": "full"
}

// Response:
{
  "taskId": "a1b2c3d4e5f6",
  "status": "PENDING",
  "compileMode": "DOCKER"
}
```

**WebSocket 消息格式:**
```json
{
  "taskId": "a1b2c3d4e5f6",
  "type": "progress",
  "content": "架构设计完成",
  "stepName": "架构设计",
  "status": "COMPLETED",
  "agentName": "Step 3/9",
  "timestamp": "2026-03-30T10:30:00"
}
```

### 任务状态流转

```
PENDING → RUNNING → COMPLETED
                  → FAILED
                  → RETRYING → RUNNING
                  → WAITING_CONFIRMATION → RUNNING (用户确认后)
```

---

## 安全机制

### 安全架构总览

```
                     请求入口
                       │
                       ▼
              ┌────────────────┐
              │ RateLimitFilter│  ← 令牌桶限流 (120次/分)
              │ (per-IP)       │     任务状态查询 (60次/分)
              └───────┬────────┘
                      │
                      ▼
              ┌────────────────┐
              │ CORS 校验      │  ← 仅允许 localhost 来源
              └───────┬────────┘
                      │
                      ▼
              ┌────────────────┐
              │ 参数校验       │  ← 非空、格式检查
              └───────┬────────┘
                      │
          ┌───────────┼───────────┐
          ▼           ▼           ▼
    ┌──────────┐ ┌─────────┐ ┌──────────┐
    │路径校验   │ │命令白名单│ │文件校验   │
    │PathValid.│ │Command  │ │FileUpload│
    │          │ │Whitelist│ │Service   │
    │·规范化路径│ │·硬编码命令│ │·格式白名单│
    │·防符号链接│ │·禁动态拼接│ │·大小限制  │
    │·防路径穿越│ │·仅mvn/npm│ │·排除GIF  │
    └──────────┘ └─────────┘ └──────────┘
          │           │           │
          ▼           ▼           ▼
    ┌──────────────────────────────────┐
    │        Docker 隔离编译            │
    │  ·CPU 1核 / 内存 2GB             │
    │  ·禁用 privileged                │
    │  ·--security-opt=no-new-privileges│
    │  ·--rm 自动清理                   │
    │  ·仅挂载项目目录                  │
    └──────────────────────────────────┘
          │
          ▼
    ┌──────────────────────────────────┐
    │         审计日志                  │
    │  ·文件操作日志                    │
    │  ·任务操作日志                    │
    │  ·安全事件日志                    │
    └──────────────────────────────────┘
```

### 安全措施清单

| 安全维度 | 实现方式 | 配置位置 |
|---------|---------|---------|
| API 限流 | Bucket4j 令牌桶，per-IP | RateLimitFilter |
| 路径沙箱 | 规范化路径比较，防符号链接 | PathValidator |
| 命令注入防护 | 硬编码白名单，禁止动态拼接 | CommandWhitelist |
| 编译隔离 | Docker 容器沙箱，资源限制 | DockerCompiler |
| 编译超时 | 后端 300s / 前端 180s 熔断 | application.yaml |
| 文件上传 | 格式白名单 + 大小限制 (5MB) | FileUploadService |
| 构建文件扫描 | pom.xml/package.json 危险内容检测 | CodeReviewAgent |
| 代码静态分析 | 危险 API 调用模式检测 | CodeReviewAgent |
| XSS 防护 | HTML 转义 (前端 Diff 渲染) | CodeDiffViewer |
| 资源监控 | CPU/内存/磁盘阈值告警 | ResourceMonitorService |
| 审计追踪 | 全操作日志，按日归档 | AuditLogService |

---

## 环境要求

### 必需环境

| 组件 | 最低版本 | 说明 |
|------|---------|------|
| Java | 17+ | 后端运行时 |
| Maven | 3.8+ | 后端构建工具 |
| Node.js | 18+ | 前端运行时 |
| npm | 8+ | 前端包管理 |

### 可选环境

| 组件 | 说明 |
|------|------|
| Docker | 推荐安装，提供隔离编译环境（安全模式） |
| Redis | 速率限制和任务缓存 |
| MySQL | 数据持久化 |

### 环境检测

系统启动时自动检测 Docker 可用性：
- **Docker 可用** → 使用 Docker 隔离编译（安全模式）
- **Docker 不可用** → 回退到本地命令编译（需本地安装 Maven/Node.js）

可运行环境检测脚本：
```bash
bash scripts/check-environment.sh
```

---

## 快速启动

### 1. 初始化工作空间

```bash
bash scripts/init-workspace.sh [workspace_path]
```

### 2. 配置环境变量

```bash
# 百炼 API Key (必需)
export BAILEI_API_KEY=sk-your-api-key

# 工作空间路径 (可选，默认 D:/CodeGeniusWorkspace)
export WORKSPACE_PATH=/your/workspace/path
```

### 3. 启动后端

```bash
cd backend
mvn spring-boot:run
```

后端服务启动在 `http://localhost:8080`

### 4. 启动前端

```bash
cd frontend
npm install
npm run dev
```

前端开发服务启动在 `http://localhost:5173`

### 5. 访问应用

打开浏览器访问前端地址，在对话面板中输入需求即可开始使用。

API 文档地址：`http://localhost:8080/swagger-ui.html`

---

## 配置说明

### 核心配置 (application.yaml)

```yaml
# 工作空间路径
workspace:
  path: "${WORKSPACE_PATH:D:/CodeGeniusWorkspace}"

# 百炼 AI 配置
bailei:
  api-key: "${BAILEI_API_KEY:sk-xxx}"
  model:
    architect: "qwen-coder-turbo"    # 架构设计模型
    coder: "qwen-coder-turbo"        # 代码生成模型
    vl: "qwen-vl-max"               # 视觉识别模型
  max-retries: 3                     # API 重试次数
  retry-initial-delay-ms: 3000       # 重试初始延迟

# 编译验证超时
compile-validation:
  timeout:
    backend: 300                     # 后端编译超时 (秒)
    frontend: 180                    # 前端编译超时 (秒)
  max-retry: 2                       # 编译重试次数

# 工作流配置
workflow:
  default-mode: full                 # 默认模式: full/code-only/quick-prototype
  parallel-codegen: true             # 并行代码生成
  compile-fix-max-retries: 3         # 编译修复最大重试次数

# 速率限制
rate-limit:
  requests-per-minute: 120           # 通用 API 限制
  tasks-per-hour: 10                 # 任务创建限制
  task-status-requests-per-minute: 60 # 状态查询限制

# 代码审查
code-review:
  ai-review-enabled: true            # AI 审查开关
  quality-gate-threshold: 10         # 质量门禁阈值

# 资源监控
resource-monitor:
  cpu-warning-percent: 80
  memory-max-per-task-mb: 1024
  disk-min-free-gb: 5
```

---

## Docker 部署

### 使用 Docker Compose 部署

```bash
# 配置环境变量
export BAILEI_API_KEY=sk-your-api-key

# 启动所有服务
docker-compose up -d
```

### 服务端口

| 服务 | 端口 | 说明 |
|------|------|------|
| 后端 API | 8080 | Spring Boot 应用 |
| 前端 | 80 | Nginx 托管 |

### Docker Compose 架构

```yaml
services:
  codegenius-backend:    # 后端服务
    ports: ["8080:8080"]
    volumes:
      - workspace-data:/projects/user-projects
      - /var/run/docker.sock:/var/run/docker.sock  # Docker-in-Docker

  codegenius-frontend:   # 前端服务 (Nginx)
    ports: ["80:80"]
    depends_on: [codegenius-backend]
```

---

## License

Copyright (c) CodeGenius Team. All rights reserved.
