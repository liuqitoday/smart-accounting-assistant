<template>
  <div class="transactions-view">
    <PageHeader :title="inTrash ? '最近删除' : '账单明细'">
      <template #actions>
        <button class="button ghost compact trash-toggle" type="button" @click="toggleTrash">
          <History />{{ inTrash ? '返回账单' : '最近删除' }}
        </button>
        <button v-if="!inTrash" class="button secondary compact recurring-bills-btn" type="button" @click="recurringOpen = true">
          <CalendarClock />
          周期账单
        </button>
        <button v-if="!inTrash" class="button secondary compact import-export-btn" type="button" :disabled="!ledger.canEdit.value" @click="openImportModal">
          <Upload />
          导入 CSV
        </button>
        <button v-if="!inTrash" class="button secondary compact import-export-btn" type="button" :disabled="exporting || showingPreviousQuery" @click="exportCsv">
          <Download />
          {{ exporting ? '导出中...' : '导出' }}
        </button>
      </template>
    </PageHeader>

    <MessageBanner :message="message.text" :type="message.type" @dismissed="clear" />

    <section class="section-stack transactions-stack">
      <p v-if="inTrash" class="muted-text">{{ ledger.state.activeLedger?.name }} · 已删除的记录不计入收支或余额。{{ ledger.canEdit.value ? '恢复后会重新计入。' : '仅账本所有者或编辑者可以恢复。' }}</p>
      <div class="filter-accordion t-acc" :data-open="String(filtersOpen)">
        <div class="quick-search">
          <div class="search-input-wrapper">
            <label for="transaction-search" class="search-label">关键词搜索</label>
            <input id="transaction-search" v-model="searchKeyword" class="input search-input-field" type="text" placeholder="搜索描述、商户、备注" @keydown.enter="onSearchEnter" />
            <Search class="search-icon" :size="17" aria-hidden="true" />
            <button v-if="searchKeyword" class="clear-search-btn" type="button" aria-label="清空搜索" @click="searchKeyword = ''; applyFilters()"><X :size="16" /></button>
          </div>
          <button class="button compact" type="button" @click="applyFilters">查询</button>
          <button
            ref="filterToggle"
            class="button secondary compact filter-toggle t-acc-head"
            type="button"
            aria-controls="transaction-filters"
            :aria-expanded="filtersOpen"
            @click="filtersOpen = !filtersOpen"
          >
            <SlidersHorizontal />
            {{ filtersOpen ? '收起筛选' : '筛选' }}<span v-if="appliedFilterCount" class="filter-count">{{ appliedFilterCount }} 项</span>
          </button>
        </div>
        <div class="quick-periods" role="group" aria-label="账单时间范围">
          <button v-for="option in quickPeriods" :key="option.label" type="button" :aria-pressed="appliedFilters.startDate === option.start && appliedFilters.endDate === option.end" @click="choosePeriod(option)">{{ option.label }}</button>
          <button v-if="appliedFilterCount" type="button" @click="resetFilters">重置</button>
        </div>

        <div
          id="transaction-filters"
          class="t-acc-panel"
          :aria-hidden="!filtersOpen"
          :inert="filtersOpen ? undefined : true"
        >
          <div class="t-acc-panel-inner">
            <div class="filter-bar">
              <div class="form-field">
                <label for="transaction-filter-type">类型</label>
                <div class="filter-select-control" :class="{ 'has-value': filters.type }">
                  <select id="transaction-filter-type" v-model="typeFilter" class="select">
                    <option value="">全部</option>
                    <option value="CASH_FLOW">仅收支</option>
                    <option value="EXPENSE">支出</option>
                    <option value="INCOME">收入</option>
                    <option value="TRANSFER">转账</option>
                  </select>
                  <button
                    v-if="filters.type"
                    class="filter-clear-btn"
                    type="button"
                    aria-label="清除类型"
                    title="清除类型"
                    @click="filters.type = ''"
                  >
                    <X />
                  </button>
                </div>
              </div>
              <div class="form-field">
                <label for="transaction-start-date">开始日期</label>
                <input id="transaction-start-date" v-model="filters.startDate" class="input" type="date" />
              </div>
              <div class="form-field">
                <label for="transaction-end-date">结束日期</label>
                <input id="transaction-end-date" v-model="filters.endDate" class="input" type="date" />
              </div>
              <div class="form-field">
                <label for="transaction-tag-filter">标签</label>
                <div class="filter-select-control" :class="{ 'has-value': tagFilterProxy }">
                  <select id="transaction-tag-filter" v-model="tagFilterProxy" class="select">
                    <option value="">全部标签</option>
                    <option v-for="tag in tags" :key="tag.id" :value="tag.id">{{ tag.name }}</option>
                  </select>
                  <button
                    v-if="tagFilterProxy"
                    class="filter-clear-btn"
                    type="button"
                    aria-label="清除标签"
                    title="清除标签"
                    @click="tagFilterProxy = ''"
                  >
                    <X />
                  </button>
                </div>
              </div>
              <div class="form-field">
                <label for="transaction-category-filter">分类</label>
                <CategorySelector v-model="categoryFilterProxy" input-id="transaction-category-filter" :categories="allCategories" />
              </div>
              <div class="form-field">
                <label for="transaction-created-by">创建人</label>
                <input id="transaction-created-by" v-model.trim="filters.createdBy" class="input" type="text" placeholder="输入用户名" />
              </div>
              <div class="form-field">
                <label for="transaction-account-filter">账户</label>
                <div class="filter-select-control" :class="{ 'has-value': filters.accountId }">
                  <select id="transaction-account-filter" v-model="accountFilterProxy" class="select">
                    <option value="">全部账户</option>
                    <option v-for="account in accounts" :key="account.id" :value="account.id">{{ account.name }}</option>
                  </select>
                  <button
                    v-if="filters.accountId"
                    class="filter-clear-btn"
                    type="button"
                    aria-label="清除账户"
                    title="清除账户"
                    @click="accountFilterProxy = ''"
                  >
                    <X />
                  </button>
                </div>
              </div>
              <div class="form-field">
                <label for="transaction-merchant-filter">商家</label>
                <input id="transaction-merchant-filter" v-model.trim="merchantFilter" class="input" type="text" placeholder="商家名称" />
              </div>
              <div class="form-field">
                <label for="transaction-min-amount">最小金额</label>
                <input id="transaction-min-amount" v-model="minAmountFilter" class="input" type="number" step="0.01" min="0" />
              </div>
              <div class="form-field">
                <label for="transaction-max-amount">最大金额</label>
                <input id="transaction-max-amount" v-model="maxAmountFilter" class="input" type="number" step="0.01" min="0" />
              </div>
              <div class="filter-actions">
                <button class="button" type="button" @click="applyFilters">应用筛选</button>
                <button class="button secondary" type="button" @click="resetFilters">清空条件</button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="flow-context">
        <div class="flow-toolbar">
          <h2 ref="resultsHeading" class="panel-title" tabindex="-1">交易明细</h2>
          <div v-if="page.totals" class="result-totals">
            <span>{{ page.totals.count }} 笔</span>
            <span class="negative">支 {{ formatMoney(page.totals.expense) }}</span>
            <span class="positive">收 {{ formatMoney(page.totals.income) }}</span>
            <span v-if="page.totals.future">含 {{ page.totals.future }} 笔待发生</span>
          </div>
          <button class="button ghost compact" type="button" @click="toggleSort">
            日期 {{ sortDirection === 'desc' ? '↓' : '↑' }}
          </button>
        </div>
        <p v-if="appliedFilterCount || showingPreviousQuery || loading || inTrash" class="flow-summary" role="status" :title="resultsContext">{{ resultsContext }}</p>
      </div>

      <div v-if="referenceError" class="refresh-notice error" role="alert">
        <span>{{ referenceError }}</span>
        <button class="button ghost compact" type="button" @click="loadFilterData">重试筛选数据</button>
      </div>
      <div v-if="listError" class="refresh-notice error" role="alert">
        <span>{{ listError }}</span>
        <button class="button ghost compact" type="button" @click="loadTransactions()">重新加载</button>
      </div>
      <div v-if="loading && !hasLoaded" class="transaction-skeleton" role="status" aria-label="正在加载账单">
        <div v-for="row in 5" :key="row" class="transaction-skeleton-row">
          <SkeletonBlock style="width: 40px; height: 40px; border-radius: 12px" />
          <div><SkeletonBlock style="width: 65%; height: 18px" /><SkeletonBlock style="width: 40%; height: 12px; margin-top: 10px" /></div>
          <SkeletonBlock style="width: 62px; height: 22px" />
        </div>
      </div>
      <div v-else-if="hasLoaded" ref="resultsList" class="results-list">
        <TransactionFlow
          :transactions="page.content"
          :day-summaries="page.daySummaries"
          show-actions
          :can-edit="ledger.canEdit.value && !showingPreviousQuery && !restoring && !removing"
          :row-motion="listRowMotion"
          :edited-row-id="editedRowId"
          @edit="openEdit"
          @remove="remove"
          @restore="restoreDeleted"
          @detail="detail = $event"
        />
        <div v-if="!page.content.length && !listError" class="empty-state coins">
          <span>{{ appliedFilterCount ? '没有符合条件的记录' : inTrash ? '没有已删除的账单' : '这个账本还没有账单' }}</span>
          <button v-if="appliedFilterCount" class="button secondary" type="button" @click="resetFilters">清空筛选</button>
          <button v-else-if="!inTrash && ledger.canEdit.value" class="button" type="button" @click="openRecording('manual')">记第一笔</button>
        </div>
      </div>

      <div v-if="page.totalPages > 1 || page.number > 0" class="pagination">
        <button class="button secondary compact" type="button" :disabled="loading || showingPreviousQuery || page.first" @click="paginate(page.number - 1)">上一页</button>
        <span class="muted-text">第 {{ page.number + 1 }} / {{ Math.max(page.totalPages, 1) }} 页，共 {{ page.totalElements }} 条</span>
        <button class="button secondary compact" type="button" :disabled="loading || showingPreviousQuery || page.last || page.totalPages === 0" @click="paginate(page.number + 1)">下一页</button>
      </div>
    </section>

    <span class="mutation-announcement" role="status">{{ mutationNotice }}</span>
    <span class="mutation-announcement" role="status">{{ editNotice }}</span>
    <Transition name="mutation-notice">
      <div v-if="mutationNotice || editNotice" class="transaction-notice">
        <div class="transaction-notice-copy" aria-hidden="true">
          <span v-if="mutationNotice">{{ mutationNotice }}</span>
          <span v-if="editNotice">{{ editNotice }}</span>
        </div>
        <button v-if="undoTarget" ref="undoButton" class="button secondary compact" type="button" :aria-disabled="restoring || removing" :aria-label="`撤销删除「${undoTarget.description}」`" @click="undoDelete">
          {{ restoring ? '恢复中…' : '撤销' }}
        </button>
      </div>
    </Transition>

    <TransactionDetail v-model="detail" />
    <UiModal v-model="editOpen" title="编辑交易" size="lg">
      <form v-if="editForm" class="form-grid" @submit.prevent="saveEdit">
        <p v-if="editLoading" class="form-field full refresh-status" role="status">正在核对交易详情...</p>
        <div v-if="editLoadError" class="form-field full refresh-notice error" role="alert">
          <span>{{ editLoadError }}</span>
          <button class="button ghost compact" type="button" @click="retryEdit">重新加载详情</button>
        </div>
        <fieldset class="form-grid edit-fields" :disabled="editLoading || savingEdit || !!editLoadError" :inert="editLoading || savingEdit || !!editLoadError ? true : undefined">
          <div class="form-field">
            <label for="edit-transaction-amount">金额</label>
            <input id="edit-transaction-amount" v-model="editForm.amount" class="input" type="number" step="0.01" required />
          </div>
          <div class="form-field">
            <label for="edit-transaction-type">类型</label>
            <select id="edit-transaction-type" v-model="editForm.type" class="select" @change="onEditTypeChange">
              <option value="EXPENSE">支出</option>
              <option value="INCOME">收入</option>
            </select>
          </div>
          <div class="form-field">
            <label for="edit-transaction-date">日期</label>
            <input id="edit-transaction-date" v-model="editForm.transactionDate" class="input" type="date" required />
          </div>
          <div class="form-field">
            <label for="edit-transaction-category">分类</label>
            <CategorySelector
              input-id="edit-transaction-category"
              v-model="editForm.categoryId"
              :categories="flatEditCategories"
              :allow-empty="false"
              placeholder="请选择分类"
              search-placeholder="搜索分类名称或父级..."
            />
          </div>
          <div class="form-field">
            <label for="edit-transaction-account">账户</label>
            <select id="edit-transaction-account" v-model="editAccountProxy" class="select">
              <option value="">未指定账户</option>
              <option v-for="account in activeAccounts" :key="account.id" :value="account.id">
                {{ account.icon || defaultAccountIcon(account.type) }} {{ account.name }}
              </option>
            </select>
          </div>
          <div class="form-field">
            <label for="edit-transaction-merchant">商户</label>
            <input id="edit-transaction-merchant" v-model.trim="editForm.parsedMerchant" class="input" />
          </div>
          <div class="form-field">
            <label for="edit-transaction-related-user">相关人员</label>
            <input id="edit-transaction-related-user" v-model.trim="editForm.relatedUser" class="input" />
          </div>
          <div class="form-field full">
            <label for="edit-transaction-description">描述</label>
            <input id="edit-transaction-description" v-model.trim="editForm.description" class="input" required />
          </div>
          <div class="form-field full">
            <label for="edit-transaction-note">备注</label>
            <textarea id="edit-transaction-note" v-model.trim="editForm.note" class="textarea" />
          </div>
          <div class="form-field full">
            <span id="edit-transaction-tags-label" class="field-label">标签</span>
            <TagSelector labelledby="edit-transaction-tags-label" :tags="tags" :selected-ids="editTagIds" @update:selected-ids="editTagIds = $event" />
          </div>
        </fieldset>
        <div class="form-field full">
          <div v-if="conflict" role="alert" class="grid">
            <strong>这笔交易已被修改，你的输入还在。</strong>
            <span>原金额 {{ formatMoney(originalEdit?.amount) }}，最新金额 {{ formatMoney(conflict.amount) }}，最新备注：{{ conflict.note || '无' }}</span>
            <div class="actions">
              <button v-if="canMergeNote" type="button" class="button compact" :disabled="savingEdit" @click="mergeNote">保留最新账目，仅保存我的备注</button>
              <button type="button" class="button secondary compact" :disabled="savingEdit" @click="openEdit(conflict)">放弃输入，加载最新版本</button>
            </div>
          </div>
          <MessageBanner :message="editMessage.text" :type="editMessage.type" @dismissed="clearEditMessage" />
        </div>
        <div class="form-field full row-actions">
          <button class="button" type="submit" :disabled="savingEdit || editLoading || !!editLoadError || !!conflict">{{ savingEdit ? '保存中...' : '保存' }}</button>
          <button class="button secondary" type="button" @click="editOpen = false">取消</button>
        </div>
      </form>
    </UiModal>

    <ImportTransactionsModal v-model="importOpen" @imported="onImported" />

    <RecurringBillsModal v-model="recurringOpen" :can-edit="ledger.canEdit.value" @generated="onRecurringGenerated" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'
