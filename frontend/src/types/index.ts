/** 任务状态 */
export type TaskStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'RETRYING' | 'WAITING_CONFIRMATION'

/** 编译模式 */
export type CompileMode = 'DOCKER' | 'LOCAL'

/** 项目类型 */
export type ProjectType = 'BACKEND' | 'FRONTEND'

/** 工作流模式 */
export type WorkflowModeId = 'full' | 'code-only' | 'quick-prototype'

/** 任务步骤 */
export interface TaskStep {
  stepName: string
  agentName: string
  status: TaskStatus
  message?: string
  startTime?: string
  endTime?: string
}

/** 文件变更 */
export interface FileChange {
  filePath: string
  changeType: 'ADDED' | 'MODIFIED' | 'DELETED'
  description: string
}

/** 任务上下文 */
export interface TaskContext {
  taskId: string
  requirement: string
  enhancedRequirement?: string
  projectPath: string
  projectType?: ProjectType
  compileMode: CompileMode
  status: TaskStatus
  steps: TaskStep[]
  fileChanges: FileChange[]
  createdAt: string
  updatedAt: string
  confirmationMessage?: string
  confirmationType?: string
}

/** WebSocket 消息 */
export interface WsMessage {
  taskId: string
  type: 'info' | 'warning' | 'success' | 'error' | 'progress' | 'step_start' | 'step_complete' | 'task_complete' | 'task_failed' | 'waiting_confirmation'
  content?: string
  stepName?: string
  status?: string
  agentName?: string
  timestamp: string
}

/** 环境信息 */
export interface EnvironmentInfo {
  compileMode: CompileMode
  dockerAvailable: boolean
  dockerVersion?: string
  compileModeMessage: string
  environmentTip?: string
}

/** 创建任务请求 */
export interface CreateTaskRequest {
  requirement: string
  projectPath?: string
  filePaths?: string[]
  workflowMode?: WorkflowModeId
}

/** 创建任务响应 */
export interface CreateTaskResponse {
  taskId: string
  status: TaskStatus
  compileMode: CompileMode
}

/** 回滚响应 */
export interface RollbackResponse {
  taskId: string
  rollbackCount: number
  message: string
}

/** 代码差异信息 */
export interface DiffInfo {
  filePath: string
  status: 'modified' | 'deleted' | 'unchanged'
  diff: string
}

/** 差异对比响应 */
export interface DiffResponse {
  taskId: string
  fileCount: number
  diffs: DiffInfo[]
}

/** 系统资源状态 */
export interface ResourceStatus {
  cpuLoadPercent: number
  cpuWarningThreshold: number
  availableProcessors: number
  heapUsedMb: number
  heapMaxMb: number
  heapUsagePercent: number
  diskTotalGb: number
  diskFreeGb: number
  diskMinFreeGb: number
  warnings: string[]
}

/** 工作流模式 */
export interface WorkflowMode {
  id: WorkflowModeId
  name: string
  description: string
}

/** 工作流模式响应 */
export interface WorkflowModesResponse {
  modes: WorkflowMode[]
  defaultMode: WorkflowModeId
}

/** 用户确认响应 */
export interface ConfirmResponse {
  taskId: string
  confirmed: boolean
  message: string
}

/** 聊天消息（前端展示用） */
export interface ChatMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  timestamp: string
  type?: 'text' | 'confirmation'
  confirmationType?: string
  taskId?: string
  confirmed?: boolean
}
