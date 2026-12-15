<template>
  <UiModal v-model="open" title="导入 CSV" :subtitle="`目标账本 · ${ledger.state.activeLedger?.name || '当前账本'}`" size="md">
    <div class="grid import-flow" :aria-busy="busy">
      <div class="form-field">
        <label for="transaction-import-file">CSV 文件 · 最大 5 MiB</label>
        <input id="transaction-import-file" ref="fileInput" class="input" type="file" accept=".csv,text/csv" :disabled="busy" @change="onFileChange" />
        <p v-if="batchId" class="muted-text">重试时只修正失败行，保留表头、行数和顺序。换一份文件请开始新批次。</p>
        <p v-else class="muted-text">先核对预览再写入。带 ID 的行会更新原交易，新增行默认跳过疑似重复。</p>
      </div>
      <MessageBanner :message="message.text" :type="message.type" :auto-dismiss="false" @dismissed="clear" />
      <section v-if="result" class="import-summary" aria-label="导入核对">
        <div role="status" ref="summary" tabindex="-1">
          <strong>{{ previewing ? '导入预览 · 尚未写入' : result.undone ? '导入结果 · 新增已撤销' : '导入结果' }}</strong> · 共 {{ result.totalRows }} 行
          <dl class="counts">
            <div v-for="item in counts" :key="item.label"><dt>{{ item.label }}</dt><dd>{{ item.count }}</dd></div>
          </dl>
        </div>
        <p v-if="previewing && result.updatedCount" class="warning">将覆盖 {{ result.updatedCount }} 笔已有交易。更新内容无法批量撤销。</p>
        <div v-if="result.duplicateCount" class="review">
          <strong>跳过的行中有 {{ result.duplicateCount }} 行疑似重复</strong>
          <ul>
            <li v-for="item in result.duplicates.slice(0, 6)" :key="item.row">
              第 {{ item.row }} 行 · {{ item.date }} {{ item.description }} {{ formatMoney(item.amount) }}
              <span>{{ item.sourceRow ? `与文件第 ${item.sourceRow} 行相同` : `匹配账单 #${item.transactionId}` }}</span>
            </li>
          </ul>
          <p v-if="result.duplicateCount > 6">仅展示前 6 行，列表可下载前 {{ result.duplicates.length }} 行。</p>
          <button class="button secondary compact" type="button" @click="downloadDuplicates">下载重复列表</button>
        </div>
        <div v-if="result.errors.length" class="review">
          <strong class="warning">{{ result.errorCount }} 行有错误，{{ previewing ? '将跳过' : '已跳过' }}</strong>
          <p v-for="error in result.errors.slice(0, 5)" :key="error.row">第 {{ error.row }} 行：{{ error.field }} {{ error.message }}</p>
          <p v-if="result.errorCount > 5">仅展示前 5 条，列表可下载前 {{ result.errors.length }} 条。</p>
          <button class="button secondary compact" type="button" @click="downloadErrors">下载错误列表</button>
        </div>
        <p v-if="previewing && !writeCount" class="muted-text">没有可写入的交易。</p>
      </section>
      <label v-if="file && (allowDuplicates || result?.duplicateCount)" class="checkbox-row">
        <input :checked="allowDuplicates" type="checkbox" :disabled="busy" @change="toggleDuplicates" />
        <span>保留所有疑似重复行，重新预览</span>
      </label>
      <p v-if="allowDuplicates" class="warning">本次将保留重复记录。请确认每一笔都是独立交易。</p>
      <div class="grid">
        <button v-if="file && previewing" class="button" type="button" :disabled="busy || !writeCount" @click="submit(true)">
          {{ busy ? '正在导入…' : `确认导入 ${writeCount} 行` }}
        </button>
        <button v-else-if="!result || file" class="button" :class="{ secondary: result }" type="button" :disabled="!file || busy" @click="submit(false)">
          {{ busy ? '正在核对…' : batchId ? '预览重试原批次' : '预览导入' }}
        </button>
        <button v-if="result?.undoId" class="button secondary" type="button" :disabled="busy" @click="undo(result)">
          撤销本次新增的 {{ result.createdCount }} 笔
        </button>
        <button v-if="batchId" class="button ghost" type="button" :disabled="busy" @click="newBatch">开始新批次</button>
      </div>
      <section v-if="previous.length || historyError" class="review" aria-label="我的导入记录">
        <strong>我的导入记录 · 最近 10 次</strong>
        <p v-if="historyError" role="status">记录暂时无法加载 <button type="button" class="button ghost compact" @click="loadHistory()">重试</button></p>
        <div v-for="item in previous" :key="item.receiptId" class="receipt">
          <div>
            <time :datetime="item.importedAt">{{ item.importedAt?.replace('T', ' ') }}</time>
            <span>新增 {{ item.createdCount }} · 更新 {{ item.updatedCount }} · 跳过 {{ item.skippedCount }} · 错误 {{ item.errorCount }}</span>
          </div>
          <strong v-if="item.undone">新增已撤销</strong>
          <button v-else-if="item.undoId" class="button secondary compact" type="button" :disabled="busy" @click="undo(item)">撤销新增 {{ item.createdCount }} 笔</button>
        </div>
      </section>
    </div>
  </UiModal>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, shallowRef, watch } from 'vue'