import { CalendarClock, Download, History, Search, SlidersHorizontal, Upload, X } from 'lucide-vue-next'
import { accountsApi, categoriesApi, tagsApi, transactionsApi } from '@/api'
import { ApiError } from '@/api/http'
import { flattenCategories } from '@/utils/category'
import ImportTransactionsModal from '@/components/ImportTransactionsModal.vue'
import SkeletonBlock from '@/components/SkeletonBlock.vue'
import { useDataRefresh } from '@/composables/useDataRefresh'
import CategorySelector from '@/components/CategorySelector.vue'
import MessageBanner from '@/components/MessageBanner.vue'
import PageHeader from '@/components/PageHeader.vue'
import RecurringBillsModal from '@/components/RecurringBillsModal.vue'
import TagSelector from '@/components/TagSelector.vue'
import TransactionFlow from '@/components/TransactionFlow.vue'
import TransactionDetail from '@/components/TransactionDetail.vue'
import UiModal from '@/components/UiModal.vue'
import { useConfirm } from '@/composables/useConfirm'
import { useMessage } from '@/composables/useMessage'
import { useLedgerStore } from '@/stores/ledger'
import { openRecording } from '@/stores/recording'
import type { AccountOption, Category, TransactionPage, Tag, Transaction, TransactionFilters, UpdateTransactionRequest } from '@/types'
import { defaultAccountIcon, downloadBlob, formatMoney, today } from '@/utils/format'
import { isModalScrollLocked } from '@/utils/modalScrollLock'
import { hydrateFiltersFromQuery, normalizedQueryKey, toTransactionQuery } from '@/utils/transactionQuery'

