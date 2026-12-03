<template>
  <UiModal v-model="open" title="导入 CSV" subtitle="选择随手记兼容 CSV 文件，导入到当前账本。" size="md">
    <div class="grid">
      <div class="form-field">
        <label for="transaction-import-file">CSV 文件</label>
        <input id="transaction-import-file" class="input" type="file" accept=".csv,text/csv" @change="onFileChange" />
      </div>
      <button class="button" type="button" :disabled="!file || importing" @click="submit">
        {{ importing ? '导入中...' : '开始导入' }}
      </button>
      <MessageBanner :message="message.text" :type="message.type" @dismissed="clear" />
      <div v-if="result" class="import-summary">
        <div class="grid cols-4">
          <div class="stat-card"><span class="stat-label">总行数</span><strong>{{ result.totalRows }}</strong></div>
          <div class="stat-card"><span class="stat-label">新增</span><strong>{{ result.createdCount }}</strong></div>
          <div class="stat-card"><span class="stat-label">更新</span><strong>{{ result.updatedCount }}</strong></div>
          <div class="stat-card"><span class="stat-label">错误</span><strong>{{ result.errorCount }}</strong></div>
        </div>
        <div v-if="result.errors?.length" class="panel">
          <div v-for="error in result.errors" :key="`${error.row}-${error.field}-${error.message}`" class="import-error">
            第 {{ error.row }} 行：{{ error.field }} {{ error.message }}
          </div>
        </div>
      </div>
    </div>
  </UiModal>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { transactionsApi } from '@/api'
import MessageBanner from '@/components/MessageBanner.vue'
import UiModal from '@/components/UiModal.vue'
import { useMessage } from '@/composables/useMessage'
import type { ImportResult } from '@/types'

/**
 * CSV 导入是独立流程（选文件 → 导入 → 展示逐行错误），从账单视图拆出后
 * 可以单独测试，也让视图不再同时负责导入、导出、编辑与撤销。
 */
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ imported: [] }>()

const { message, showSuccess, showError, clear } = useMessage()
const file = ref<File | null>(null)
const result = ref<ImportResult | null>(null)
const importing = ref(false)

function reset(): void {
  file.value = null
  result.value = null
  clear()
}

function onFileChange(event: Event): void {
  file.value = (event.target as HTMLInputElement).files?.[0] || null
  result.value = null
  clear()
}

async function submit(): Promise<void> {
  if (!file.value || importing.value) return
  importing.value = true
  clear()
  try {
    result.value = await transactionsApi.import(file.value)
    showSuccess('CSV 导入完成。')
    emit('imported')
  } catch (error) {
    showError(error)
  } finally {
    importing.value = false
  }
}

// 每次打开都是新的导入：清空上一次的文件与结果；关闭时保留结果供用户查看。
watch(open, value => { if (value) reset() })
</script>