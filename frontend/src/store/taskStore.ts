import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type {
  TaskContext, EnvironmentInfo, WsMessage, ChatMessage,
  DiffResponse, ResourceStatus, WorkflowMode, WorkflowModeId
} from '@/types'
import { taskApi } from '@/api/taskApi'

let msgIdCounter = 0
function nextMsgId(): string {
  return `msg-${++msgIdCounter}-${Date.now()}`
}

export const useTaskStore = defineStore('task', () => {
  const currentTask = ref<TaskContext | null>(null)
  const environmentInfo = ref<EnvironmentInfo | null>(null)
  const messages = ref<WsMessage[]>([])
  const chatMessages = ref<ChatMessage[]>([])
  const loading = ref(false)

  const workflowModes = ref<WorkflowMode[]>([])
  const selectedWorkflowMode = ref<WorkflowModeId>('full')

  const currentDiff = ref<DiffResponse | null>(null)

  const resourceStatus = ref<ResourceStatus | null>(null)

  const isDockerMode = computed(() => environmentInfo.value?.dockerAvailable ?? false)
  const compileMode = computed(() => environmentInfo.value?.compileMode)

  /** 是否需要用户确认 */
  const needsConfirmation = computed(() =>
    currentTask.value?.status === 'WAITING_CONFIRMATION'
  )

  async function fetchEnvironment() {
    try {
      environmentInfo.value = await taskApi.getEnvironment()
    } catch (e) {
      console.warn('获取环境信息失败，将使用默认配置', e)
      environmentInfo.value = null
    }
  }

  async function fetchWorkflowModes() {
    try {
      const result = await taskApi.getWorkflowModes()
      workflowModes.value = result.modes
      selectedWorkflowMode.value = result.defaultMode
    } catch (e) {
      console.warn('获取工作流模式失败，将使用默认模式', e)
      workflowModes.value = []
      selectedWorkflowMode.value = 'full'
    }
  }

  async function createTask(requirement: string, projectPath?: string,
                            filePaths?: string[], workflowMode?: WorkflowModeId) {
    loading.value = true
    try {
      clearMessages()

      // 添加用户消息到聊天区
      addChatMessage({
        id: nextMsgId(),
        role: 'user',
        content: requirement,
        timestamp: new Date().toISOString(),
        type: 'text'
      })

      // 添加助手等待消息
      addChatMessage({
        id: nextMsgId(),
        role: 'assistant',
        content: '正在创建任务，请稍候...',
        timestamp: new Date().toISOString(),
        type: 'text'
      })

      const result = await taskApi.createTask({
        requirement,
        projectPath,
        filePaths,
        workflowMode: workflowMode || selectedWorkflowMode.value
      })

      // 更新助手消息
      updateLastAssistantMessage(`任务已创建 (ID: ${result.taskId})，正在执行中...`)

      // 立即获取任务状态
      const task = await taskApi.getTask(result.taskId)
      currentTask.value = task
      return result
    } finally {
      loading.value = false
    }
  }

  async function refreshTask(taskId: string) {
    try {
      const task = await taskApi.getTask(taskId)
      currentTask.value = task

      // 检查是否需要用户确认
      if (task.status === 'WAITING_CONFIRMATION' && task.confirmationMessage) {
        // 检查是否已经添加过确认消息
        const hasConfirmMsg = chatMessages.value.some(
          m => m.type === 'confirmation' && m.taskId === taskId && !m.confirmed
        )
        if (!hasConfirmMsg) {
          addChatMessage({
            id: nextMsgId(),
            role: 'assistant',
            content: task.confirmationMessage,
            timestamp: new Date().toISOString(),
            type: 'confirmation',
            confirmationType: task.confirmationType,
            taskId: taskId,
            confirmed: undefined
          })
        }
      }
    } catch (e) {
      console.error('刷新任务状态失败', e)
    }
  }

  /** 通过 WebSocket 消息更新任务状态 */
  async function updateTaskFromWsMessage(taskId: string, msg: WsMessage) {
    addMessage(msg)

    // 对于进度类消息，定期同步任务状态（避免频繁调用）
    if (msg.type === 'progress') {
      // 每 5 秒同步一次任务状态
      const now = Date.now()
      const lastSync = (window as any).__taskLastSyncTime || 0
      if (now - lastSync > 5000) {
        (window as any).__taskLastSyncTime = now
        await refreshTask(taskId)
      }
    } else if (msg.type === 'step_start' || msg.type === 'step_complete' || 
               msg.type === 'task_complete' || msg.type === 'task_failed' ||
               msg.type === 'waiting_confirmation') {
      // 步骤开始/完成、任务完成/失败、等待确认时立即同步
      await refreshTask(taskId)
    }
  }

  /** 用户确认任务 */
  async function confirmTask(taskId: string, confirmed: boolean) {
    try {
      await taskApi.confirmTask(taskId, confirmed)

      // 更新确认消息的状态
      const confirmMsg = chatMessages.value.find(
        m => m.type === 'confirmation' && m.taskId === taskId && m.confirmed === undefined
      )
      if (confirmMsg) {
        confirmMsg.confirmed = confirmed
      }

      // 添加确认结果消息
      addChatMessage({
        id: nextMsgId(),
        role: 'user',
        content: confirmed ? '已确认，继续执行' : '已取消任务',
        timestamp: new Date().toISOString(),
        type: 'text'
      })

      if (confirmed) {
        addChatMessage({
          id: nextMsgId(),
          role: 'assistant',
          content: '收到确认，继续执行后续步骤...',
          timestamp: new Date().toISOString(),
          type: 'text'
        })
      }
    } catch (e) {
      console.error('确认任务失败', e)
      throw e
    }
  }

  async function rollbackTask(taskId: string) {
    return await taskApi.rollbackTask(taskId)
  }

  async function fetchDiff(taskId: string) {
    currentDiff.value = await taskApi.getTaskDiff(taskId)
    return currentDiff.value
  }

  async function fetchResourceStatus() {
    resourceStatus.value = await taskApi.getResourceStatus()
    return resourceStatus.value
  }

  function addMessage(msg: WsMessage) {
    messages.value.push(msg)

    // 同步 WebSocket 消息到聊天区
    if (msg.type !== 'progress') {
      addChatMessage({
        id: nextMsgId(),
        role: 'assistant',
        content: msg.content || msg.status || '',
        timestamp: msg.timestamp,
        type: 'text'
      })
    }
  }

  function addChatMessage(msg: ChatMessage) {
    chatMessages.value.push(msg)
  }

  function updateLastAssistantMessage(content: string) {
    for (let i = chatMessages.value.length - 1; i >= 0; i--) {
      if (chatMessages.value[i].role === 'assistant' && chatMessages.value[i].type === 'text') {
        chatMessages.value[i].content = content
        chatMessages.value[i].timestamp = new Date().toISOString()
        return
      }
    }
  }

  function clearMessages() {
    messages.value = []
    chatMessages.value = []
  }

  return {
    currentTask,
    environmentInfo,
    messages,
    chatMessages,
    loading,
    isDockerMode,
    compileMode,
    workflowModes,
    selectedWorkflowMode,
    currentDiff,
    resourceStatus,
    needsConfirmation,
    fetchEnvironment,
    fetchWorkflowModes,
    createTask,
    refreshTask,
    updateTaskFromWsMessage,
    confirmTask,
    rollbackTask,
    fetchDiff,
    fetchResourceStatus,
    addMessage,
    addChatMessage,
    clearMessages
  }
})