const ledger = useLedgerStore()
const route = useRoute()
const router = useRouter()
const loading = ref(false)
const hasLoaded = ref(false)
const listError = ref('')
const referenceError = ref('')
const requestedPage = ref(0)
const appliedFilters = ref<TransactionFilters>({ size: 20 })
const displayedFilters = shallowRef<TransactionFilters | null>(null)
const displayedQueryKey = ref('')
const editLoading = ref(false)
const editLoadError = ref('')
const savingEdit = ref(false)
const editOpen = ref(false)
const importOpen = ref(false)
const recurringOpen = ref(false)
const exporting = ref(false)
const sortDirection = ref<'asc' | 'desc'>('desc')
const filtersOpen = ref(false)
const detail = shallowRef<Transaction | null>(null)
const inTrash = computed(() => appliedFilters.value.status === 'deleted')
const filterToggle = ref<HTMLButtonElement | null>(null)
const resultsHeading = ref<HTMLElement | null>(null)
const resultsList = ref<HTMLElement | null>(null)
const tags = ref<Tag[]>([])
const accounts = ref<AccountOption[]>([])
const categories = ref<Category[]>([])
const editCategories = ref<Category[]>([])
const editAllCategories = ref<Category[]>([])
const editForm = ref<Partial<Transaction> | null>(null)
const originalEdit = shallowRef<Transaction | null>(null)
const conflict = shallowRef<Transaction | null>(null)
const canMergeNote = computed(() => conflict.value && conflict.value.type !== 'TRANSFER' &&
  conflict.value.note === originalEdit.value?.note && editForm.value?.note !== originalEdit.value?.note)
