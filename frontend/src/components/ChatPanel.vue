<template>
  <div class="chat-panel">
    <div class="chat-header">
      <h3>智能代码生成</h3>
    </div>

    <!-- 消息列表 -->
    <div ref="messageListRef" class="message-list">
      <div v-if="chatMessages.length === 0 && messages.length === 0" class="welcome-message">
        <h2>CodeGenius 智能代码生成助手</h2>
        <p>描述你的需求，支持拖拽上传文档和设计稿图片</p>
        <div class="feature-tags">
          <el-tag>多模态输入</el-tag>
          <el-tag type="success">智能编译验证</el-tag>
          <el-tag type="warning">全流程可视化</el-tag>
          <el-tag type="info">100% 可编译</el-tag>
        </div>
      </div>

      <!-- 聊天消息（用户请求 + 助手回复 + 确认交互） -->
      <div
        v-for="msg in chatMessages"
        :key="msg.id"
        class="chat-message"
        :class="'chat-message-' + msg.role"
      >
        <!-- 用户消息 -->
        <div v-if="msg.role === 'user'" class="user-bubble">
          <div class="bubble-header">
            <el-icon><User /></el-icon>
            <span class="role-label">用户需求</span>
            <span class="msg-time">{{ formatTime(msg.timestamp) }}</span>
          </div>
          <div class="bubble-content">{{ msg.content }}</div>
        </div>

        <!-- 助手消息 -->
        <div v-else class="assistant-bubble">
          <div class="bubble-header">
            <el-icon><Monitor /></el-icon>
            <span class="role-label">小助手</span>
            <span class="msg-time">{{ formatTime(msg.timestamp) }}</span>
          </div>
          <div class="bubble-content">
            <pre class="msg-text">{{ msg.content }}</pre>
          </div>

          <!-- 确认按钮区域 -->
          <div v-if="msg.type === 'confirmation' && msg.confirmed === undefined" class="confirmation-actions">
            <el-button
              type="primary"
              size="small"
              @click="handleConfirm(msg, true)"
              :loading="confirmLoading"
            >
              继续执行
            </el-button>
            <el-button
              type="danger"
              size="small"
              @click="handleConfirm(msg, false)"
              :loading="confirmLoading"
            >
              取消任务
            </el-button>
          </div>
          <div v-else-if="msg.type === 'confirmation' && msg.confirmed !== undefined" class="confirmation-result">
            <el-tag :type="msg.confirmed ? 'success' : 'danger'" size="small">
              {{ msg.confirmed ? '已确认继续' : '已取消' }}
            </el-tag>
          </div>
        </div>
      </div>
    </div>

    <!-- 文件拖拽区域 -->
    <div
      class="drop-zone"
      :class="{ 'drop-zone-active': isDragging }"
      @dragover.prevent="isDragging = true"
      @dragleave="isDragging = false"
      @drop.prevent="handleDrop"
    >
      <div v-if="uploadedFiles.length > 0" class="uploaded-files">
        <el-tag
          v-for="(file, index) in uploadedFiles"
          :key="index"
          closable
          size="small"
          :type="file.uploading ? 'warning' : file.uploaded ? 'success' : 'info'"
          @close="removeFile(index)"
        >
          {{ file.name }}{{ file.uploading ? ' (上传中...)' : '' }}
        </el-tag>
      </div>
      <span v-else class="drop-hint">拖拽文件到此处（TXT/MD/DOCX/JPG/PNG/BMP/WEBP）</span>
    </div>

    <!-- 输入区 -->
    <div class="input-area">
      <el-input
        v-model="inputText"
        type="textarea"
        :rows="3"
        placeholder="请输入需求描述...（Ctrl+Enter 发送）"
        resize="none"
        @keydown.enter.ctrl="handleSubmit"
      />
      <el-button
        type="primary"
        :disabled="!inputText.trim() || isUploading"
        :loading="isUploading"
        @click="handleSubmit"
      >
        <el-icon v-if="!isUploading"><Promotion /></el-icon>
        {{ isUploading ? '上传中' : '发送' }}
      </el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, watch, nextTick, computed } from 'vue'
import {
  Monitor, Promotion, User
} from '@element-plus/icons-vue'
import { validateFile } from '@/utils/fileValidator'
import { uploadApi } from '@/api/taskApi'
import type { WsMessage, ChatMessage } from '@/types'
import { ElMessage } from 'element-plus'

interface UploadedFile {
  name: string
  file: File
  uploading: boolean
  uploaded: boolean
  serverPath: string | null
}

const props = defineProps<{
  taskId: string
  messages: WsMessage[]
  chatMessages: ChatMessage[]
}>()

const emit = defineEmits<{
  submit: [requirement: string, filePaths: string[]]
  confirm: [taskId: string, confirmed: boolean]
}>()

const inputText = ref('')
const isDragging = ref(false)
const uploadedFiles = ref<UploadedFile[]>([])
const messageListRef = ref<HTMLElement | null>(null)
const confirmLoading = ref(false)

const isUploading = computed(() =>
  uploadedFiles.value.some(f => f.uploading)
)

