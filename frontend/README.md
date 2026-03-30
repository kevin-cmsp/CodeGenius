# CodeGenius Frontend - 智能代码生成助手前端

## 项目概述

CodeGenius 前端基于 Vue 3 + TypeScript + Vite 构建，提供代码生成任务的交互界面。支持多模态需求输入（文本 + 拖拽上传文档/图片）、工作流模式选择、实时任务进度展示（WebSocket + 步骤进度条）、代码差异对比（Diff Viewer）、Mermaid 架构图渲染、一键回滚、系统资源监控等功能。

## 技术栈

| 组件 | 版本 | 用途 |
|------|------|------|
| Vue | 3.4.21 | 前端框架（组合式 API + `<script setup>`） |
| TypeScript | 5.4.5 | 类型安全（严格模式） |
| Vite | 5.2.8 | 构建工具 |
| Vue Router | 4.3.0 | 路由管理 |
| Pinia | 2.1.7 | 状态管理 |
| Element Plus | 2.6.3 | UI 组件库 |
| Axios | 1.6.8 | HTTP 请求 |
| @stomp/stompjs | 7.0.0 | WebSocket STOMP 协议 |
| sockjs-client | 1.6.1 | WebSocket 兼容方案 |
| mermaid | 10.9.0 | 架构图/流程图渲染 |
| diff2html | 3.4.47 | 代码差异对比渲染 |

## 快速开始

### 环境要求

- Node.js 18+
- npm 9+

### 启动步骤

```bash
# 1. 安装依赖
npm install

# 2. 启动开发服务器
npm run dev

# 3. 生产构建
npm run build
```

开发服务器默认运行在 `http://localhost:5173`，API 和 WebSocket 请求自动代理到后端 `http://localhost:8080`。

### NPM Scripts

| 命令 | 功能 |
|------|------|
| `npm run dev` | 启动 Vite 开发服务器（HMR 热更新） |
| `npm run build` | TypeScript 类型检查 + Vite 生产构建 |
| `npm run preview` | 预览生产构建产物 |
| `npm run lint` | ESLint 代码检查 |

## 项目结构

```
frontend/
├── index.html                     # HTML 入口
├── package.json                   # 项目配置和依赖
├── vite.config.ts                 # Vite 构建配置（含 API/WS 代理）
├── tsconfig.json                  # TypeScript 配置（严格模式）
├── tsconfig.node.json             # Node 环境 TS 配置
├── env.d.ts                       # Vue 模块类型声明
│
└── src/
    ├── main.ts                    # 应用入口（插件注册、Element Plus 初始化）
    ├── App.vue                    # 根组件（Element Plus 中文国际化）
    ├── router.ts                  # 路由配置（单页面）
    ├── style.css                  # 全局样式（CSS 变量设计系统）
    │
    ├── types/
    │   └── index.ts               # TypeScript 类型定义（全部接口）
    │
    ├── api/
    │   └── taskApi.ts             # API 封装（含回滚/差异/资源/工作流接口）
    │
    ├── store/
    │   └── taskStore.ts           # Pinia 状态管理（含工作流/差异/资源状态）
    │
    ├── utils/
    │   ├── fileValidator.ts       # 文件校验工具（格式/大小/GIF排除）
    │   └── websocket.ts           # WebSocket 工具（STOMP + SockJS）
    │
    ├── views/
    │   └── HomeView.vue           # 主页面（工作流选择/资源监控/回滚/差异对比）
    │
    └── components/
        ├── ChatPanel.vue          # 聊天交互面板（需求输入 + 拖拽上传 + 消息流）
        ├── TaskProgressPanel.vue  # 任务进度面板（进度条 + 时间线 + 回滚 + 差异）
        ├── EnvironmentTip.vue     # 环境提示组件
        ├── CodeDiffViewer.vue     # 代码差异对比弹窗（Unified Diff 渲染）
        └── MermaidDiagram.vue     # Mermaid 图表渲染组件
```

## 页面布局

