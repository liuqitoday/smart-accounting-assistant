<template>
  <UiModal v-model="open" title="导入 CSV" :subtitle="`导入随手记兼容文件到「${ledger.state.activeLedger?.name || '当前账本'}」`" size="md">
    <div class="grid">
      <p v-if="batchId" class="message info">重试将跳过已导入的行。请只修正原文件中的失败行，保留表头、行数和顺序。导入其他文件请开始新批次。</p>
      <div class="form-field">
        <label for="transaction-import-file">CSV 文件</label>
        <input id="transaction-import-file" ref="fileInput" class="input" type="file" accept=".csv,text/csv" :disabled="importing" @change="onFileChange" />
      </div>
      <button class="button" type="button" :disabled="!file || importing" @click="submit">
        {{ importing ? '导入中...' : batchId ? '重试原批次' : '开始导入' }}
      </button>
      <button v-if="batchId" class="button secondary" type="button" :disabled="importing" @click="newBatch">开始新批次</button>
      <MessageBanner :message="message.text" :type="message.type" @dismissed="clear" />
      <div v-if="result" class="import-summary">
        <p role="status">共 {{ result.totalRows }} 行，本次新增 {{ result.createdCount }} 行，更新 {{ result.updatedCount }} 行，跳过 {{ result.skippedCount }} 行，{{ result.errorCount }} 行未导入。</p>
        <div v-if="result.errors?.length" class="panel">
          <p v-if="result.errors.length < result.errorCount" class="muted-text">仅显示和下载前 {{ result.errors.length }} 条错误。</p>
          <button class="button secondary compact" type="button" @click="downloadErrors">下载错误列表</button>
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
import { useConfirm } from '@/composables/useConfirm'
import { useLedgerStore } from '@/stores/ledger'
import { ledgerScope, readLocal, removeLocal, writeLocal } from '@/utils/localState'
import type { ImportResult } from '@/types'
import { downloadBlob } from '@/utils/format'

/**
 * CSV 导入是独立流程（选文件 → 导入 → 展示逐行错误），从账单视图拆出后
 * 可以单独测试，也让视图不再同时负责导入、导出、编辑与撤销。
 */
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ imported: [] }>()

const ledger = useLedgerStore()
const { confirm } = useConfirm()
const { message, showInfo, showError, clear } = useMessage()
const file = ref<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const result = ref<ImportResult | null>(null)
const importing = ref(false)
const batchKey = `draft:${ledgerScope()}:csv-batch`
const batchId = ref(readLocal<string>(batchKey) || '')

watch(open, visible => {
  if (!visible) file.value = null
})

function onFileChange(event: Event): void {
  file.value = (event.target as HTMLInputElement).files?.[0] || null
  if (!batchId.value) result.value = null
  clear()
}

async function newBatch(): Promise<void> {
  if (importing.value || !await confirm({ title: '开始新批次', message: '新批次不会跳过之前导入的行。重复导入同一文件可能导致重复记账。', confirmText: '开始新批次' })) return
  file.value = null
  if (fileInput.value) fileInput.value.value = ''
  removeLocal(batchKey)
  batchId.value = ''
  result.value = null
  clear()
}

async function submit(): Promise<void> {
  if (!file.value || importing.value) return
  importing.value = true
  clear()
  result.value = null
  try {
    batchId.value ||= crypto.randomUUID()
    const retained = writeLocal(batchKey, batchId.value)
    result.value = await transactionsApi.import(file.value, batchId.value)
    if (!retained) showInfo('此浏览器无法保存批次，请在离开本页前完成重试。')
    emit('imported')
  } catch (error) {
    showError(error)
  } finally {
    importing.value = false
  }
}

function downloadErrors(): void {
  if (!result.value) return
  const lines = ['行号,字段,错误', ...result.value.errors.map(error => [error.row, error.field, error.message]
    .map(value => `"${String(value).replace(/"/g, '""')}"`).join(','))]
  downloadBlob(new Blob([`\uFEFF${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8' }), 'CSV导入错误.csv')
}
</script>