const editTagIds = ref<number[]>([])
const filters = reactive<TransactionFilters>({
  type: '',
  startDate: '',
  endDate: '',
  tagIds: [],
  categoryId: undefined,
  size: 20
})
const searchKeyword = ref('')
const lastHydratedKey = ref('')
const undoTarget = shallowRef<Transaction | null>(null)
const undoButton = ref<HTMLButtonElement | null>(null)
const mutationNotice = ref('')
const editNotice = ref('')
const queuedEditedRowId = ref<number | null>(null)
const editedRowId = ref<number | null>(null)
const restoring = ref(false)
const removing = ref(false)
const rowMotion = shallowRef<{ id: number; kind: 'remove' | 'restore'; queryKey: string } | null>(null)
let mutationTimer: number | undefined
let editNoticeTimer: number | undefined
let editedRowTimer: number | undefined
let editContext = 0
let undoOrigin: Element | null = null
let disposed = false
const page = reactive<TransactionPage>({
  content: [],
  totalElements: 0,
  totalPages: 0,
  size: 20,
  number: 0,
  first: true,
  last: true
})
const { message, show, showError, clear } = useMessage()
const { message: editMessage, show: showEdit, showError: showEditError, clear: clearEditMessage } = useMessage()
const { confirm } = useConfirm()

const tagFilterProxy = computed({
  get: () => filters.tagIds?.[0] ?? '',
  set: value => {
    filters.tagIds = value === '' ? [] : [Number(value)]
  }
})
const allCategories = computed(() => flattenCategories(categories.value))
const categoryFilterProxy = computed({
  get: () => filters.categoryId ?? '',
  set: value => {
    filters.categoryId = value === '' ? undefined : Number(value)
  }
})
const accountFilterProxy = computed({
  get: () => filters.accountId ?? '',
  set: value => {
    filters.accountId = value === '' ? undefined : Number(value)
  }
})
const merchantFilter = computed({
  get: () => filters.merchant ?? '',
  set: value => {
    filters.merchant = value === '' ? undefined : value
  }
})
const minAmountFilter = computed({
  get: () => filters.minAmount ?? '',
  set: value => {
    filters.minAmount = value === '' ? undefined : value
  }
})
const maxAmountFilter = computed({
  get: () => filters.maxAmount ?? '',
  set: value => {
    filters.maxAmount = value === '' ? undefined : value
  }
})
const activeAccounts = computed(() => accounts.value.filter(account => account.active))
const typeFilter = computed({
  get: () => filters.cashFlowOnly ? 'CASH_FLOW' : filters.type || '',
  set: (value: Transaction['type'] | 'CASH_FLOW' | '') => {
    filters.type = value === 'CASH_FLOW' ? '' : value
    filters.cashFlowOnly = value === 'CASH_FLOW' ? '1' : undefined
  }
})
const quickPeriods = computed(() => {
  const end = today()
  const start = `${end.slice(0, 7)}-01`
  const last = new Date(`${start}T00:00:00Z`)
  last.setUTCDate(0)
  const previous = last.toISOString().slice(0, 10)
  return [
    { label: '全部日期', start: '', end: '' },
    { label: '本月', start, end },
    { label: '上月', start: `${previous.slice(0, 7)}-01`, end: previous },
    { label: '今天', start: end, end }
  ]
})
const showingPreviousQuery = computed(() => hasLoaded.value && displayedQueryKey.value !== lastHydratedKey.value)
const appliedFilterCount = computed(() => summarizeFilters(appliedFilters.value).length)
const listRowMotion = computed(() => showingPreviousQuery.value || rowMotion.value?.queryKey !== lastHydratedKey.value ? null : rowMotion.value)
const resultsContext = computed(() => {
  const conditions = summarizeFilters(displayedFilters.value ?? appliedFilters.value)
  const summary = conditions.length ? conditions.join(' · ') : inTrash.value ? '所有已删除账单' : '全部账单'
  if (loading.value && hasLoaded.value) return `正在更新账单，当前显示：${summary}`
  if (showingPreviousQuery.value) return `上次结果：${summary}`
  return summary
})
const flatEditCategories = computed(() => flattenCategories(editCategories.value))
const editAccountProxy = computed({
  get: () => editForm.value?.accountId ?? '',
  set: value => {
    if (editForm.value) {
      editForm.value.accountId = value === '' ? null : Number(value)
    }
  }
})
let listSequence = 0
let editSequence = 0
let pendingList: { key: string; promise: Promise<boolean> } | null = null

hydrateRoute()
useDataRefresh(async () => {
  hydrateRoute()
  await Promise.all([loadTransactions(), loadFilterData()])
})
watch(() => route.query, () => {
  if (route.name && route.name !== 'transactions') return
  if (hydrateRoute()) void loadTransactions()
})
watch(editOpen, open => {
  if (!open) editSequence++
})
watch(() => route.name, name => {
  if (name === 'transactions') return
  resetEditedRow()
  window.clearTimeout(editNoticeTimer)
  editNotice.value = ''
})
watch([queuedEditedRowId, isModalScrollLocked], ([id, locked]) => {
  if (id == null || locked) return
  queuedEditedRowId.value = null
  if (showingPreviousQuery.value || listError.value || !page.content.some(item => item.id === id)) return
  editedRowId.value = id
  editedRowTimer = window.setTimeout(() => { editedRowId.value = null }, 1000)
}, { flush: 'post' })
watch([undoTarget, isModalScrollLocked], ([target, locked]) => {
  if (!target || locked || route.name !== 'transactions') return
  const active = document.activeElement
  if (active === document.body || active === undoOrigin) undoButton.value?.focus({ preventScroll: true })
}, { flush: 'post' })