```
+-----------------------------------------------------------------------+
| Header: CodeGenius v2.0  [工作流选择▾] [资源] [Docker 隔离编译中]      |
+-----------------------------------------------------------------------+
| [EnvironmentTip] 检测到本地编译环境，请确保 Maven/Node.js 已安装       |
+-----------------------------------------------------------------------+
|                           |                                            |
|  ChatPanel (flex: 1)      |  TaskProgressPanel (420px)                 |
|  +---------------------+  |  +--------------------------------------+ |
|  | 消息列表            |  |  | 任务ID: a1b2c3d4  状态: 执行中      | |
|  | [info] Docker...    |  |  |                                      | |
|  | [progress] Step 3/9 |  |  | [===== 总体进度条 (60%) =====]     | |
|  +---------------------+  |  |                                      | |
|  | 拖拽上传区域        |  |  | [Timeline]                           | |
|  +---------------------+  |  | * 多模态解析  [OK]                   | |
|  | 输入框  [发送]      |  |  | * 工程分析    [OK]                   | |
|  +---------------------+  |  | * 代码并行生成 [进行中]              | |
|                           |  |                                      | |
|                           |  | [文件变更清单]                       | |
|                           |  | + 新增 ExportController.java         | |
|                           |  |                                      | |
|                           |  | [查看差异] [回滚变更] [架构图]       | |
|                           |  +--------------------------------------+ |
+-----------------------------------------------------------------------+
```

## 新增功能

### 1. 工作流模式选择

顶部 Header 提供工作流模式下拉选择：

| 模式 | 说明 |
|------|------|
| **全流程**（默认） | 完整工作流：解析->分析->架构->编码->审核->测试->写入->编译 |
| **仅代码生成** | 精简流程：解析->架构->编码->审核->写入 |
| **快速原型** | 最快流程：解析->编码->写入 |

### 2. 增强进度展示

- **总体进度条**：显示 `Step N/M` 和百分比，完成显示绿色，失败显示红色
- **实时步骤名称**：当前执行步骤名实时更新
- WebSocket 推送包含步骤序号信息

### 3. 代码差异对比（CodeDiffViewer）

任务完成后点击"查看差异"按钮，弹窗展示所有变更文件的 Unified Diff：
- 新增行绿色高亮
- 删除行红色高亮
- 暗色代码背景，Consolas 等宽字体
- 可折叠展开各文件差异

### 4. 一键回滚

任务完成后点击"回滚变更"按钮：
- 二次确认弹窗（防止误操作）
- 调用后端回滚 API 恢复所有备份文件
- 显示回滚文件数量

### 5. 系统资源监控

顶部工具栏提供资源监控按钮，弹窗展示：
- CPU 使用率进度条（超过 80% 红色警告）
- JVM 堆内存使用率进度条（超过 85% 红色警告）
- 磁盘空间使用进度条（低于阈值红色警告）
- 资源告警列表

### 6. Mermaid 架构图

支持 Mermaid 语法渲染：流程图、时序图、ER 图、类图等。
任务完成后可在进度面板点击"架构图"按钮查看。

## 组件说明

### ChatPanel.vue - 聊天交互面板

**职责**：需求输入、文件拖拽上传、WebSocket 消息实时展示

| Props | 类型 | 说明 |
|-------|------|------|
| `taskId` | `string` | 当前任务 ID |
| `messages` | `WsMessage[]` | WebSocket 消息列表 |

| Events | 参数 | 说明 |
|--------|------|------|
| `submit` | `requirement: string, filePaths: string[]` | 提交需求文本和已上传文件路径 |

### TaskProgressPanel.vue - 任务进度面板

**职责**：总体进度条、步骤时间线、文件变更清单、回滚按钮、差异查看

| Props | 类型 | 说明 |
|-------|------|------|
| `task` | `TaskContext \| null` | 任务详情 |
| `compileMode` | `CompileMode` | 编译模式 |
| `architectureDiagram` | `string` | Mermaid 架构图代码（可选） |

| Events | 说明 |
|--------|------|
| `viewDiff` | 查看代码差异 |
| `rollback` | 回滚文件变更 |

### CodeDiffViewer.vue - 代码差异对比

**职责**：弹窗展示 Unified Diff 格式的代码差异

