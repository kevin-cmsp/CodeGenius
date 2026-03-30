<template>
  <div class="task-progress-panel">
    <div class="panel-header">
      <h3>任务进度</h3>
      <el-tag v-if="compileMode" :type="compileMode === 'DOCKER' ? 'success' : 'warning'" size="small">
        {{ compileMode === 'DOCKER' ? 'Docker 模式' : '本地模式' }}
      </el-tag>
    </div>

    <div v-if="!task" class="empty-state">
      <el-empty description="暂无运行中的任务" />
    </div>

    <div v-else class="steps-container">
      <!-- 任务基本信息 -->
      <div class="task-info">
        <div class="info-row">
          <span class="label">任务ID：</span>
          <span class="value">{{ task.taskId }}</span>
        </div>
        <div class="info-row">
          <span class="label">状态：</span>
          <el-tag :type="statusTagType" size="small">{{ statusText }}</el-tag>
        </div>
      </div>

      <!-- 总体进度条 -->
      <div class="overall-progress">
        <div class="progress-info">
          <span>{{ progressText }}</span>
          <span>{{ progressPercent }}%</span>
        </div>
        <el-progress
          :percentage="progressPercent"
          :status="progressStatus"
          :stroke-width="10"
          :show-text="false"
        />
      </div>

      <el-divider />

      <!-- 步骤列表 -->
      <el-timeline>
        <el-timeline-item
          v-for="(step, index) in task.steps"
          :key="index"
          :type="getStepType(step.status)"
          :hollow="step.status === 'PENDING'"
          :timestamp="getStepTimestamp(step)"
          placement="top"
        >
          <div class="step-item" :class="{ 'step-collapsed': isCollapsed(step) }">
            <div class="step-header">
              <span class="step-name">
                <el-icon v-if="step.status === 'RUNNING'" class="is-loading"><Loading /></el-icon>
                {{ getStepIcon(step.status) }} {{ step.stepName }}
              </span>
              <el-tag :type="getStepType(step.status)" size="small">
                {{ getStepStatusText(step.status) }}
              </el-tag>
            </div>
            <div v-if="shouldShowMessage(step)" class="step-message">
              <el-icon v-if="step.status === 'RUNNING'" class="is-loading"><Loading /></el-icon>
              <span>{{ step.message || getStepStatusText(step.status) }}</span>
            </div>
          </div>
        </el-timeline-item>
      </el-timeline>

      <!-- 文件变更清单 -->
      <div v-if="task.status === 'COMPLETED' && task.fileChanges.length > 0" class="file-changes">
        <el-divider content-position="left">文件变更清单</el-divider>
        <div v-for="(change, index) in task.fileChanges" :key="index" class="file-change-item">
          <el-tag :type="getChangeType(change.changeType)" size="small">
            {{ getChangeIcon(change.changeType) }}
          </el-tag>
          <span class="file-path">{{ change.filePath }}</span>
        </div>
      </div>

      <!-- 操作按钮区域 -->
      <div v-if="task.status === 'COMPLETED' || task.status === 'FAILED'" class="action-buttons">
        <el-divider />
        <div class="btn-group">
          <el-button size="small" @click="emit('viewDiff')">
            <el-icon><Document /></el-icon> 查看差异
          </el-button>
          <el-popconfirm
            title="确定要回滚此任务的所有文件变更吗？"
            confirm-button-text="确认回滚"
            cancel-button-text="取消"
            @confirm="emit('rollback')"
          >
            <template #reference>
              <el-button size="small" type="warning">
                <el-icon><RefreshLeft /></el-icon> 回滚变更
              </el-button>
            </template>
          </el-popconfirm>
          <el-button
            v-if="architectureDiagram"
            size="small"
            type="info"
            @click="showDiagram = true"
          >
            <el-icon><DataLine /></el-icon> 架构图
          </el-button>
        </div>
      </div>

      <!-- Mermaid 架构图弹窗 -->
      <el-dialog v-model="showDiagram" title="架构图" width="70%" top="10vh">
        <MermaidDiagram v-if="architectureDiagram" :code="architectureDiagram" />
        <template #footer>
          <el-button @click="showDiagram = false">关闭</el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { Loading, Document, RefreshLeft, DataLine } from '@element-plus/icons-vue'
import MermaidDiagram from '@/components/MermaidDiagram.vue'
import type { TaskContext, TaskStatus, CompileMode } from '@/types'

const props = defineProps<{
  task: TaskContext | null
  compileMode?: CompileMode
  architectureDiagram?: string
}>()

const emit = defineEmits<{
  viewDiff: []
  rollback: []
}>()

const showDiagram = ref(false)

// --- 总体进度 ---
const completedSteps = computed(() => {
  if (!props.task) return 0
  return props.task.steps.filter(s => s.status === 'COMPLETED').length
})

const totalSteps = computed(() => {
  if (!props.task) return 0
  return Math.max(props.task.steps.length, 1)
})

const progressPercent = computed(() => {
  if (!props.task) return 0
  if (props.task.status === 'COMPLETED') return 100
  if (props.task.status === 'FAILED') {
    return Math.round((completedSteps.value / totalSteps.value) * 100)
  }
  return Math.round((completedSteps.value / totalSteps.value) * 100)
})

