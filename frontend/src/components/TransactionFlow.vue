<template>
  <TransitionGroup tag="div" class="flow-list" :css="false" @enter="enterMutation" @leave="leaveMutation">
    <section v-for="group in groups" :key="group.date" class="flow-group" :data-row-motion="group.items.length === 1 ? motionFor(group.items[0].id) : undefined">
      <header class="flow-day">
        <span>{{ group.label }}<span v-if="group.date > currentDate" class="pending-label"> · 待发生</span></span>
        <span v-if="group.expense || group.income" class="flow-day-sums">
          <small>{{ group.summary ? '当日匹配' : '本页小计' }}</small>
          <span v-if="group.expense > 0">支 {{ formatPlainMoney(group.expense) }}</span>
          <span v-if="group.income > 0" class="positive">收 {{ formatPlainMoney(group.income) }}</span>
        </span>
      </header>

      <TransitionGroup :css="false" @enter="enterMutation" @leave="leaveMutation">
        <article v-for="item in group.items" :key="item.id" class="flow-item" :data-transaction-id="item.id" :data-row-motion="motionFor(item.id)" :data-row-edited="item.id === editedRowId ? '' : undefined">
          <span class="cat-icon" :style="{ background: visual(item).bg }">{{ visual(item).icon }}</span>
          <div class="flow-main">
            <button class="flow-title" type="button" @click="$emit('detail', item)">{{ item.description }}</button>
            <div class="flow-sub">
              <span>{{ categoryText(item) }}</span>
              <span v-if="item.parsedMerchant">· {{ item.parsedMerchant }}</span>
              <span v-if="item.relatedUser">· 相关人员 {{ item.relatedUser }}</span>
              <span v-for="tag in item.tags || []" :key="tag.id" class="flow-mini-tag">
                <span class="tag-dot" :style="{ background: tag.color || '#95876F' }" />
                {{ tag.name }}
              </span>
            </div>
          </div>
          <div class="flow-side">
            <span class="flow-amount" :class="{ income: item.type === 'INCOME', transfer: item.type === 'TRANSFER' }">
              <template v-if="item.type === 'TRANSFER'">⇄ {{ formatPlainMoney(item.amount) }}</template>
              <template v-else>{{ formatSignedPlainMoney(item.amount, item.type) }}</template>
            </span>
            <button v-if="showActions && item.deletedAt" class="button secondary compact" type="button" :disabled="!canEdit" @click="$emit('restore', item)">恢复</button>
            <div v-else-if="showActions" class="flow-actions">
              <button v-if="item.type !== 'TRANSFER'" class="icon-button" type="button" aria-label="编辑" :disabled="!canEdit" @click="$emit('edit', item)">
                <Pencil />
              </button>
              <button class="icon-button" type="button" aria-label="删除" :disabled="!canEdit" @click="$emit('remove', item)">
                <Trash2 />
              </button>
            </div>
          </div>
        </article>
      </TransitionGroup>
    </section>
  </TransitionGroup>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Pencil, Trash2 } from 'lucide-vue-next'
import type { Transaction } from '@/types'
import { categoryVisual, type CategoryVisual } from '@/utils/categoryIcon'
import { formatPlainMoney, formatSignedPlainMoney, today, toNumber } from '@/utils/format'

interface DayGroup {
  date: string
  label: string
  income: number
  expense: number
  items: Transaction[]
  summary?: boolean
}

const props = withDefaults(
  defineProps<{
    transactions: Transaction[]
    daySummaries?: Record<string, { income: number | string; expense: number | string }>
    showActions?: boolean
    canEdit?: boolean
    rowMotion?: { id: number; kind: 'remove' | 'restore' } | null
    editedRowId?: number | null
  }>(),
  {
    showActions: false,
    canEdit: true
  }
)

defineEmits<{
  detail: [transaction: Transaction]
  restore: [transaction: Transaction]
  edit: [transaction: Transaction]
  remove: [transaction: Transaction]
}>()

const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const currentDate = computed(() => props.transactions.length ? today() : '')