| Props | 类型 | 说明 |
|-------|------|------|
| `modelValue` | `boolean` | 弹窗可见性 |
| `diffData` | `DiffResponse \| null` | 差异数据 |
| `loading` | `boolean` | 加载状态 |

### MermaidDiagram.vue - Mermaid 图表

**职责**：将 Mermaid 文本代码渲染为 SVG 图表

| Props | 类型 | 说明 |
|-------|------|------|
| `code` | `string` | Mermaid 代码 |
| `theme` | `string` | 主题（default/dark/forest/neutral） |

## API 层

### taskApi

| 方法 | HTTP | 端点 | 说明 |
|------|------|------|------|
| `createTask(data)` | POST | `/api/task/create` | 创建任务（支持工作流模式） |
| `getTask(taskId)` | GET | `/api/task/{taskId}` | 查询任务详情 |
| `getEnvironment()` | GET | `/api/task/environment` | 获取环境信息 |
| `rollbackTask(taskId)` | POST | `/api/task/{taskId}/rollback` | 回滚任务 |
| `getTaskDiff(taskId)` | GET | `/api/task/{taskId}/diff` | 获取代码差异 |
| `getResourceStatus()` | GET | `/api/task/system/resources` | 获取系统资源 |
| `getWorkflowModes()` | GET | `/api/task/workflow/modes` | 获取工作流模式 |

### uploadApi

| 方法 | HTTP | 端点 | 说明 |
|------|------|------|------|
| `uploadFile(file)` | POST | `/api/upload` | 上传文件（multipart/form-data） |

## 状态管理

### taskStore (Pinia)

| 状态 | 类型 | 说明 |
|------|------|------|
| `currentTask` | `TaskContext \| null` | 当前任务 |
| `environmentInfo` | `EnvironmentInfo \| null` | 环境信息 |
| `messages` | `WsMessage[]` | WebSocket 消息列表 |
| `loading` | `boolean` | 加载状态 |
| `workflowModes` | `WorkflowMode[]` | 工作流模式列表 |
| `selectedWorkflowMode` | `WorkflowModeId` | 当前选中的工作流模式 |
| `currentDiff` | `DiffResponse \| null` | 当前查看的代码差异 |
| `resourceStatus` | `ResourceStatus \| null` | 系统资源状态 |

| Action | 说明 |
|--------|------|
| `fetchEnvironment()` | 获取环境信息 |
| `fetchWorkflowModes()` | 获取工作流模式列表 |
| `createTask(...)` | 创建任务（支持工作流模式） |
| `refreshTask(taskId)` | 刷新任务状态 |
| `rollbackTask(taskId)` | 回滚任务 |
| `fetchDiff(taskId)` | 获取代码差异 |
| `fetchResourceStatus()` | 获取系统资源状态 |

## TypeScript 类型定义

完整类型定义在 `src/types/index.ts`，主要接口：

| 类型 | 说明 |
|------|------|
| `TaskStatus` | 任务状态 |
| `CompileMode` | 编译模式 |
| `WorkflowModeId` | 工作流模式标识 |
| `TaskContext` | 任务上下文 |
| `TaskStep` | 任务步骤 |
| `FileChange` | 文件变更 |
| `WsMessage` | WebSocket 消息 |
| `EnvironmentInfo` | 环境信息 |
| `CreateTaskRequest` | 创建任务请求（含 workflowMode） |
| `RollbackResponse` | 回滚响应 |
| `DiffInfo` / `DiffResponse` | 差异对比数据 |
| `ResourceStatus` | 系统资源状态 |
| `WorkflowMode` / `WorkflowModesResponse` | 工作流模式 |

## Vite 代理配置

```typescript
proxy: {
  '/api': {
    target: 'http://localhost:8080',   // REST API 代理
    changeOrigin: true
  },
  '/ws': {
    target: 'http://localhost:8080',   // WebSocket 代理
    ws: true
  }
}
```

## 构建验证

```bash
# TypeScript 类型检查
npx vue-tsc --noEmit

# 生产构建
npm run build
```

构建流程：`vue-tsc`（TypeScript 类型检查）-> `vite build`（生产构建）。