const progressText = computed(() => {
  if (!props.task) return ''
  if (props.task.status === 'COMPLETED') return '全部完成'
  if (props.task.status === 'FAILED') return '执行失败'
  if (props.task.status === 'WAITING_CONFIRMATION') return '等待用户确认...'
  const running = props.task.steps.find(s => s.status === 'RUNNING')
  if (running) {
    return `Step ${completedSteps.value + 1}/${totalSteps.value}: ${running.stepName}`
  }
  return `${completedSteps.value}/${totalSteps.value} 步骤完成`
})

const progressStatus = computed(() => {
  if (!props.task) return ''
  if (props.task.status === 'COMPLETED') return 'success'
  if (props.task.status === 'FAILED') return 'exception'
  if (props.task.status === 'WAITING_CONFIRMATION') return 'warning'
  return ''
})

const statusTagType = computed(() => {
  if (!props.task) return 'info'
  const map: Record<TaskStatus, string> = {
    PENDING: 'info',
    RUNNING: 'primary',
    COMPLETED: 'success',
    FAILED: 'danger',
    RETRYING: 'warning',
    WAITING_CONFIRMATION: 'warning'
  }
  return map[props.task.status] || 'info'
})

const statusText = computed(() => {
  if (!props.task) return ''
  const map: Record<TaskStatus, string> = {
    PENDING: '等待中',
    RUNNING: '执行中',
    COMPLETED: '已完成',
    FAILED: '失败',
    RETRYING: '重试中',
    WAITING_CONFIRMATION: '等待确认'
  }
  return map[props.task.status] || props.task.status
})

function getStepType(status: TaskStatus): string {
  const map: Record<TaskStatus, string> = {
    PENDING: 'info',
    RUNNING: 'primary',
    COMPLETED: 'success',
    FAILED: 'danger',
    RETRYING: 'warning',
    WAITING_CONFIRMATION: 'warning'
  }
  return map[status] || 'info'
}

function getStepIcon(status: TaskStatus): string {
  const map: Record<TaskStatus, string> = {
    PENDING: '',
    RUNNING: '',
    COMPLETED: '[OK]',
    FAILED: '[X]',
    RETRYING: '[!]',
    WAITING_CONFIRMATION: '[?]'
  }
  return map[status] || ''
}

function getStepStatusText(status: TaskStatus): string {
  const map: Record<TaskStatus, string> = {
    PENDING: '等待',
    RUNNING: '进行中',
    COMPLETED: '完成',
    FAILED: '失败',
    RETRYING: '重试',
    WAITING_CONFIRMATION: '等待确认'
  }
  return map[status] || status
}

function getStepTimestamp(step: { status: TaskStatus; startTime?: string; endTime?: string }): string {
  if (step.startTime) {
    return formatTimestamp(step.startTime)
  }
  return ''
}

function formatTimestamp(timestamp: string): string {
  try {
    const date = new Date(timestamp)
    return date.toLocaleTimeString('zh-CN', { hour12: false, hour: '2-digit', minute: '2-digit', second: '2-digit' })
  } catch {
    return timestamp
  }
}

function isCollapsed(step: { status: TaskStatus; message?: string }): boolean {
  // 只有完成且没有消息的步骤才折叠
  if (step.status === 'COMPLETED' && !step.message) {
    return true
  }
  // 等待中的步骤折叠
  if (step.status === 'PENDING') {
    return true
  }
  return false
}

function shouldShowMessage(step: { status: TaskStatus; message?: string }): boolean {
  if (step.status === 'RUNNING' || step.status === 'FAILED' || step.status === 'RETRYING' || step.status === 'WAITING_CONFIRMATION') {
    return true
  }
  return !!step.message
}

function getChangeType(changeType: string): string {
  const map: Record<string, string> = {
    ADDED: 'success',
    MODIFIED: 'warning',
    DELETED: 'danger'
  }
  return map[changeType] || 'info'
}

function getChangeIcon(changeType: string): string {
  const map: Record<string, string> = {
    ADDED: '+ 新增',
    MODIFIED: '~ 修改',
    DELETED: '- 删除'
  }
  return map[changeType] || changeType
}
</script>

<style scoped>
.task-progress-panel {
  height: 100%;
  background: var(--cg-card-bg);
  border-radius: 8px;
  border: 1px solid var(--cg-border);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid var(--cg-border);
}

.panel-header h3 {
  margin: 0;
  font-size: 16px;
}

.empty-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.steps-container {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
}

.task-info {
  margin-bottom: 8px;
}

.info-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
  font-size: 13px;
}

.label {
  color: var(--cg-text-secondary);
}

.value {
  font-family: monospace;
}

/* 总体进度条 */
.overall-progress {
  margin: 12px 0;
  padding: 10px 14px;
  background: var(--cg-bg);
  border-radius: 6px;
}

.progress-info {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--cg-text-secondary);
  margin-bottom: 6px;
}

.step-item {
  transition: opacity 0.3s;
}

.step-collapsed {
  opacity: 0.7;
}

.step-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.step-name {
  font-size: 14px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 4px;
}

.step-message {
  margin-top: 6px;
  font-size: 12px;
  color: var(--cg-text-secondary);
  padding: 6px 10px;
  background: var(--cg-bg);
  border-radius: 4px;
}

.file-changes {
  margin-top: 16px;
}

.file-change-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 0;
  font-size: 13px;
}

.file-path {
  font-family: monospace;
  color: var(--cg-text-secondary);
}

/* 操作按钮 */
.action-buttons {
  margin-top: 8px;
}

.btn-group {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
</style>
