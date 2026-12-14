<template>
  <UiModal :model-value="!!item" :title="copying ? '再记一笔' : '交易详情'" :size="copying ? 'lg' : 'md'" :subtitle="ledger.state.activeLedger?.name" @update:model-value="close">
    <template v-if="item && copying">
      <p class="muted-text">日期已设为今天。请核对金额、分类和账户，保存后新增一笔。关闭将放弃本次填写。</p>
      <p v-if="item.accountId && !accounts.some(account => account.active && account.id === item?.accountId)" class="message info">原账户已停用或不可用，请重新选择。</p>
      <ManualTransactionModal embedded :model-value="true" :repeat="item" :accounts="accounts" :tags="tags" @busy="saving = $event" @saved="onSaved" />
    </template>
    <div v-else-if="item" class="detail">
      <strong class="num" :class="amountClass(item.type)">{{ formatSignedMoney(item.amount, item.type) }}</strong>
      <span>{{ transactionTypeLabel(item.type) }} · {{ item.transactionDate }}{{ item.deletedAt ? ' · 已删除' : item.transactionDate > today() ? ' · 待发生' : '' }}</span>
      <dl>
        <dt>描述</dt><dd>{{ item.description }}</dd>
        <dt>账户</dt><dd>{{ accountName(item.accountId) }}<template v-if="item.counterAccountId"> → {{ accountName(item.counterAccountId) }}</template></dd>
        <template v-if="item.category"><dt>分类</dt><dd>{{ [item.parentCategoryName, item.category].filter(Boolean).join(' / ') }}</dd></template>
        <template v-if="item.parsedMerchant"><dt>商户</dt><dd>{{ item.parsedMerchant }}</dd></template>
        <template v-if="item.relatedUser"><dt>相关人员</dt><dd>{{ item.relatedUser }}</dd></template>
        <template v-if="item.tags?.length"><dt>标签</dt><dd>{{ item.tags.map(tag => tag.name).join('、') }}</dd></template>
        <template v-if="item.note"><dt>备注</dt><dd>{{ item.note }}</dd></template>
        <template v-if="item.recurringBillId"><dt>周期账单</dt><dd>#{{ item.recurringBillId }} · {{ item.recurringOccurrenceDate }}</dd></template>
        <template v-else-if="item.aiModelUsed"><dt>识别模型</dt><dd>{{ item.aiModelUsed }}</dd></template>
        <template v-if="item.createdBy"><dt>创建人</dt><dd>{{ item.createdBy }}</dd></template>
        <template v-if="item.updatedAt"><dt>最近更新</dt><dd>{{ formatDateTime(item.updatedAt) }}</dd></template>
        <template v-if="item.deletedAt"><dt>删除时间</dt><dd>{{ formatDateTime(item.deletedAt) }}</dd></template>
      </dl>
      <p v-if="copyError" class="message error" role="alert">{{ copyError }}</p>
      <button v-if="ledger.canEdit.value && !item.deletedAt && item.type !== 'TRANSFER'" class="button secondary" type="button" :disabled="preparing" @click="repeat">{{ preparing ? '准备中…' : '再记一笔' }}</button>
    </div>
  </UiModal>
</template>

<script setup lang="ts">
import { defineAsyncComponent, ref, watch } from 'vue'
import { accountsApi, tagsApi } from '@/api'
import UiModal from '@/components/UiModal.vue'
import { useLedgerStore } from '@/stores/ledger'
import { useRecording } from '@/stores/recording'
import type { AccountOption, Tag, Transaction } from '@/types'
import { amountClass, formatDateTime, formatSignedMoney, today, transactionTypeLabel } from '@/utils/format'

const item = defineModel<Transaction | null>({ required: true })
const ManualTransactionModal = defineAsyncComponent(() => import('@/components/ManualTransactionModal.vue'))
const ledger = useLedgerStore()
const accounts = ref<AccountOption[]>([])
const tags = ref<Tag[]>([])
const copying = ref(false)
const preparing = ref(false)
const saving = ref(false)
const copyError = ref('')
watch(item, async value => {
  copying.value = false
  copyError.value = ''
  if (!value?.accountId) return
  try {
    const list = await accountsApi.list()
    if (item.value === value && !copying.value) accounts.value = list
  } catch { if (item.value === value && !copying.value) accounts.value = [] }
})
async function repeat(): Promise<void> {
  const source = item.value
  if (!source || preparing.value || !ledger.canEdit.value || source.deletedAt || source.type === 'TRANSFER') return
  preparing.value = true
  copyError.value = ''
  try {
    const [options, labels] = await Promise.all([accountsApi.options(), tagsApi.list()])
    if (item.value !== source) return
    accounts.value = options
    tags.value = labels
    copying.value = true
  } catch {
    if (item.value === source) copyError.value = '账户和标签加载失败，请重试。'
  } finally { preparing.value = false }
}
function onSaved(result?: { queued: boolean }): void {
  useRecording().notifySaved(result?.queued)
  item.value = null
}
function accountName(id?: number | null): string {
  return id ? accounts.value.find(account => account.id === id)?.name || `账户 #${id}` : '未指定'
}
function close(open: boolean): void { if (!open && !saving.value) item.value = null }
</script>

<style scoped>
.detail { display: grid; gap: 6px; overflow-wrap: anywhere; }
.detail strong { font-size: 30px; }
.detail dl { display: grid; grid-template-columns: max-content 1fr; gap: 14px 24px; }
.detail dt { color: var(--color-muted); }
.detail dd { margin: 0; white-space: pre-wrap; }
</style>