import { transactionsApi } from '@/api'
import { ApiError, invalidateQueries } from '@/api/http'
import MessageBanner from '@/components/MessageBanner.vue'
import UiModal from '@/components/UiModal.vue'
import { useMessage } from '@/composables/useMessage'
import { useConfirm } from '@/composables/useConfirm'
import { useLedgerStore } from '@/stores/ledger'
import { ledgerScope, readLocal, removeLocal, writeLocal } from '@/utils/localState'
import type { ImportReceipt, ImportResult } from '@/types'
import { downloadBlob, formatMoney } from '@/utils/format'

const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ imported: [] }>()
const ledger = useLedgerStore()
const { confirm } = useConfirm()
const { message, showInfo, showError, showSuccess, clear } = useMessage()
const file = ref<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const summary = ref<HTMLElement | null>(null)
const result = shallowRef<ImportResult | null>(null)
const history = shallowRef<ImportReceipt[]>([])
const historyError = ref(false)
const previous = computed(() => history.value.filter(item => item.receiptId !== result.value?.receiptId))
let historyRequest = 0
const busy = ref(false)
const allowDuplicates = ref(false)
const batchKey = `draft:${ledgerScope()}:csv-batch`
const batchId = ref(readLocal<string>(batchKey) || '')
let pendingBatch = ''
const previewing = computed(() => Boolean(result.value?.previewToken))
const writeCount = computed(() => result.value ? result.value.createdCount + result.value.updatedCount : 0)
const counts = computed(() => [
  { label: '新增', count: result.value?.createdCount },
  { label: '更新', count: result.value?.updatedCount },
  { label: '跳过', count: result.value?.skippedCount },
  { label: '错误', count: result.value?.errorCount }
])

function resetFile(): void {
  file.value = null
  if (fileInput.value) fileInput.value.value = ''
  allowDuplicates.value = false
  if (previewing.value) result.value = null
  pendingBatch = ''
}

async function loadHistory(): Promise<void> {
  const request = ++historyRequest
  try {
    const receipts = await transactionsApi.importHistory()
    if (request !== historyRequest) return
    history.value = receipts
    historyError.value = false
  } catch {
    if (request === historyRequest) historyError.value = true
  }
}

watch(open, visible => {
  if (visible) void loadHistory()
  else {
    resetFile()
    result.value = null
    clear()
  }
}, { immediate: true })

function onFileChange(event: Event): void {
  file.value = (event.target as HTMLInputElement).files?.[0] || null
  allowDuplicates.value = false
  result.value = null
  clear()
}

function toggleDuplicates(): void {
  allowDuplicates.value = !allowDuplicates.value
  result.value = null
  void submit(false)
}

async function newBatch(): Promise<void> {
  if (busy.value || !await confirm({ title: '开始新批次', message: '结束原批次重试。已导入的交易会保留，仍可在导入记录中撤销新增交易。', confirmText: '开始新批次' })) return
  resetFile()
  removeLocal(batchKey)
  batchId.value = ''
  result.value = null
  clear()
  fileInput.value?.focus()
}

