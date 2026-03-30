<template>
  <el-dialog v-model="visible" title="代码差异对比" width="80%" top="5vh" @close="emit('close')">
    <div v-if="loading" class="diff-loading">
      <el-icon class="is-loading" :size="24"><Loading /></el-icon>
      <span>加载差异对比中...</span>
    </div>

    <div v-else-if="!diffData || diffData.diffs.length === 0" class="diff-empty">
      <el-empty description="暂无差异数据" />
    </div>

    <div v-else class="diff-container">
      <div class="diff-summary">
        <el-tag type="info">共 {{ diffData.fileCount }} 个文件变更</el-tag>
      </div>

      <el-collapse v-model="expandedFiles">
        <el-collapse-item
          v-for="(diff, index) in diffData.diffs"
          :key="index"
          :name="index"
        >
          <template #title>
            <div class="diff-file-header">
              <el-tag :type="diff.status === 'deleted' ? 'danger' : 'warning'" size="small">
                {{ diff.status === 'deleted' ? '已删除' : '已修改' }}
              </el-tag>
              <span class="diff-file-path">{{ diff.filePath }}</span>
            </div>
          </template>
          <div class="diff-content">
            <pre class="diff-code" v-html="renderDiff(diff.diff)"></pre>
          </div>
        </el-collapse-item>
      </el-collapse>
    </div>

    <template #footer>
      <el-button @click="emit('close')">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { Loading } from '@element-plus/icons-vue'
import type { DiffResponse } from '@/types'

const props = defineProps<{
  modelValue: boolean
  diffData: DiffResponse | null
  loading: boolean
}>()

const emit = defineEmits<{
  close: []
  'update:modelValue': [value: boolean]
}>()

const visible = ref(props.modelValue)
const expandedFiles = ref<number[]>([0])

watch(() => props.modelValue, (val) => { visible.value = val })
watch(visible, (val) => { emit('update:modelValue', val) })

/**
 * 渲染 Unified Diff 为带颜色的 HTML
 */
function renderDiff(diffText: string): string {
  if (!diffText) return '<span class="diff-no-change">无差异</span>'

  return diffText.split('\n').map(line => {
    const escaped = escapeHtml(line)
    if (line.startsWith('+++') || line.startsWith('---')) {
      return `<span class="diff-header">${escaped}</span>`
    }
    if (line.startsWith('@@')) {
      return `<span class="diff-range">${escaped}</span>`
    }
    if (line.startsWith('+')) {
      return `<span class="diff-add">${escaped}</span>`
    }
    if (line.startsWith('-')) {
      return `<span class="diff-del">${escaped}</span>`
    }
    return `<span class="diff-ctx">${escaped}</span>`
  }).join('\n')
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}
</script>

<style scoped>
.diff-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 40px;
  color: var(--cg-text-secondary);
}

.diff-empty {
  padding: 20px;
}

.diff-summary {
  margin-bottom: 12px;
}

.diff-file-header {
  display: flex;
  align-items: center;
  gap: 8px;
}

.diff-file-path {
  font-family: monospace;
  font-size: 13px;
}

.diff-content {
  background: #1e1e1e;
  border-radius: 4px;
  overflow-x: auto;
}

.diff-code {
  margin: 0;
  padding: 12px 16px;
  font-family: 'Consolas', 'Monaco', 'Courier New', monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre;
  color: #d4d4d4;
}

.diff-code :deep(.diff-header) { color: #569cd6; font-weight: bold; }
.diff-code :deep(.diff-range) { color: #c586c0; }
.diff-code :deep(.diff-add) { color: #4ec9b0; background: rgba(78, 201, 176, 0.1); display: inline-block; width: 100%; }
.diff-code :deep(.diff-del) { color: #f44747; background: rgba(244, 71, 71, 0.1); display: inline-block; width: 100%; }
.diff-code :deep(.diff-ctx) { color: #d4d4d4; }
.diff-code :deep(.diff-no-change) { color: #6a9955; }
</style>