onBeforeUnmount(() => {
  disposed = true
  listSequence++
  editSequence++
  window.clearTimeout(mutationTimer)
  window.clearTimeout(editNoticeTimer)
  window.clearTimeout(editedRowTimer)
})

function summarizeFilters(query: TransactionFilters): string[] {
  const conditions: string[] = []
  if (query.keyword) conditions.push(`关键词：${query.keyword}`)
  if (query.cashFlowOnly) conditions.push('仅收支')
  if (query.type) conditions.push({ EXPENSE: '支出', INCOME: '收入', TRANSFER: '转账' }[query.type])
  if (query.startDate || query.endDate) conditions.push(`${query.startDate || '不限起日'} 至 ${query.endDate || '不限截止日'}`)
  if (query.categoryId) conditions.push(`分类：${allCategories.value.find(item => item.id === query.categoryId)?.name ?? `#${query.categoryId}`}`)
  if (query.accountId) conditions.push(`账户：${accounts.value.find(item => item.id === query.accountId)?.name ?? `#${query.accountId}`}`)
  if (query.tagIds?.length) conditions.push(`标签：${query.tagIds.map(id => tags.value.find(item => item.id === id)?.name ?? `#${id}`).join('、')}`)
  if (query.merchant) conditions.push(`商家：${query.merchant}`)
  if (query.createdBy) conditions.push(`创建人：${query.createdBy}`)
  if (query.minAmount != null) conditions.push(`金额 ≥ ${query.minAmount}`)
  if (query.maxAmount != null) conditions.push(`金额 ≤ ${query.maxAmount}`)
  return conditions
}

/** 列表查询与 CSV 导出共用的当前筛选条件（含关键词） */
function currentFilterParams(): TransactionFilters {
  return {
    ...filters,
    keyword: searchKeyword.value.trim() || undefined
  }
}

function applyHydratedFilters(next: TransactionFilters): void {
  filters.status = next.status
  filters.cashFlowOnly = next.cashFlowOnly
  filters.type = next.type || ''
  filters.startDate = next.startDate || ''
  filters.endDate = next.endDate || ''
  filters.tagIds = next.tagIds ?? []
  filters.categoryId = next.categoryId
  filters.accountId = next.accountId
  filters.merchant = next.merchant
  filters.minAmount = next.minAmount
  filters.maxAmount = next.maxAmount
  filters.createdBy = next.createdBy || ''
  searchKeyword.value = next.keyword || ''
}

function queryPage(query: LocationQuery): number {
  const value = Number(Array.isArray(query.page) ? query.page[0] : query.page)
  return Number.isSafeInteger(value) && value >= 0 ? value : 0
}

function hydrateRoute(): boolean {
  if (route.name && route.name !== 'transactions') return false
  const nextPage = queryPage(route.query)
  const nextSort = route.query.sort === 'asc' ? 'asc' : 'desc'
  const key = `${normalizedQueryKey(route.query)}:${nextPage}:${nextSort}`
  if (key === lastHydratedKey.value) return false
  resetEditedRow()
  lastHydratedKey.value = key
  appliedFilters.value = hydrateFiltersFromQuery(route.query)
  applyHydratedFilters(appliedFilters.value)
  requestedPage.value = nextPage
  sortDirection.value = nextSort
  return true
}

async function navigatePage(pageNumber: number, criteria = appliedFilters.value): Promise<boolean> {
  const query = toTransactionQuery(criteria)
  if (criteria.createdBy) query.createdBy = criteria.createdBy
  if (pageNumber > 0) query.page = String(pageNumber)
  if (sortDirection.value === 'asc') query.sort = 'asc'
  const key = `${normalizedQueryKey(query as LocationQuery)}:${pageNumber}:${sortDirection.value}`
  if (key === lastHydratedKey.value) {
    await loadTransactions(pageNumber)
    return false
  }
  return !(await router.push({ name: 'transactions', query }))
}

async function paginate(pageNumber: number): Promise<void> {
  if (await navigatePage(pageNumber)) {
    resultsHeading.value?.focus({ preventScroll: true })
    resultsHeading.value?.scrollIntoView?.({ block: 'start' })
  }
}

function loadTransactions(pageNumber = requestedPage.value, fresh = false): Promise<boolean> {
  const requestedFilters = appliedFilters.value
  const queryKey = lastHydratedKey.value
  const params = { ...requestedFilters, page: pageNumber, sort: `transactionDate,${sortDirection.value}` }
  const key = JSON.stringify(params)
  if (!fresh && pendingList?.key === key) return pendingList.promise
  const sequence = ++listSequence
  requestedPage.value = pageNumber
  loading.value = true
  listError.value = ''
  const promise = (async () => {
    try {
      const result = await transactionsApi.list(params)
      if (sequence !== listSequence) return false
      Object.assign(page, { totals: undefined, daySummaries: undefined }, result)
      displayedFilters.value = requestedFilters
      displayedQueryKey.value = queryKey
      hasLoaded.value = true
      if (editedRowId.value != null && !result.content.some(item => item.id === editedRowId.value)) editedRowId.value = null
      return true
    } catch {
      if (sequence === listSequence) listError.value = hasLoaded.value ? '账单更新失败，当前保留上次结果。' : '账单加载失败，请检查网络后重试。'
      return false
    } finally {
      if (sequence === listSequence) {
        loading.value = false
        pendingList = null
      }
    }
  })()
  pendingList = { key, promise }
  return promise
}

async function loadFilterData(): Promise<void> {
  referenceError.value = ''
  const results = await Promise.allSettled([loadTags(), loadAccounts(), loadCategories()])
  if (results.some(result => result.status === 'rejected')) {
    referenceError.value = '部分筛选选项加载失败，已有账单仍可查看。'
  }
}

async function loadTags(): Promise<void> {
  tags.value = await tagsApi.list()
}

async function loadAccounts(): Promise<void> {
  accounts.value = await accountsApi.options()
}

async function loadCategories(): Promise<void> {
  categories.value = await categoriesApi.list()
}

function onSearchEnter(event: KeyboardEvent): void {
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  applyFilters()
}

function choosePeriod(period: { start: string; end: string }): void {
  filters.startDate = period.start
  filters.endDate = period.end
  applyFilters()
}

function toggleTrash(): void {
  filtersOpen.value = false
  void navigatePage(0, { size: 20, status: inTrash.value ? undefined : 'deleted' })
}

function applyFilters(): void {
  if (filtersOpen.value) {
    filtersOpen.value = false
    filterToggle.value?.focus({ preventScroll: true })
    filterToggle.value?.scrollIntoView?.({ block: 'nearest' })
  }
  void navigatePage(0, currentFilterParams())
}

function resetFilters(): void {
  filters.cashFlowOnly = undefined
  filters.type = ''
  filters.startDate = ''
  filters.endDate = ''
  filters.tagIds = []
  filters.categoryId = undefined
  filters.accountId = undefined
  filters.merchant = undefined
  filters.minAmount = undefined
  filters.maxAmount = undefined
  filters.createdBy = ''
  searchKeyword.value = ''
  applyFilters()
}

function toggleSort(): void {
  sortDirection.value = sortDirection.value === 'desc' ? 'asc' : 'desc'
  void navigatePage(0)
}

async function openEdit(transaction: Transaction): Promise<void> {
  if (transaction.type === 'TRANSFER') {
    show('error', '转账不能通过普通交易表单编辑。')
    return
  }
  const sequence = ++editSequence
  conflict.value = null
  originalEdit.value = null
  editForm.value = { ...transaction }
  editTagIds.value = transaction.tags?.map(tag => tag.id) || []
  editCategories.value = categories.value.filter(category => category.type === transaction.type)
  editLoadError.value = ''
  clearEditMessage()
  editLoading.value = true
  editOpen.value = true
  try {
    const [detail, allCategories] = await Promise.all([
      transactionsApi.get(transaction.id),
      categoriesApi.list()
    ])
    if (sequence !== editSequence || !editOpen.value) return
    if (detail.type === 'TRANSFER') {
      editLoadError.value = '这笔交易已变为转账，请关闭面板后刷新账单。'
      return
    }
    originalEdit.value = detail
    editForm.value = { ...detail }
    editTagIds.value = detail.tags?.map(tag => tag.id) || []
    editAllCategories.value = allCategories
    onEditTypeChange()
  } catch {
    if (sequence === editSequence) editLoadError.value = '详情加载失败，重试成功后即可编辑。'
  } finally {
    if (sequence === editSequence) editLoading.value = false
  }
}

function retryEdit(): void {
  if (editForm.value?.id) void openEdit(editForm.value as Transaction)
}

function onEditTypeChange(): void {
  editCategories.value = editAllCategories.value.filter(category => category.type === editForm.value?.type)
  if (editForm.value?.categoryId && !flattenCategories(editCategories.value).some(category => category.id === editForm.value?.categoryId)) {
    editForm.value.categoryId = undefined
  }
}

async function mergeNote(): Promise<void> {
  const latest = conflict.value
  if (!latest || !canMergeNote.value || savingEdit.value) return
  editForm.value = { ...latest, note: editForm.value?.note }
  originalEdit.value = latest
  editTagIds.value = latest.tags?.map(tag => tag.id) || []
  conflict.value = null
  onEditTypeChange()
  await saveEdit()
}

async function saveEdit(): Promise<void> {
  if (!editForm.value?.id || editLoading.value || savingEdit.value || editLoadError.value || conflict.value) return
  if (!editForm.value.version) {
    showEdit('error', '缺少交易版本，请重新加载详情。')
    return
  }
  if (!editForm.value.categoryId) {
    showEdit('error', '请选择分类后再保存。')
    return
  }
  if (editForm.value.type === 'TRANSFER') {
    showEdit('error', '转账不能通过普通交易表单编辑。')
    return
  }
  const editedId = editForm.value.id
  const sequence = editSequence
  const context = editContext
  savingEdit.value = true
  clearEditMessage()
  try {
    const payload: UpdateTransactionRequest = {
      expectedVersion: editForm.value.version,
      transactionDate: editForm.value.transactionDate!,
      type: editForm.value.type!,
      amount: editForm.value.amount!,
      description: editForm.value.description!,
      parsedMerchant: editForm.value.parsedMerchant,
      note: editForm.value.note,
      relatedUser: editForm.value.relatedUser,
      categoryId: editForm.value.categoryId!,
      accountId: editForm.value.accountId,
      tagIds: editTagIds.value
    }
    await transactionsApi.update(editedId, payload)
    if (disposed || sequence !== editSequence) return
    editOpen.value = false
    if (route.name !== 'transactions') return
    showEditNotice()
    if (context === editContext) clearEditedRow()
    const refreshed = await loadTransactions(requestedPage.value, true)
    if (!disposed && refreshed && context === editContext && route.name === 'transactions') queuedEditedRowId.value = editedId
  } catch (error) {
    if (disposed || sequence !== editSequence) return
    if (error instanceof ApiError && error.response?.errorCode === 'VERSION_CONFLICT') {
      try {
        const latest = await transactionsApi.get(editedId)
        if (sequence === editSequence) conflict.value = latest
      } catch (reason) {
        if (sequence === editSequence) showEdit('error', reason instanceof ApiError && reason.status === 404
          ? '这笔交易已删除或不可用，未覆盖任何内容。' : '交易已变更，未能加载最新内容，请重试。')
      }
    } else showEditError(error)
  } finally {
    savingEdit.value = false
  }
}

function showEditNotice(): void {
  window.clearTimeout(editNoticeTimer)
  editNotice.value = '交易记录已更新。'
  editNoticeTimer = window.setTimeout(() => { editNotice.value = '' }, 3000)
}

function clearEditedRow(): void {
  window.clearTimeout(editedRowTimer)
  editedRowId.value = null
  queuedEditedRowId.value = null
}

function resetEditedRow(): void {
  editContext++
  clearEditedRow()
}

async function remove(transaction: Transaction): Promise<void> {
  if (removing.value || restoring.value || showingPreviousQuery.value) return
  const origin = document.activeElement
  const queryKey = lastHydratedKey.value
  if (!(await confirm({ title: '删除交易', message: `确认删除「${transaction.description}」？`, danger: true }))) return
  if (disposed || removing.value || restoring.value) return
  removing.value = true
  let deleted: Transaction
  try {
    deleted = await transactionsApi.delete(transaction.id, transaction.version)
  } catch (error) {
    showError(error)
    return
  } finally {
    removing.value = false
  }
  if (disposed) return
  undoOrigin = origin
  undoTarget.value = deleted
  showMutationNotice(`已删除「${transaction.description}」。5 秒内可撤销。`, 5000)
  await refreshMutation(transaction.id, 'remove', queryKey)
}

async function restoreDeleted(transaction: Transaction): Promise<void> {
  if (!ledger.canEdit.value || restoring.value || showingPreviousQuery.value || !transaction.deletedAt) return
  if (!(await confirm({ title: '恢复账单', message: `恢复「${transaction.description}」${formatMoney(transaction.amount)} 到「${ledger.state.activeLedger?.name}」？` })) || disposed) return
  restoring.value = true
  try {
    await transactionsApi.restore(transaction.id, transaction.version)
    if (disposed) return
    dismissUndo()
    showMutationNotice(`已恢复「${transaction.description}」。`, 3000)
    if (page.number > 0 && page.content.length === 1) await navigatePage(page.number - 1)
    else await loadTransactions(requestedPage.value, true)
  } catch (error) {
    showError(error)
  } finally {
    restoring.value = false
  }
}

async function undoDelete(): Promise<void> {
  const target = undoTarget.value
  if (!target || restoring.value || removing.value) return
  const queryKey = lastHydratedKey.value
  window.clearTimeout(mutationTimer)
  restoring.value = true
  try {
    await transactionsApi.restore(target.id, target.version)
    if (disposed) return
    showMutationNotice(`已恢复「${target.description}」。`, 3000)
    await refreshMutation(target.id, 'restore', queryKey)
    restoring.value = false
    await nextTick()
    dismissUndo(target.id)
  } catch (error) {
    dismissUndo()
    mutationNotice.value = ''
    showError(error)
  } finally {
    restoring.value = false
  }
}

function showMutationNotice(text: string, duration: number): void {
  window.clearTimeout(mutationTimer)
  mutationNotice.value = text
  mutationTimer = window.setTimeout(() => {
    dismissUndo()
    mutationNotice.value = ''
  }, duration)
}

function dismissUndo(restoredId?: number): void {
  if (undoButton.value && document.activeElement === undoButton.value) {
    const restoredAction = restoredId == null ? null : resultsList.value?.querySelector<HTMLElement>(`[data-transaction-id="${restoredId}"] button:not(:disabled)`)
    const destination = restoredAction || resultsHeading.value
    destination?.focus({ preventScroll: true })
  }
  undoTarget.value = null
  undoOrigin = null
}

async function refreshMutation(id: number, kind: 'remove' | 'restore', queryKey: string): Promise<void> {
  const motion = { id, kind, queryKey }
  rowMotion.value = motion
  await nextTick()
  if (!disposed) await loadTransactions(requestedPage.value, true)
  await nextTick()
  if (rowMotion.value === motion) rowMotion.value = null
}

async function exportCsv(): Promise<void> {
  if (exporting.value) return
  exporting.value = true
  try {
    const blob = await transactionsApi.export(appliedFilters.value)
    downloadBlob(blob, 'transactions.csv')
  } catch (error) {
    showError(error)
  } finally {
    exporting.value = false
  }
}

function openImportModal(): void {
  importOpen.value = true
}

async function onImported(): Promise<void> {
  await Promise.all([loadFilterData(), navigatePage(0)])
}

async function onRecurringGenerated(): Promise<void> {
  await Promise.all([
    loadAccounts().catch((error: unknown) => {
      showError(error, '账户数据刷新失败，请稍后重试')
    }),
    navigatePage(0)
  ])
}
</script>

<style scoped>
.transactions-view :deep(.page-header) { margin-bottom: 14px; align-items: center; flex-direction: row; flex-wrap: wrap; gap: 8px; }
.transactions-view :deep(.page-actions) { width: auto; gap: 6px; }
.transactions-view :deep(.page-actions .button) { white-space: nowrap; flex: none; min-height: 42px; }
.transactions-stack { gap: 12px; }
.quick-search { display: flex; align-items: center; gap: 8px; }
.quick-search .button { white-space: nowrap; flex: none; min-height: 44px; }
.quick-periods { display: flex; gap: 4px; flex-wrap: wrap; align-items: center; }
.quick-periods button { min-height: 40px; padding: 0 12px; border: none; background: none; color: var(--color-muted); font-size: 14px; font-weight: 600; border-radius: var(--radius-control); }
.quick-periods [aria-pressed=true] { background: var(--color-surface); color: var(--color-primary-text); box-shadow: inset 0 0 0 1px var(--color-border); }
.quick-periods button:hover { color: var(--color-primary-text); }
.filter-accordion { min-width: 0; grid-template-columns: minmax(0, 1fr); gap: 6px; }
.filter-actions { grid-column: 1 / -1; justify-content: flex-end; flex-wrap: wrap; }
.filter-actions .button { white-space: nowrap; }
.filter-bar { grid-template-columns: repeat(auto-fit, minmax(min(100%, 168px), 1fr)); }
.flow-toolbar { flex-wrap: wrap; }
.result-totals { display: flex; flex-wrap: wrap; gap: 3px 14px; align-items: baseline; margin-right: auto; font-size: 14px; font-variant-numeric: tabular-nums; }
.refresh-notice { display: flex; align-items: center; justify-content: space-between; gap: 12px; color: var(--color-danger-text); }
.refresh-status { margin: 0; color: var(--color-muted); font-size: 14px; }
.flow-context { min-width: 0; }
.flow-summary { margin: 2px 0 0; color: var(--color-muted); font-size: 14px; line-height: 20px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.results-list :deep(.flow-list:not(:empty)) + .empty-state { display: none; }
.empty-state .button { display: flex; margin: 16px auto 0; }
.filter-count { padding: 2px 5px; border-radius: 5px; background: var(--color-primary-soft); color: var(--color-primary-text); font-size: 12px; white-space: nowrap; }
.filter-toggle, .flow-toolbar h2 { scroll-margin-top: 84px; }
.transaction-skeleton { display: grid; gap: 12px; }
.transaction-skeleton-row { display: grid; grid-template-columns: 40px minmax(0, 1fr) 62px; align-items: center; gap: 14px; padding: 20px 14px; background: var(--color-surface); border-radius: var(--radius-md); }
.edit-fields { grid-column: 1 / -1; min-width: 0; border: 0; padding: 0; margin: 0; }
/* 搜索输入框容器 */
.search-input-wrapper {
  position: relative;
  min-width: 0;
  width: 100%;
}

.search-input-field {
  width: 100%;
  padding-left: 38px;
  padding-right: 38px;
}

.filter-select-control {
  position: relative;
}

.filter-select-control.has-value .select {
  padding-right: 68px;
}

.filter-clear-btn {
  position: absolute;
  top: 50%;
  right: 32px;
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--color-muted);
  transform: translateY(-50%);
}

.filter-clear-btn:hover {
  background: var(--color-surface-soft);
  color: var(--color-text);
}

.filter-clear-btn:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 1px;
}

.filter-clear-btn svg {
  width: 15px;
  height: 15px;
}

.search-icon {
  position: absolute;
  left: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--color-muted);
  pointer-events: none;
}

.clear-search-btn {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  padding: 6px;
  border: none;
  background: transparent;
  color: var(--color-muted);
  cursor: pointer;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.15s ease, color 0.15s ease;
}

.clear-search-btn:hover {
  background: var(--color-surface-soft);
  color: var(--color-text);
}

.search-label, .mutation-announcement {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}

.transaction-notice {
  position: fixed;
  z-index: 45;
  right: var(--space-lg);
  bottom: calc(var(--space-lg) + env(safe-area-inset-bottom));
  display: flex;
  align-items: center;
  gap: var(--space-md);
  width: max-content;
  max-width: min(400px, calc(100vw - 32px));
  padding: 8px 10px 8px 16px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  color: var(--color-text);
  background: var(--color-surface);
  box-shadow: var(--shadow-card);
  font-size: 14px;
  overflow-wrap: anywhere;
  --notice-duration: 110ms;
}

.transaction-notice-copy { display: grid; gap: 4px; }
.transaction-notice .button { flex: none; min-height: 44px; }
.transaction-notice .button[aria-disabled='true'] { cursor: wait; opacity: .6; }
.mutation-notice-enter-active, .mutation-notice-leave-active { transition: opacity var(--notice-duration) ease-out, transform var(--notice-duration) ease-out; }
.mutation-notice-leave-active { pointer-events: none; }
.mutation-notice-enter-from, .mutation-notice-leave-to { opacity: 0; transform: translateY(6px); }

@media (max-width: 820px) {
  .transaction-notice {
    inset-inline: var(--space-md);
    bottom: calc(max(var(--mobile-tabbar-height, 60px), var(--keyboard-inset, 0px)) + var(--space-sm) + env(safe-area-inset-bottom));
    margin-inline: auto;
    --notice-duration: 160ms;
  }
}

@media (prefers-reduced-motion: reduce) {
  .mutation-notice-enter-active, .mutation-notice-leave-active { transition: none; }
  .mutation-notice-enter-from, .mutation-notice-leave-to { transform: none; }
}

.flow-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-md);
}