async function submit(commit: boolean): Promise<void> {
  const selected = file.value
  const token = commit ? result.value?.previewToken : undefined
  if (!selected || busy.value || (commit && (!token || !writeCount.value))) return
  busy.value = true
  clear()
  try {
    pendingBatch ||= batchId.value || crypto.randomUUID()
    if (commit) batchId.value = pendingBatch
    const retained = !commit || writeLocal(batchKey, pendingBatch)
    const response = await transactionsApi.import(selected, pendingBatch, allowDuplicates.value, token)
    if (!commit && selected !== file.value) return
    result.value = response
    if (commit) {
      historyRequest++
      history.value = [response, ...history.value.filter(item => item.receiptId !== response.receiptId)].slice(0, 10)
      allowDuplicates.value = false
      if (!retained) showInfo('浏览器无法保存批次，请在本页完成重试。')
      emit('imported')
    }
    await nextTick()
    summary.value?.focus()
  } catch (error) {
    if (commit && (!(error instanceof ApiError) || !error.status || error.status >= 500 || error.status < 400)) {
      await loadHistory()
      if (history.value.some(item => item.receiptId === token)) {
        result.value = null
        allowDuplicates.value = false
        invalidateQueries()
        emit('imported')
        showSuccess('已从导入记录确认写入成功，请查看下方回执。')
      } else {
        showInfo('暂未确认是否写入。请联网后查看导入记录，或使用原文件重试本次确认。')
      }
      return
    }
    result.value = null
    allowDuplicates.value = false
    showError(error)
  } finally {
    busy.value = false
  }
}

async function undo(receipt: ImportReceipt): Promise<void> {
  if (!receipt?.undoId || busy.value) return
  if (!await confirm({ title: '撤销本次新增', message: `将 ${receipt.importedAt?.replace('T', ' ') || '本次'} 导入的 ${receipt.createdCount} 笔新增交易移入「最近删除」。已更新的交易、账户和标签会保留。`, confirmText: '确认撤销', danger: true })) return
  busy.value = true
  clear()
  try {
    const { undoneCount } = await transactionsApi.undoImport(receipt.undoId)
    historyRequest++
    history.value = history.value.map(item => item.undoId === receipt.undoId ? { ...item, undoId: undefined, undone: true } : item)
    if (receipt.undoId === result.value?.undoId) resetFile()
    result.value = null
    showSuccess(undoneCount ? `已将 ${undoneCount} 笔交易移入「最近删除」。` : '这次导入已撤销。')
    emit('imported')
    fileInput.value?.focus()
  } catch (error) {
    showError(error)
  } finally {
    busy.value = false
  }
}

function downloadErrors(): void {
  if (!result.value) return
  const lines = ['行号,字段,错误', ...result.value.errors.map(error => [error.row, error.field, error.message]
    .map(value => `"${String(value).replace(/"/g, '""')}"`).join(','))]
  downloadBlob(new Blob([`\uFEFF${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8' }), 'CSV导入错误.csv')
}

function downloadDuplicates(): void {
  if (!result.value) return
  const lines = ['行号,匹配账单ID,匹配文件行号,日期,金额', ...result.value.duplicates.map(item =>
    [item.row, item.sourceRow ? '' : item.transactionId, item.sourceRow || '', item.date, item.amount].join(','))]
  downloadBlob(new Blob([`\uFEFF${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8' }), 'CSV疑似重复.csv')
}
</script>

<style scoped>
.import-flow { grid-template-columns: minmax(0, 1fr); font-size: 14px; line-height: 1.55; }
.import-flow p, .import-flow .message { margin: 0; }
.form-field, .input { min-width: 0; }
.import-summary, .review { display: grid; gap: 10px; overflow-wrap: anywhere; }
.counts { display: grid; grid-template-columns: repeat(4, 1fr); text-align: center; margin: 10px 0 0; padding: 12px 0; border-radius: var(--radius-sm); background: var(--color-surface-soft); }
.counts dt { color: var(--color-muted); font-size: 13px; }
.counts dd { font: 700 22px var(--font-num); margin: 4px 0 0; }
.review { border-top: 1px solid var(--color-border); padding-top: 12px; }
.review ul { list-style: none; margin: 0; padding: 0; }
.review li + li { margin-top: 6px; }
.review span { color: var(--color-muted); display: block; font-size: 13px; }
.review .button { justify-self: start; }
.receipt { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; }
.receipt + .receipt { padding-top: 10px; border-top: 1px solid var(--color-border-soft); }
.receipt time { font-variant-numeric: tabular-nums; }
.import-flow .button { min-height: 44px; }
.warning { color: var(--color-danger-text); }
.checkbox-row { display: flex; align-items: center; gap: 8px; min-height: 44px; font-weight: 650; }
.checkbox-row input { width: 18px; height: 18px; accent-color: var(--color-primary-text); }
.import-flow .button:not(.secondary, .ghost) { background: var(--color-primary-text); }
</style>
