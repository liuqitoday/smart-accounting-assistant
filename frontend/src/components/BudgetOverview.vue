<template>
  <section v-if="failed || budget?.total || (budget && ledger.canEdit.value) || notice" class="budget" aria-label="本月预算">
    <div v-if="failed" class="line" role="status">
      {{ budget?.total ? '预算更新失败，显示上次数据' : '预算暂时无法加载' }}
      <button type="button" class="button ghost compact" @click="load">重试</button>
    </div>
    <div v-if="budget" class="line">
      <strong v-if="budget.total">本月预算 <span class="num">{{ formatMoney(budget.total.amount) }}</span></strong>
      <span v-else-if="budget.hasPrevious">可沿用上月预算</span>
      <button v-if="ledger.canEdit.value" type="button" class="manage" @click="editing = true">
        <Target aria-hidden="true" />{{ budget.total ? '管理预算' : '设置本月预算' }}
      </button>
    </div>
    <template v-if="budget?.total">
      <RouterLink v-for="item in lines" :key="item.categoryId || 0" class="progress-link"
        :class="{ warning: item.percent >= 80, exhausted: item.percent >= 100 }"
        :to="transactions(item.categoryId)">
        <span class="line">
          <span>{{ item.name }} · 已用 {{ item.percent }}%</span>
          <strong>{{ balance(item) }} <ChevronRight aria-hidden="true" /></strong>
        </span>
        <span class="meter" aria-hidden="true"><span :style="{ width: `${Math.min(100, item.percent)}%` }" /></span>
        <span v-if="item.categoryId" class="details">{{ formatMoney(item.spent) }} / {{ formatMoney(item.amount) }}<template v-if="Number(item.pending)"> · 待发生 {{ formatMoney(item.pending) }}</template></span>
        <span v-else class="details">含今天剩 {{ budget.daysLeft }} 天 · 日均可用 {{ formatMoney(item.daily) }}</span>
      </RouterLink>
      <RouterLink v-if="Number(budget.total.pending)" class="pending" :to="transactions(undefined, true)">另有 {{ formatMoney(budget.total.pending) }} 待发生，未扣减预算 <ChevronRight aria-hidden="true" /></RouterLink>
      <button v-if="budget.categories.length" class="toggle" type="button" :aria-expanded="expanded" @click="expanded = !expanded">
        {{ expanded ? '收起分类预算' : `查看 ${budget.categories.length} 项分类预算` }}
        <span v-if="exhausted && !expanded" class="exhausted">{{ exhausted }} 项已用完或超支</span>
        <span v-else-if="alerts && !expanded" class="warning">{{ alerts }} 项已用 ≥80%</span>
        <ChevronDown aria-hidden="true" />
      </button>
    </template>
    <p v-if="notice" role="status">{{ notice }}</p>
    <BudgetEditor v-if="budget && editing" :initial="budget" @close="editing = false" @saved="saved" />
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { ChevronDown, ChevronRight, Target } from 'lucide-vue-next'
import { budgetsApi } from '@/api'
import { useLedgerStore } from '@/stores/ledger'
import { useDataRefresh } from '@/composables/useDataRefresh'
import { formatMoney } from '@/utils/format'
import { toTransactionQuery } from '@/utils/transactionQuery'
import type { BudgetProgress, MonthlyBudget } from '@/types'
import BudgetEditor from './BudgetEditor.vue'

const ledger = useLedgerStore()
const budget = ref<MonthlyBudget>()
const editing = ref(false)
const expanded = ref(false)
const failed = ref(false)
const notice = ref('')
let timer: ReturnType<typeof setTimeout>
let generation = 0
const alerts = computed(() => budget.value?.categories.filter(item => item.percent >= 80).length)
const exhausted = computed(() => budget.value?.categories.filter(item => item.percent >= 100).length)
const lines = computed(() => {
  const current = budget.value
  if (!current?.total) return []
  return [{ ...current.total, name: '全部支出', categoryId: undefined }, ...(expanded.value ? current.categories : [])]
})

function balance(item: BudgetProgress) {
  if (Number(item.remaining) < 0) return `超出 ${formatMoney(item.remaining.slice(1))}`
  if (item.percent === 100) return '预算已用完'
  return `${item.percent >= 80 ? '仅剩' : '剩余'} ${formatMoney(item.remaining)}`
}

function transactions(categoryId?: number, pending = false) {
  const current = budget.value!
  const tomorrow = new Date(`${current.today}T00:00:00Z`)
  tomorrow.setUTCDate(tomorrow.getUTCDate() + 1)
  return { name: 'transactions', query: toTransactionQuery({ type: 'EXPENSE', categoryId,
    startDate: pending ? tomorrow.toISOString().slice(0, 10) : `${current.month}-01`, endDate: pending ? current.endDate : current.today }) }
}

async function load() {
  const request = ++generation
  try {
    const data = await budgetsApi.get()
    if (request !== generation) return
    budget.value = data
    failed.value = false
  } catch {
    if (request === generation) failed.value = true
  }
}

function saved(message: string) {
  editing.value = false
  notice.value = message
  clearTimeout(timer)
  timer = setTimeout(() => { notice.value = '' }, 4000)
}

useDataRefresh(load)
onBeforeUnmount(() => clearTimeout(timer))
</script>

<style scoped>
.budget { border-top: 1px solid var(--color-border); margin-top: 18px; padding-top: 8px; font-size: 14px; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.line, .manage, .toggle, .pending, .line strong { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.line { justify-content: space-between; min-height: 26px; }
.line .num { font-size: 18px; }
.manage, .toggle, .pending { border: 0; padding: 0; min-height: 44px; background: transparent; color: var(--color-primary-text); font-weight: 650; }
svg { width: 16px; height: 16px; }
.toggle { justify-content: space-between; width: 100%; margin-bottom: -10px; }
.toggle[aria-expanded=true] svg { transform: rotate(180deg); }
.progress-link { display: grid; gap: 6px; padding: 6px 0; color: var(--color-text); }
.progress-link:hover .line, .manage:hover, .pending:hover { text-decoration: underline; }
.meter { height: 8px; border-radius: 4px; background: var(--color-border-soft); overflow: hidden; }
.meter span { display: block; height: 100%; border-radius: inherit; background: var(--color-success-text); }
.warning { color: var(--color-warning-text); }
.exhausted { color: var(--color-danger-text); }
.warning .meter span { background: currentColor; }
.details { color: var(--color-muted); font-size: 13px; }
.budget p { margin: 8px 0; color: var(--color-success-text); }
</style>
