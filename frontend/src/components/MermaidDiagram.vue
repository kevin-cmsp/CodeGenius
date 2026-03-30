<template>
  <div class="mermaid-diagram">
    <div v-if="error" class="mermaid-error">
      <el-alert type="warning" :closable="false" :title="'图表渲染失败'" :description="error" />
    </div>
    <div v-else ref="containerRef" class="mermaid-container"></div>
  </div>
</template>

<script setup lang="ts">
import { ref, watch, onMounted, nextTick } from 'vue'
import mermaid from 'mermaid'

const props = defineProps<{
  code: string
  theme?: 'default' | 'dark' | 'forest' | 'neutral'
}>()

const containerRef = ref<HTMLElement | null>(null)
const error = ref<string | null>(null)
let initialized = false

function initMermaid() {
  if (initialized) return
  mermaid.initialize({
    startOnLoad: false,
    theme: props.theme || 'default',
    securityLevel: 'strict',
    fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif'
  })
  initialized = true
}

async function renderDiagram() {
  if (!containerRef.value || !props.code) return

  error.value = null
  try {
    initMermaid()
    const id = 'mermaid-' + Math.random().toString(36).substring(2, 10)
    const { svg } = await mermaid.render(id, props.code)
    containerRef.value.innerHTML = svg
  } catch (e) {
    error.value = e instanceof Error ? e.message : '未知渲染错误'
    console.error('Mermaid 渲染失败:', e)
  }
}

onMounted(() => {
  nextTick(() => renderDiagram())
})

watch(() => props.code, () => {
  nextTick(() => renderDiagram())
})

watch(() => props.theme, () => {
  initialized = false
  nextTick(() => renderDiagram())
})
</script>

<style scoped>
.mermaid-diagram {
  width: 100%;
  overflow-x: auto;
}

.mermaid-container {
  display: flex;
  justify-content: center;
  padding: 16px;
}

.mermaid-container :deep(svg) {
  max-width: 100%;
  height: auto;
}

.mermaid-error {
  padding: 12px;
}
</style>
