<template>
  <div class="home-view">
    <!-- 顶部标题栏 -->
    <header class="header">
      <div class="header-left">
        <el-icon :size="28" color="#409eff"><Monitor /></el-icon>
        <h1 class="title">CodeGenius</h1>
        <el-tag type="info" size="small">v2.0</el-tag>
      </div>
      <div class="header-right">
        <!-- 工作流模式选择 -->
        <el-select
          v-model="taskStore.selectedWorkflowMode"
          size="small"
          style="width: 160px; margin-right: 12px"
          placeholder="工作流模式"
        >
          <el-option
            v-for="mode in taskStore.workflowModes"
            :key="mode.id"
            :label="mode.name"
            :value="mode.id"
          >
            <div>
              <span>{{ mode.name }}</span>
              <br />
              <span style="font-size: 11px; color: #909399;">{{ mode.description }}</span>
            </div>
          </el-option>
        </el-select>

        <!-- 系统资源按钮 -->
        <el-tooltip content="系统资源监控" placement="bottom">
          <el-button size="small" circle @click="showResourceDialog">
            <el-icon><Cpu /></el-icon>
          </el-button>
        </el-tooltip>

        <el-tag :type="envTagType" effect="dark" style="margin-left: 8px">
          {{ taskStore.environmentInfo?.compileModeMessage || '环境检测中...' }}
        </el-tag>
      </div>
    </header>

    <!-- 环境提示 -->
    <EnvironmentTip
      v-if="showEnvTip && taskStore.environmentInfo?.environmentTip"
      :message="taskStore.environmentInfo.environmentTip"
      @close="showEnvTip = false"
    />

    <!-- 主内容区域 -->
    <main class="main-content">
      <div class="left-panel">
        <ChatPanel
          :task-id="taskStore.currentTask?.taskId ?? ''"
          :messages="taskStore.messages"
          :chat-messages="taskStore.chatMessages"
          @submit="handleSubmitTask"
          @confirm="handleConfirmTask"
        />
      </div>
      <div class="right-panel">
        <TaskProgressPanel
          :task="taskStore.currentTask"
          :compile-mode="taskStore.compileMode"
          @view-diff="handleViewDiff"
          @rollback="handleRollback"
        />
      </div>
    </main>

    <!-- 代码差异对比弹窗 -->
    <CodeDiffViewer
      v-model="showDiffDialog"
      :diff-data="taskStore.currentDiff"
      :loading="diffLoading"
      @close="showDiffDialog = false"
    />

    <!-- 系统资源弹窗 -->
    <el-dialog v-model="showResource" title="系统资源监控" width="500px">
      <div v-if="taskStore.resourceStatus" class="resource-info">
        <div class="resource-item">
          <span class="resource-label">CPU 使用率</span>
          <el-progress
            :percentage="taskStore.resourceStatus.cpuLoadPercent"
            :status="taskStore.resourceStatus.cpuLoadPercent > 80 ? 'exception' : ''"
          />
        </div>
        <div class="resource-item">
          <span class="resource-label">
            JVM 堆内存 ({{ taskStore.resourceStatus.heapUsedMb }}MB / {{ taskStore.resourceStatus.heapMaxMb }}MB)
          </span>
          <el-progress
            :percentage="taskStore.resourceStatus.heapUsagePercent"
            :status="taskStore.resourceStatus.heapUsagePercent > 85 ? 'exception' : ''"
          />
        </div>
        <div class="resource-item">
          <span class="resource-label">
            磁盘空间 (剩余 {{ taskStore.resourceStatus.diskFreeGb }}GB / {{ taskStore.resourceStatus.diskTotalGb }}GB)
          </span>
          <el-progress
            :percentage="diskUsagePercent"
            :status="taskStore.resourceStatus.diskFreeGb < taskStore.resourceStatus.diskMinFreeGb ? 'exception' : ''"
          />
        </div>
        <div v-if="taskStore.resourceStatus.warnings.length > 0" class="resource-warnings">
          <el-alert
            v-for="(w, i) in taskStore.resourceStatus.warnings"
            :key="i"
            :title="w"
            type="warning"
            :closable="false"
            show-icon
            style="margin-top: 8px"
          />
        </div>
      </div>
      <div v-else class="resource-loading">
        <el-icon class="is-loading" :size="20"><Loading /></el-icon>
        <span>加载中...</span>
      </div>
      <template #footer>
        <el-button @click="showResource = false">关闭</el-button>
        <el-button type="primary" @click="refreshResource">刷新</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted, computed } from 'vue'
