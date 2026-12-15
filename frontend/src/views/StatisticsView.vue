<template>
  <div class="statistics-view">
    <PageHeader title="统计分析">
      <template v-if="aiEnabled" #actions>
        <RouterLink class="button secondary compact" :to="{ name: 'analysis' }"><MessagesSquare /> AI 分析</RouterLink>
      </template>
    </PageHeader>

    <MessageBanner :message="message.text" :type="message.type" @dismissed="clear" />

    <section class="section-stack">
      <div ref="periodTabsRef" class="pill-tabs period-tabs t-tabs" role="tablist" aria-label="统计周期">
        <span class="t-tabs-pill" aria-hidden="true"></span>
        <button
          v-for="item in periods"
          :key="item.value"
          class="t-tab"
          type="button"
          role="tab"
          :id="`period-tab-${item.value}`"
          aria-controls="statistics-period-panel"
          :tabindex="selectedTab === item.value ? 0 : -1"
          :aria-selected="selectedTab === item.value"
          @click="selectPeriod(item.value)"
          @keydown="handlePeriodTabKeydown"
        >
          {{ item.label }}
        </button>
      </div>

      <div id="statistics-period-panel" role="tabpanel" aria-labelledby="statistics-summary-context">
        <form v-if="selectedTab === 'custom'" class="custom-range" @submit.prevent="applyRange">
          <label class="form-field">开始日期<input v-model="rangeStart" class="input" type="date" required /></label>
          <label class="form-field">结束日期<input v-model="rangeEnd" class="input" type="date" required /></label>
          <button class="button" type="submit" :disabled="!!rangeError">应用日期</button>
          <p v-if="rangeError" class="range-error" role="alert">{{ rangeError }}</p>
        </form>
        <StatisticsStatus
          class="summary-status"
          context-id="statistics-summary-context"
          :context="`${periodLabel(displayedSummary?.period ?? period)}汇总`"
          :loading="summaryLoading && !!summary"
          :error="summaryError"
          retry-label="重试汇总"
          @retry="loadSummary"
        />
        <p v-if="summary?.periodStart" class="period-dates">
          <span>本期 {{ summary.periodStart }} 至 {{ summary.periodEnd }}</span>
          <span v-if="summary.previousStart">上期 {{ summary.previousStart }} 至 {{ summary.previousEnd }}</span>
        </p>
        <div class="grid cols-4">
          <div class="card stat-card">
            <span class="stat-label">收入</span>
            <SkeletonBlock v-if="summaryLoading && !summary" style="height: 32px; width: 85%" />
            <StatisticsNumber v-else-if="summary" class="stat-value positive" :value="formatMoney(summary.totalIncome)" />
            <span v-else class="stat-value">—</span>
            <StatDelta v-if="summary" :current="summary.totalIncome" :pct="summary.incomeChangePct" />
          </div>
          <div class="card stat-card">
            <span class="stat-label">支出</span>
            <SkeletonBlock v-if="summaryLoading && !summary" style="height: 32px; width: 85%" />
            <StatisticsNumber v-else-if="summary" class="stat-value negative" :value="formatMoney(summary.totalExpense)" />
            <span v-else class="stat-value">—</span>
            <StatDelta v-if="summary" :current="summary.totalExpense" :pct="summary.expenseChangePct" invert />
          </div>
          <div class="card stat-card">
            <span class="stat-label">结余</span>
            <SkeletonBlock v-if="summaryLoading && !summary" style="height: 32px; width: 85%" />
            <StatisticsNumber v-else-if="summary" class="stat-value" :class="balanceClass" :value="formatMoney(summary.balance)" />
            <span v-else class="stat-value">—</span>
            <StatDelta v-if="summary" :current="summary.balance" :previous-balance="toNumber(summary.prevTotalIncome) - toNumber(summary.prevTotalExpense)" />
          </div>
          <div class="card stat-card">
            <span class="stat-label">收支笔数</span>
            <SkeletonBlock v-if="summaryLoading && !summary" style="height: 32px; width: 60%" />
            <StatisticsNumber v-else-if="summary" class="stat-value" :value="summary.transactionCount" />
            <span v-else class="stat-value">—</span>
            <RouterLink v-if="summary?.periodStart" class="stat-link" :to="{ name: 'transactions', query: { startDate: summary.periodStart, endDate: summary.periodEnd, cashFlowOnly: '1' } }">查看收支明细 <ChevronRight :size="14" /></RouterLink>
          </div>
        </div>
      </div>

      <div class="grid cols-2 chart-grid">
        <section class="panel">
          <div class="panel-header">
            <h2 class="panel-title">分类构成</h2>
            <div ref="categoryTabsRef" class="pill-tabs category-toggle t-tabs" role="tablist" aria-label="分类统计收支类型">
              <span class="t-tabs-pill" aria-hidden="true"></span>
              <button
                v-for="t in categoryTypes"
                :key="t.value"
                type="button"
                role="tab"
                class="t-tab"
                :id="`category-tab-${t.value.toLowerCase()}`"
                aria-controls="category-chart-panel"
                :tabindex="categoryType === t.value ? 0 : -1"
                :aria-selected="categoryType === t.value"
                @click="selectCategoryType(t.value)"
                @keydown="handleCategoryTabKeydown"
              >
                {{ t.label }}
              </button>
            </div>
          </div>
          <div id="category-chart-panel" role="tabpanel" aria-labelledby="statistics-category-context" @keydown.esc="clearCategorySelection">
            <StatisticsStatus
              context-id="statistics-category-context"
              :context="categoryContext"
              :loading="categoryLoading && !!displayedCategory"
              :error="categoryError"
              retry-label="重试分类"
              @retry="loadCategory"
            />
            <div v-if="categoryLoading && !displayedCategory" class="chart-state chart-skeleton" role="status" aria-label="正在加载分类统计"><SkeletonBlock style="height: 220px; width: 100%" /></div>
            <template v-else-if="categoryStats.length">
              <RouterLink v-if="categoryLink" class="category-link" :to="categoryLink">
                <span>{{ selectedCategory ? '已选' : '占比最高' }} · {{ categoryLabel(focusedCategory) }} {{ formatPercent(focusedCategory.percentage) }}%</span>
                <span>查看 {{ focusedCategory.transactionCount }} 笔 <ChevronRight :size="14" /></span>
              </RouterLink>
              <div class="chart-box">
                <DoughnutChart
                  :label="categoryChartLabel"
                  :series="categorySeries"
                  :active-index="activeCategoryIndex"
                  @preview="previewCategorySlice"
                  @activate="selectCategorySlice"
                />
              </div>
              <div class="table-wrap category-table-wrap">
                <table class="data-table">
                  <thead>
                    <tr>
                      <th>分类</th>
                      <th>金额</th>
                      <th>占比</th>
                      <th>笔数</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr
                      v-for="(item, index) in categoryStats"
                      :key="item.categoryId"
                      class="category-row"
                      :class="{ 'is-chart-active': activeCategory === item.categoryId }"
                      @pointerenter="previewCategoryRow($event, item.categoryId)"
                      @pointerleave="previewCategoryRow($event, null)"
                      @click="toggleCategorySelection(item.categoryId, $event.detail > 0)"
                    >
                      <td data-label="分类">
                        <button
                          type="button"
                          class="category-row-button"
                          :aria-pressed="selectedCategory === item.categoryId"
                          @focus="previewCategoryFocus($event, item.categoryId)"
                          @blur="endCategoryFocus"
                        >
                          <span class="category-dot" :style="{ backgroundColor: seriesColor(index) }" aria-hidden="true" />
                          {{ categoryLabel(item) }}
                        </button>
                      </td>
                      <td data-label="金额" class="num">{{ formatMoney(item.amount) }}</td>
                      <td data-label="占比" class="num">{{ formatPercent(item.percentage) }}%</td>
                      <td data-label="笔数">{{ item.transactionCount }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </template>
            <div v-else-if="displayedCategory" class="empty-state chart-state">
              暂无分类统计
              <RouterLink class="empty-action" :to="{ name: 'dashboard' }">去记一笔</RouterLink>
            </div>
          </div>
        </section>

        <section class="panel">
          <div class="panel-header statistics-panel-heading">
            <h2 class="panel-title">{{ trendTitle }}</h2>
            <StatisticsStatus
              class="heading-status"
              :loading="trendLoading && !!displayedTrend"
              :error="trendError"
              retry-label="重试趋势"
              @retry="loadTrend"
            />
          </div>
          <div v-if="trendLoading && !displayedTrend" class="chart-state chart-skeleton" role="status" aria-label="正在加载趋势"><SkeletonBlock style="height: 220px; width: 100%" /></div>
          <div v-else-if="trendData.length" class="chart-box">
            <canvas ref="trendCanvas" role="img" :aria-label="trendChartLabel" />
          </div>
          <div v-else-if="displayedTrend" class="empty-state chart-state">
            暂无趋势数据
            <RouterLink class="empty-action" :to="{ name: 'dashboard' }">去记一笔</RouterLink>
          </div>
        </section>
      </div>

      <section class="panel top-expenses-section">
        <div class="panel-header statistics-panel-heading">
          <h2 class="panel-title">{{ periodLabel(displayedExpenses?.period ?? period) }}大额支出</h2>
          <StatisticsStatus
            class="heading-status"
            :loading="expensesLoading && !!displayedExpenses"
            :error="expensesError"
            retry-label="重试大额支出"
            @retry="loadExpenses"
          />
        </div>
        <div v-if="expensesLoading && !displayedExpenses" class="expense-skeleton" role="status" aria-label="正在加载大额支出"><SkeletonBlock v-for="row in 3" :key="row" style="height: 48px; width: 100%" /></div>
        <div v-else-if="displayedExpenses && !topExpenses.length" class="empty-state coins">暂无支出记录</div>
        <ol v-else-if="topExpenses.length" class="rank-list">
          <li v-for="(t, i) in topExpenses" :key="t.id" class="rank-item">
            <span class="rank-num" :class="'rank-' + (i + 1)">#{{ i + 1 }}</span>
            <div class="rank-main">
              <button type="button" class="rank-desc" @click="detail = t">{{ t.description }}</button>
              <span class="rank-sub">
                {{ categoryName(t) }}
                <template v-if="t.parsedMerchant"> · {{ t.parsedMerchant }}</template>
                · {{ formatDate(t.transactionDate) }}
              </span>
            </div>
            <span class="rank-amount">{{ formatSignedMoney(t.amount, t.type) }}</span>
          </li>
        </ol>
      </section>
    </section>
    <TransactionDetail v-model="detail" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { ChevronRight, MessagesSquare } from 'lucide-vue-next'
import {
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  Legend,
  LinearScale,
  LineController,
  LineElement,
  PointElement,
  Tooltip
} from 'chart.js'
import { statisticsApi, transactionsApi, type StatisticsRange } from '@/api'
import TransactionDetail from '@/components/TransactionDetail.vue'
import DoughnutChart from '@/components/DoughnutChart.vue'
import SkeletonBlock from '@/components/SkeletonBlock.vue'
import { useDataRefresh } from '@/composables/useDataRefresh'
import { useDoughnutSelection } from '@/composables/useDoughnutSelection'
import MessageBanner from '@/components/MessageBanner.vue'
import PageHeader from '@/components/PageHeader.vue'
import StatDelta from '@/components/StatDelta.vue'
import StatisticsNumber from '@/components/StatisticsNumber.vue'
import StatisticsStatus from '@/components/StatisticsStatus.vue'
import { useMessage } from '@/composables/useMessage'
import type { CategoryStatistic, StatisticsSummary, Transaction, TrendData } from '@/types'
import { baseChartOptions, currencyTooltip, seriesColor } from '@/utils/chartTheme'
import { formatDate, formatMoney, formatPercent, formatSignedMoney, today, toNumber } from '@/utils/format'
import { useSlidingTabs } from '@/utils/slidingTabs'

Chart.register(
  BarController,
  BarElement,
  CategoryScale,
  Legend,
  LinearScale,
  LineController,
  LineElement,
  PointElement,
  Tooltip
)

const periods = [
  { value: 'current_month', label: '本月' },
  { value: 'last_month', label: '上月' },
  { value: 'last_3_months', label: '近 3 月' },
  { value: 'last_6_months', label: '近 6 月' },
  { value: 'current_year', label: '今年' },
  { value: 'custom', label: '自定义' }
] as const

const categoryTypes = [
  { value: 'EXPENSE', label: '支出' },
  { value: 'INCOME', label: '收入' }
] as const

type PeriodTab = typeof periods[number]['value']
type StatisticsPeriod = Exclude<PeriodTab, 'custom'> | StatisticsRange
type CategoryType = typeof categoryTypes[number]['value']

const period = shallowRef<StatisticsPeriod>('current_month')
const selectedTab = ref<PeriodTab>('current_month')
const rangeEnd = ref(today())
const rangeStart = ref(`${rangeEnd.value.slice(0, 7)}-01`)
const rangeError = computed(() => {
  if (!rangeStart.value || !rangeEnd.value) return '请选择起止日期'
  if (rangeStart.value > rangeEnd.value) return '开始日期不能晚于结束日期'
  if (Date.parse(rangeEnd.value) - Date.parse(rangeStart.value) >= 366 * 86400000) return '自定义统计最多支持 366 天'
  return ''
})
const aiEnabled = ref(false)
const detail = ref<Transaction | null>(null)
onMounted(async () => {
  try { aiEnabled.value = (await transactionsApi.capabilities()).textParsingEnabled !== false }
  catch { aiEnabled.value = false }
})
const categoryType = ref<CategoryType>('EXPENSE')
const summaryLoading = ref(false)
const categoryLoading = ref(false)
const trendLoading = ref(false)
const expensesLoading = ref(false)
const summaryError = ref('')
const categoryError = ref('')
const trendError = ref('')
const expensesError = ref('')
const displayedSummary = shallowRef<{ period: StatisticsPeriod; data: StatisticsSummary } | null>(null)
const displayedCategory = shallowRef<{ period: StatisticsPeriod; type: CategoryType; data: CategoryStatistic[] } | null>(null)
const displayedTrend = shallowRef<{ config: ReturnType<typeof trendConfig>; data: TrendData[] } | null>(null)
const displayedExpenses = shallowRef<{ period: StatisticsPeriod; data: Transaction[] } | null>(null)
const summary = computed(() => displayedSummary.value?.data)
const categoryStats = computed(() => displayedCategory.value?.data ?? [])
const categorySeries = computed(() => categoryStats.value.map(item => ({
  label: categoryLabel(item), value: toNumber(item.amount), displayValue: formatMoney(item.amount)
})))
const trendData = computed(() => displayedTrend.value?.data ?? [])
const topExpenses = computed(() => displayedExpenses.value?.data ?? [])
const trendCanvas = ref<HTMLCanvasElement | null>(null)
// Chart 实例是重型外部对象，深响应式代理无意义且拖慢销毁/重建，用 shallowRef 存
const trendChart = shallowRef<Chart | null>(null)
const { message, clear } = useMessage()
const {
  active: activeCategory,
  selected: selectedCategory,
  previewPointer: previewCategoryPointer,
  previewRow: previewCategoryRow,
  previewFocus: previewCategoryFocus,
  endFocus: endCategoryFocus,
  toggle: toggleCategorySelection,
  clear: clearCategorySelection,
  keep: keepCategorySelection
} = useDoughnutSelection()
const activeCategoryIndex = computed(() => {
  if (activeCategory.value === null) return null
  const index = categoryStats.value.findIndex(item => item.categoryId === activeCategory.value)
  return index < 0 ? null : index
})
const { tabsRef: periodTabsRef, syncTabs: syncPeriodTabs, handleTabKeydown: handlePeriodTabKeydown } = useSlidingTabs(index => {
  const target = periods[index]
  if (target) selectPeriod(target.value)
})
void periodTabsRef
const { tabsRef: categoryTabsRef, syncTabs: syncCategoryTabs, handleTabKeydown: handleCategoryTabKeydown } = useSlidingTabs(index => {
  const target = categoryTypes[index]
  if (target) selectCategoryType(target.value)
})
void categoryTabsRef

// 竞态守卫：快速切换周期/类型时，仅最后一次发起的请求允许落值
let summarySeq = 0
let categorySeq = 0
let trendSeq = 0
let expensesSeq = 0
let trendChartType: 'bar' | 'line' | null = null

const balanceClass = computed(() => (toNumber(summary.value?.balance) >= 0 ? 'positive' : 'negative'))
const categoryContext = computed(() => {
  const actualPeriod = displayedCategory.value?.period ?? period.value
  const actualType = displayedCategory.value?.type ?? categoryType.value
  return `${periodLabel(actualPeriod)} · ${actualType === 'INCOME' ? '收入' : '支出'}分类`
})
const categoryChartLabel = computed(() => {
  const details = categoryStats.value.map(item => (
    `${categoryLabel(item)} ${formatMoney(item.amount)}，占比 ${formatPercent(item.percentage)}%，${item.transactionCount} 笔`
  ))
  return `${categoryContext.value}构成。${details.join('；')}`
})
const trendTitle = computed(() => (displayedTrend.value?.config ?? trendConfig(period.value)).title)
const trendChartLabel = computed(() => {
  const details = trendData.value.map(item => (
    `${item.month}：收入 ${formatMoney(item.income)}，支出 ${formatMoney(item.expense)}，结余 ${formatMoney(item.balance)}`
  ))
  return `${trendTitle.value}。${details.join('；')}`
})

function periodLabel(value: StatisticsPeriod): string {
  if (typeof value !== 'string') return `${value.startDate} 至 ${value.endDate} `
  return periods.find(item => item.value === value)?.label ?? value
}

function trendConfig(value: StatisticsPeriod) {
  if (typeof value !== 'string') {
    const daily = Date.parse(value.endDate) - Date.parse(value.startDate) < 60 * 86400000
    return { daily, months: value, title: `${periodLabel(value)}${daily ? '每日' : '每月'}趋势` }
  }
  switch (value) {
    case 'current_month':
      return { daily: true, months: 0, title: '本月每日趋势' }
    case 'last_month':
      return { daily: true, months: 0, title: '上月每日趋势' }
    case 'last_3_months':
      return { daily: false, months: 3, title: '近 3 月趋势' }
    case 'last_6_months':
      return { daily: false, months: 6, title: '近 6 月趋势' }
    case 'current_year':
      return { daily: false, months: Number(today().slice(5, 7)), title: '今年趋势' }
  }
}

const focusedCategory = computed(() => categoryStats.value.find(item => item.categoryId === selectedCategory.value) || categoryStats.value[0])
const categoryLink = computed(() => {
  const category = displayedCategory.value
  const range = summary.value
  if (!category || category.period !== displayedSummary.value?.period || !range?.periodStart || !focusedCategory.value?.categoryId) return null
  return { name: 'transactions', query: {
    categoryId: String(focusedCategory.value.categoryId), type: category.type,
    startDate: range.periodStart, endDate: range.periodEnd
  } }
})

useDataRefresh(loadAll)
watch(displayedCategory, (next, previous) => {
  if (next?.type !== previous?.type || next?.period !== previous?.period) clearCategorySelection()
  else keepCategorySelection(new Set(next?.data.map(item => item.categoryId)))
})
watch(displayedTrend, renderTrendChart, { flush: 'post' })
onActivated(() => {
  syncPeriodTabs(false)
  syncCategoryTabs(false)
  void nextTick(() => trendChart.value?.resize())
})
onBeforeUnmount(() => {
  summarySeq++
  categorySeq++
  trendSeq++
  expensesSeq++
  trendChart.value?.destroy()
})

function previewCategorySlice(index: number | null): void {
  previewCategoryPointer(index === null ? null : categoryStats.value[index]?.categoryId ?? null)
}

function selectCategorySlice(index: number | null): void {
  toggleCategorySelection(index === null ? null : categoryStats.value[index]?.categoryId ?? null)
}

function selectPeriod(value: PeriodTab): void {
  if (selectedTab.value === value) return
  selectedTab.value = value
  syncPeriodTabs()
  if (value === 'custom') return
  period.value = value
  void loadAll()
}

function applyRange(): void {
  if (rangeError.value) return
  period.value = { startDate: rangeStart.value, endDate: rangeEnd.value }
  void loadAll()
}

function selectCategoryType(value: CategoryType): void {
  if (categoryType.value === value) return
  categoryType.value = value
  syncCategoryTabs()
  void loadCategory()
}

async function loadAll(): Promise<void> {
  clear()
  await Promise.allSettled([loadSummary(), loadCategory(), loadTrend(), loadExpenses()])
}

async function loadSummary(): Promise<void> {
  const sequence = ++summarySeq
  const requestedPeriod = period.value
  summaryLoading.value = true
  summaryError.value = ''
  try {
    const data = await statisticsApi.summary(requestedPeriod)
    if (sequence === summarySeq) displayedSummary.value = { period: requestedPeriod, data }
  } catch {
    if (sequence === summarySeq) summaryError.value = displayedSummary.value ? '汇总更新失败' : '收支汇总加载失败'
  } finally {
    if (sequence === summarySeq) summaryLoading.value = false
  }
}

async function loadCategory(): Promise<void> {
  const sequence = ++categorySeq
  const requestedPeriod = period.value
  const requestedType = categoryType.value
  categoryLoading.value = true
  categoryError.value = ''
  try {
    const data = await statisticsApi.byCategory(requestedPeriod, requestedType)
    if (sequence === categorySeq) displayedCategory.value = { period: requestedPeriod, type: requestedType, data }
  } catch {
    if (sequence === categorySeq) categoryError.value = displayedCategory.value ? '分类更新失败' : '分类统计加载失败'
  } finally {
    if (sequence === categorySeq) categoryLoading.value = false
  }
}

async function loadTrend(): Promise<void> {
  const sequence = ++trendSeq
  const requestedPeriod = period.value
  const config = trendConfig(requestedPeriod)
  trendLoading.value = true
  trendError.value = ''
  try {
    const data = await (config.daily ? statisticsApi.dailyTrend(requestedPeriod) : statisticsApi.trend(config.months))
    if (sequence === trendSeq) displayedTrend.value = { config, data }
  } catch {
    if (sequence === trendSeq) trendError.value = displayedTrend.value ? '趋势更新失败' : '收支趋势加载失败'
  } finally {
    if (sequence === trendSeq) trendLoading.value = false
  }
}

async function loadExpenses(): Promise<void> {
  const sequence = ++expensesSeq
  const requestedPeriod = period.value
  expensesLoading.value = true
  expensesError.value = ''
  try {
    const data = await statisticsApi.topExpenses(requestedPeriod)
    if (sequence === expensesSeq) displayedExpenses.value = { period: requestedPeriod, data }
  } catch {
    if (sequence === expensesSeq) expensesError.value = displayedExpenses.value ? '大额支出更新失败' : '大额支出加载失败'
  } finally {
    if (sequence === expensesSeq) expensesLoading.value = false
  }
}

function renderTrendChart(): void {
  if (!trendData.value.length) {
    trendChart.value?.destroy()
    trendChart.value = null
    trendChartType = null
    return
  }
  if (!trendCanvas.value) return
  const daily = displayedTrend.value?.config.daily
  const nextType = daily ? 'bar' : 'line'
  if (trendChart.value && trendChartType === nextType && trendChart.value.canvas === trendCanvas.value) {
    trendChart.value.data.labels = trendData.value.map(item => daily ? formatDayLabel(item.month) : item.month)
    const values = [trendData.value.map(item => toNumber(item.income)), trendData.value.map(item => toNumber(item.expense)), trendData.value.map(item => toNumber(item.balance))]
    trendChart.value.data.datasets.forEach((dataset, index) => { dataset.data = values[index] })
    trendChart.value.update('none')
    return
  }
  trendChart.value?.destroy()
  trendChartType = nextType
  const chartOptions = baseChartOptions()

  if (daily) {
    trendChart.value = new Chart(trendCanvas.value, {
      type: 'bar',
      data: {
        labels: trendData.value.map(item => formatDayLabel(item.month)),
        datasets: [
          { label: '收入', data: trendData.value.map(item => toNumber(item.income)), backgroundColor: 'rgba(47, 156, 99, 0.82)' },
          { label: '支出', data: trendData.value.map(item => toNumber(item.expense)), backgroundColor: 'rgba(235, 94, 40, 0.82)' }
        ]
      },
      options: {
        ...chartOptions,
        plugins: {
          ...chartOptions.plugins,
          tooltip: currencyTooltip<'bar'>()
        },
        scales: { y: { beginAtZero: true } }
      }
    })
    return
  }

  trendChart.value = new Chart(trendCanvas.value, {
    type: 'line',
    data: {
      labels: trendData.value.map(item => item.month),
      datasets: [
        {
          label: '收入',
          data: trendData.value.map(item => toNumber(item.income)),
          borderColor: '#2F9C63',
          backgroundColor: 'rgba(47, 156, 99, 0.12)',
          tension: 0.35
        },
        {
          label: '支出',
          data: trendData.value.map(item => toNumber(item.expense)),
          borderColor: '#EB5E28',
          backgroundColor: 'rgba(235, 94, 40, 0.1)',
          tension: 0.35
        },
        {
          label: '结余',
          data: trendData.value.map(item => toNumber(item.balance)),
          borderColor: '#F2A33C',
          backgroundColor: 'rgba(242, 163, 60, 0.08)',
          borderDash: [5, 4],
          tension: 0.35
        }
      ]
    },
    options: {
      ...chartOptions,
      plugins: {
        ...chartOptions.plugins,
        tooltip: currencyTooltip<'line'>()
      },
      scales: { y: { beginAtZero: true } }
    }
  })
}

function categoryLabel(item: CategoryStatistic): string {
  return item.parentCategoryName || item.categoryName || '未分类'
}

function formatDayLabel(day: string): string {
  const parts = day.split('-')
  if (parts.length < 3) return day
  return `${parseInt(parts[1], 10)}/${parseInt(parts[2], 10)}`
}

function categoryName(t: Transaction): string {
  return t.category || '未分类'
}
</script>

<style scoped>
.stats-status.summary-status, .stats-status.heading-status { padding-inline: 0; }
.statistics-view :deep(.page-header), .chart-grid .panel-header { flex-direction: row; align-items: center; flex-wrap: wrap; gap: 8px; }
.statistics-view :deep(.page-actions) { width: auto; }
.statistics-view :deep(.page-actions .button) { min-height: 44px; }
.statistics-panel-heading { flex-direction: row; align-items: center; flex-wrap: wrap; }
.heading-status { justify-content: flex-end; }
.chart-skeleton { padding: 20px; }
.expense-skeleton { display: grid; gap: 12px; padding: 20px; }
.top-expenses-section {
  margin-top: var(--space-md);
}

.rank-list {
  list-style: none;
  margin: 0;
  padding: 0 var(--space-lg) var(--space-md);
}

.rank-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  border-bottom: 1px solid var(--color-border-soft);
}