const groups = computed<DayGroup[]>(() => {
  const result: DayGroup[] = []
  const byDate = new Map<string, DayGroup>()
  for (const item of props.transactions) {
    const date = (item.transactionDate || '').slice(0, 10)
    let group = byDate.get(date)
    if (!group) {
      group = { date, label: dayLabel(date), income: 0, expense: 0, items: [] }
      byDate.set(date, group)
      result.push(group)
    }
    group.items.push(item)
    const summary = props.daySummaries?.[date]
    if (summary) {
      group.income = toNumber(summary.income)
      group.expense = toNumber(summary.expense)
      group.summary = true
    } else if (item.type === 'INCOME') {
      group.income += toNumber(item.amount)
    } else if (item.type === 'EXPENSE') {
      group.expense += toNumber(item.amount)
    }
    // TRANSFER 不计入当日收支合计
  }
  return result
})

function dayLabel(date: string): string {
  if (!date) return '未知日期'
  const target = new Date(`${date}T00:00:00`)
  if (Number.isNaN(target.getTime())) return date

  const now = new Date(`${currentDate.value}T00:00:00`)
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()
  const diffDays = Math.round((startOfToday - target.getTime()) / 86400000)

  // 非当前年显示年份（跨年场景清晰标识）
  const yearPrefix = target.getFullYear() !== now.getFullYear()
    ? `${target.getFullYear()}年 `
    : ''

  const base = `${yearPrefix}${target.getMonth() + 1}月${target.getDate()}日 ${weekdays[target.getDay()]}`

  if (diffDays === 0) return `今天 · ${base}`
  if (diffDays === 1) return `昨天 · ${base}`
  return base
}

function visual(item: Transaction): CategoryVisual {
  if (item.type === 'TRANSFER') {
    return { icon: '⇄', bg: '#ECE5DA', color: '#95876F' }
  }
  return categoryVisual(item.category, item.parentCategoryName, item.type)
}

function categoryText(item: Transaction): string {
  if (item.type === 'TRANSFER') return '转账'
  return item.parentCategoryName ? `${item.parentCategoryName} / ${item.category}` : item.category || '未分类'
}

function motionFor(id: number): 'remove' | 'restore' | undefined {
  if (props.rowMotion?.id === id) return props.rowMotion.kind
}

function enterMutation(element: Element, done: () => void): void {
  animateMutation(element as HTMLElement, 'restore', done)
}

function leaveMutation(element: Element, done: () => void): void {
  animateMutation(element as HTMLElement, 'remove', done)
}

function animateMutation(element: HTMLElement, kind: 'remove' | 'restore', done: () => void): void {
  if (element.dataset.rowMotion !== kind || typeof element.animate !== 'function' || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    done()
    return
  }
  const hidden = { opacity: 0, transform: `translateY(${kind === 'remove' ? -4 : 4}px)` }
  const visible = { opacity: 1, transform: 'translateY(0)' }
  if (kind === 'remove') element.inert = true
  const animation = element.animate(kind === 'remove' ? [visible, hidden] : [hidden, visible], {
    duration: window.matchMedia('(max-width: 820px)').matches ? 150 : 100,
    easing: 'ease-out'
  })
  void animation.finished.then(done, done)
}
</script>

<style scoped>
.flow-list:empty {
  display: none;
}

.flow-amount.transfer {
  color: var(--color-muted, #95876f);
}

.flow-day-sums small { font-family: var(--font-sans); font-size: 12px; font-weight: 500; }
.flow-title { display: block; max-width: 100%; padding: 0; border: none; background: none; color: inherit; text-align: left; }
.flow-title:hover { text-decoration: underline; }
.pending-label { color: var(--color-primary-text); }

.flow-item[data-row-edited] {
  position: relative;
  isolation: isolate;
}

.flow-item[data-row-edited]::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -1;
  pointer-events: none;
  background: var(--color-primary-soft);
  box-shadow: inset 3px 0 var(--color-primary);
  animation: edited-row-highlight 900ms ease-out both;
}

@keyframes edited-row-highlight {
  from, 42% { opacity: 1; }
  to { opacity: 0; }
}

@media (prefers-reduced-motion: reduce) {
  .flow-item[data-row-edited]::before { animation: none; }
}
</style>