import { Monitor, Loading } from '@element-plus/icons-vue'
import ChatPanel from '@/components/ChatPanel.vue'
import TaskProgressPanel from '@/components/TaskProgressPanel.vue'
import EnvironmentTip from '@/components/EnvironmentTip.vue'
import CodeDiffViewer from '@/components/CodeDiffViewer.vue'
import { useTaskStore } from '@/store/taskStore'
import { useWebSocket } from '@/utils/websocket'
import type { WsMessage } from '@/types'
import { ElMessage } from 'element-plus'

// Cpu icon (element-plus doesn't have it, use a simple replacement)
const Cpu = Monitor

const taskStore = useTaskStore()
const showEnvTip = ref(true)
const showDiffDialog = ref(false)
const diffLoading = ref(false)
const showResource = ref(false)

const envTagType = computed(() => {
  if (!taskStore.environmentInfo) return 'info'
  return taskStore.isDockerMode ? 'success' : 'warning'
})

const diskUsagePercent = computed(() => {
  if (!taskStore.resourceStatus || !taskStore.resourceStatus.diskTotalGb) return 0
  const used = taskStore.resourceStatus.diskTotalGb - taskStore.resourceStatus.diskFreeGb
  return Math.round((used / taskStore.resourceStatus.diskTotalGb) * 100)
})

/** 提交任务 */
async function handleSubmitTask(requirement: string, filePaths: string[]) {
  try {
    const result = await taskStore.createTask(requirement, undefined, filePaths)
    connectWebSocket(result.taskId)
  } catch (e: unknown) {
    const errMsg = e instanceof Error ? e.message : '创建任务失败'
    ElMessage.error('创建任务失败：' + errMsg)
  }
}

/** 处理用户确认 */
async function handleConfirmTask(taskId: string, confirmed: boolean) {
  try {
    await taskStore.confirmTask(taskId, confirmed)
  } catch (e: unknown) {
    const errMsg = e instanceof Error ? e.message : '确认失败'
    ElMessage.error('确认操作失败：' + errMsg)
  }
}

/** 查看代码差异 */
async function handleViewDiff() {
  if (!taskStore.currentTask) return
  showDiffDialog.value = true
  diffLoading.value = true
  try {
    await taskStore.fetchDiff(taskStore.currentTask.taskId)
  } catch (e: unknown) {
    const errMsg = e instanceof Error ? e.message : '获取差异失败'
    ElMessage.error('获取代码差异失败：' + errMsg)
  } finally {
    diffLoading.value = false
  }
}

/** 回滚任务 */
async function handleRollback() {
  if (!taskStore.currentTask) return
  try {
    const result = await taskStore.rollbackTask(taskStore.currentTask.taskId)
    ElMessage.success(result.message)
  } catch (e: unknown) {
    const errMsg = e instanceof Error ? e.message : '回滚失败'
    ElMessage.error('回滚失败：' + errMsg)
  }
}

/** 显示资源监控 */
async function showResourceDialog() {
  showResource.value = true
  await refreshResource()
}

/** 刷新资源数据 */
async function refreshResource() {
  try {
    await taskStore.fetchResourceStatus()
  } catch (e) {
    console.error('获取资源状态失败', e)
  }
}

/** 连接 WebSocket */
function connectWebSocket(taskId: string) {
  const { connect } = useWebSocket()
  connect(taskId, (msg: WsMessage) => {
    taskStore.updateTaskFromWsMessage(taskId, msg)
  })
}

onMounted(() => {
  taskStore.fetchEnvironment()
  taskStore.fetchWorkflowModes()
})

onUnmounted(() => {
  // 清理 WebSocket 连接
  // const { disconnect } = useWebSocket()
  // disconnect()
})
</script>

<style scoped>
.home-view {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--cg-bg);
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 24px;
  background: var(--cg-card-bg);
  border-bottom: 1px solid var(--cg-border);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.05);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.header-right {
  display: flex;
  align-items: center;
}

.title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: var(--cg-text);
}

.main-content {
  flex: 1;
  display: flex;
  overflow: hidden;
  padding: 16px;
  gap: 16px;
}

.left-panel {
  flex: 1;
  min-width: 0;
}

.right-panel {
  width: 420px;
  flex-shrink: 0;
}

/* 资源监控样式 */
.resource-info {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.resource-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.resource-label {
  font-size: 13px;
  color: var(--cg-text-secondary);
}

.resource-warnings {
  margin-top: 8px;
}

.resource-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 30px;
  color: var(--cg-text-secondary);
}
</style>