@media (max-width: 820px) {
  .transactions-view :deep(.page-header > div:first-child) { position: absolute; clip-path: inset(50%); width: 1px; height: 1px; overflow: hidden; }
  .transactions-view :deep(.page-actions:has(.import-export-btn)) { width: 100%; flex-wrap: wrap; }
  .transactions-view :deep(.page-actions .button) { font-size: 13px; padding-inline: 5px; min-height: 44px; flex: 1 0 auto; }
  .transactions-view :deep(.page-actions svg), .filter-toggle svg { display: none; }
  .transactions-view :deep(.page-header) { margin-bottom: 4px; }
  .transactions-view { margin-top: -8px; }
  .quick-search { gap: 5px; }
  .quick-search .button { min-width: 60px; padding-inline: 10px; gap: 4px; }
  .quick-search .button::after, .transactions-view :deep(.page-actions .button::after) { content: none; }
  .quick-periods button { padding-inline: 8px; font-size: 13px; min-height: 44px; }
  .flow-toolbar { gap: 6px; }
  .flow-toolbar h2 { position: absolute; clip-path: inset(50%); width: 1px; height: 1px; overflow: hidden; }
  .flow-toolbar .button { padding-inline: 4px; }
  .flow-summary { font-size: 13px; }
  .result-totals { gap: 3px 8px; font-size: 13px; }
  .transactions-stack { gap: 4px; }
  .filter-accordion { gap: 3px; }
  .filter-bar { grid-template-columns: repeat(2, minmax(0, 1fr)); padding: 12px; gap: 10px; }
  .filter-bar .input, .filter-bar .select { padding-inline: 6px; min-width: 0; }
  .filter-bar .filter-select-control.has-value .select { padding-right: 60px; }
  .filter-bar .form-field { min-width: 0; }
  .filter-bar .form-field:has(input[type=date]) { grid-column: 1 / -1; }
  .search-input-field { font-size: 16px; padding-left: 32px; padding-right: 42px; }
  .search-input-field:placeholder-shown { padding-right: 6px; text-overflow: ellipsis; }
  .pagination { gap: 6px; justify-content: space-between; font-size: 13px; text-align: center; }
  .pagination .button { min-height: 44px; padding-inline: 9px; white-space: nowrap; }
  .clear-search-btn { right: 0; width: 44px; height: 44px; }

  .filter-clear-btn {
    width: 40px;
    height: 40px;
  }
}
@media (max-width: 360px) {
  .transactions-view :deep(.cat-icon) { display: none; }
  .quick-search .button { font-size: 13px; min-width: 54px; padding-inline: 8px; }
}
</style>
