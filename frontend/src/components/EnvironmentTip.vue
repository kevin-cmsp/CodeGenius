<template>
  <el-alert
    v-if="visible"
    type="warning"
    :closable="true"
    show-icon
    @close="handleClose"
  >
    <template #title>
      <span class="env-tip-title">本地编译环境提示</span>
    </template>
    <div class="env-tip-content">
      <p>{{ message }}</p>
    </div>
  </el-alert>
</template>

<script setup lang="ts">
import { ref } from 'vue'

defineProps<{
  message: string
}>()

const emit = defineEmits<{
  close: []
}>()

const visible = ref(true)

function handleClose() {
  visible.value = false
  emit('close')
}
</script>

<style scoped>
.env-tip-title {
  font-weight: 600;
}

.env-tip-content {
  margin-top: 4px;
  white-space: pre-line;
  line-height: 1.6;
}

.env-tip-content p {
  margin: 0;
}
</style>