.rank-item:last-child {
  border-bottom: none;
}

.rank-num {
  flex: none;
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  font-family: var(--font-num);
  font-size: 13px;
  font-weight: 800;
  color: var(--color-muted);
  background: var(--color-surface-soft);
}

.rank-1 {
  color: #b8860b;
  background: rgba(184, 134, 11, 0.12);
}

.rank-2 {
  color: var(--color-muted);
  background: rgba(120, 106, 81, 0.12);
}

.rank-3 {
  color: #a0522d;
  background: rgba(160, 82, 45, 0.1);
}

.rank-main {
  flex: 1;
  min-width: 0;
}

.rank-desc {
  display: block;
  background: transparent;
  padding: 0;
  border: 0;
  color: inherit;
  max-width: 100%;
  text-align: left;
  font-weight: 700;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rank-sub {
  display: block;
  margin-top: 3px;
  color: var(--color-muted);
  font-size: 12px;
}

.rank-amount {
  flex: none;
  font-family: var(--font-num);
  font-size: 17px;
  font-weight: 700;
}

.chart-box {
  position: relative;
  min-width: 0;
  height: 320px;
  overflow: hidden;
  padding: var(--space-lg);
}

.chart-box canvas {
  max-width: 100%;
}

/* 面板内空/加载态：替代 320px 空白 chart-box 的占位 */
.chart-state {
  margin: var(--space-lg);
}

.empty-action {
  display: block;
  margin-top: 10px;
  color: var(--color-primary-text);
  font-weight: 750;
}

.empty-action:hover {
  color: var(--color-primary-hover);
}

.chart-grid {
  align-items: stretch;
  min-width: 0;
}

.chart-grid > .panel {
  min-width: 0;
}

.category-toggle {
  padding: 3px;
}

.category-toggle .t-tab {
  height: 44px;
  padding: 4px 14px;
  font-size: 13px;
}

.category-toggle .t-tabs-pill {
  top: 3px;
  height: 44px;
}

.category-table-wrap {
  overflow-x: auto;
  padding: 0 var(--space-lg) var(--space-lg);
}

.category-table-wrap .data-table {
  min-width: 0;
}

.category-table-wrap .data-table th,
.category-table-wrap .data-table td {
  padding: 10px 12px;
}

.category-table-wrap .data-table th {
  font-size: 12px;
}

.category-row {
  cursor: pointer;
  transition: background-color 140ms ease-out;
}

.category-row.is-chart-active {
  background-color: var(--color-primary-soft);
}

.category-row-button {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  padding: 0;
  border: 0;
  border-radius: 4px;
  background: none;
  text-align: left;
  color: inherit;
}

.category-row-button:focus-visible {
  outline: 2px solid var(--color-primary-text);
  outline-offset: 3px;
}

.category-dot {
  flex: 0 0 10px;
  height: 10px;
  border-radius: 50%;
}

@media (prefers-reduced-motion: reduce) {
  .category-row { transition: none; }
}

@media (max-width: 820px) {
  .period-tabs {
    display: grid;
    grid-template-columns: repeat(6, minmax(0, 1fr));
    width: 100%;
    min-width: 0;
    gap: 3px;
  }

  .period-tabs .t-tab {
    min-width: 0;
    padding-inline: 0;
    white-space: nowrap;
    font-size: 13px;
  }

  .chart-box {
    height: 260px;
    padding: 14px;
  }

  .category-table-wrap {
    padding: 0 14px 16px;
  }
}

.period-tabs .t-tab, .period-tabs .t-tabs-pill { height: 44px; }
.custom-range { display: flex; align-items: end; flex-wrap: wrap; gap: 12px; margin-bottom: 12px; }
.custom-range label { font-size: 13px; color: var(--color-muted); min-width: 0; }
.custom-range .input { min-height: 44px; min-width: 0; }
.custom-range .button { background: var(--color-primary-text); }
.range-error { color: var(--color-danger-text); margin: 0; align-self: center; font-size: 14px; }
@media (max-width: 600px) {
  .custom-range { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
  .custom-range .button, .range-error { grid-column: 1 / -1; }
  .custom-range .input { padding-inline: 6px; }
}
@media (min-width: 821px) {
  .period-tabs { width: fit-content; max-width: 100%; }
}
@media (max-width: 820px) {
  .statistics-view :deep(.page-header) { margin-bottom: 12px; }
  .section-stack { gap: 16px; }
  .category-toggle .t-tab { padding-inline: 10px; }
}
.period-dates { display: flex; flex-wrap: wrap; gap: 4px 20px; margin: 0 0 12px; color: var(--color-muted); font-size: 13px; }
.category-link, .stat-link, .category-link span { display: flex; align-items: center; gap: 3px; }
.stat-link, .category-link { color: var(--color-primary-text); font-size: 13px; font-weight: 600; min-height: 44px; }
.stat-link { margin-block: -11px; }
.category-link { justify-content: space-between; margin-inline: 16px; flex-wrap: wrap; }
.category-link span:first-child { color: var(--color-text); }
</style>