/** 提交需求 */
function handleSubmit() {
  const text = inputText.value.trim()
  if (!text || isUploading.value) return

  // 收集已上传文件的服务器路径
  const filePaths = uploadedFiles.value
    .filter(f => f.uploaded && f.serverPath)
    .map(f => f.serverPath as string)

  emit('submit', text, filePaths)
  inputText.value = ''
  uploadedFiles.value = []
}

/** 处理用户确认 */
async function handleConfirm(msg: ChatMessage, confirmed: boolean) {
  if (!msg.taskId) return
  confirmLoading.value = true
  try {
    emit('confirm', msg.taskId, confirmed)
  } finally {
    confirmLoading.value = false
  }
}

/** 处理文件拖拽 */
async function handleDrop(event: DragEvent) {
  isDragging.value = false
  const files = event.dataTransfer?.files
  if (!files) return

  for (const file of Array.from(files)) {
    const error = validateFile(file)
    if (error) {
      ElMessage.warning(`文件 ${file.name} 不允许上传: ${error}`)
      continue
    }
    await uploadFile(file)
  }
}

/** 上传单个文件到后端 */
async function uploadFile(file: File) {
  const uploadItem: UploadedFile = {
    name: file.name,
    file,
    uploading: true,
    uploaded: false,
    serverPath: null
  }
  uploadedFiles.value.push(uploadItem)

  try {
    const result = await uploadApi.uploadFile(file)
    uploadItem.serverPath = result.path
    uploadItem.uploaded = true
    ElMessage.success(`文件 ${file.name} 上传成功`)
  } catch (e: unknown) {
    const errMsg = e instanceof Error ? e.message : '上传失败'
    ElMessage.error(`文件 ${file.name} 上传失败: ${errMsg}`)
    const index = uploadedFiles.value.indexOf(uploadItem)
    if (index > -1) {
      uploadedFiles.value.splice(index, 1)
    }
  } finally {
    uploadItem.uploading = false
  }
}

/** 移除已上传文件 */
function removeFile(index: number) {
  uploadedFiles.value.splice(index, 1)
}

/** 格式化时间 */
function formatTime(timestamp: string): string {
  try {
    const date = new Date(timestamp)
    return date.toLocaleTimeString('zh-CN')
  } catch {
    return timestamp
  }
}

// 自动滚动到底部
watch(
  () => props.chatMessages.length,
  () => {
    nextTick(() => {
      if (messageListRef.value) {
        messageListRef.value.scrollTop = messageListRef.value.scrollHeight
      }
    })
  }
)
</script>

<style scoped>
.chat-panel {
  height: 100%;
  background: var(--cg-card-bg);
  border-radius: 8px;
  border: 1px solid var(--cg-border);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.chat-header {
  padding: 16px 20px;
  border-bottom: 1px solid var(--cg-border);
}

.chat-header h3 {
  margin: 0;
  font-size: 16px;
}

.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
}

.welcome-message {
  text-align: center;
  padding: 40px 20px;
  color: var(--cg-text-secondary);
}

.welcome-message h2 {
  color: var(--cg-text);
  margin-bottom: 8px;
}

.feature-tags {
  display: flex;
  justify-content: center;
  gap: 8px;
  margin-top: 16px;
  flex-wrap: wrap;
}

/* 聊天消息样式 */
.chat-message {
  margin-bottom: 16px;
}

.chat-message-user {
  display: flex;
  justify-content: flex-end;
}

.chat-message-assistant {
  display: flex;
  justify-content: flex-start;
}

.user-bubble {
  max-width: 85%;
  background: #ecf5ff;
  border: 1px solid #d9ecff;
  border-radius: 10px 10px 2px 10px;
  padding: 10px 14px;
}

.assistant-bubble {
  max-width: 85%;
  background: #f5f7fa;
  border: 1px solid var(--cg-border);
  border-radius: 10px 10px 10px 2px;
  padding: 10px 14px;
}

.bubble-header {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
  font-size: 12px;
  color: var(--cg-text-secondary);
}

.role-label {
  font-weight: 600;
  color: var(--cg-text);
}

.msg-time {
  margin-left: auto;
  font-size: 11px;
  color: var(--cg-info);
}

.bubble-content {
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}

.msg-text {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: inherit;
  font-size: 14px;
  line-height: 1.6;
}

/* 确认按钮区域 */
.confirmation-actions {
  display: flex;
  gap: 8px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--cg-border);
}

.confirmation-result {
  margin-top: 8px;
}

.drop-zone {
  margin: 0 16px;
  padding: 10px 16px;
  border: 2px dashed var(--cg-border);
  border-radius: 6px;
  text-align: center;
  transition: all 0.2s;
  min-height: 40px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 6px;
}

.drop-zone-active {
  border-color: var(--cg-primary);
  background: #f0f9ff;
}

.drop-hint {
  font-size: 13px;
  color: var(--cg-info);
}

.input-area {
  display: flex;
  gap: 12px;
  padding: 16px;
  border-top: 1px solid var(--cg-border);
  align-items: flex-end;
}

.input-area :deep(.el-textarea) {
  flex: 1;
}
</style>
