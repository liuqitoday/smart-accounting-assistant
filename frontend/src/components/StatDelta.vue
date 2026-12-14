<template>
  <span class="stat-delta" :class="deltaClass">
    <small>较上期</small> {{ deltaText }}
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { formatMoney, toNumber } from '@/utils/format'

const props = defineProps<{
  current: number | string
  previousBalance?: number
  pct?: number | null
  /** invert=true 时「上升」视为不利（如支出增加）；默认上升为有利（收入/结余增加） */
  invert?: boolean
}>()

const currentCents = computed(() => Math.round(toNumber(props.current) * 100))
const change = computed(() => props.previousBalance === undefined
  ? props.pct ?? currentCents.value
  : currentCents.value - Math.round(props.previousBalance * 100))

const deltaText = computed(() => {
  if (change.value === 0) return '持平'
  if (props.previousBalance !== undefined) {
    const amount = formatMoney(Math.abs(change.value) / 100)
    if (currentCents.value === 0) return `收支持平，${change.value > 0 ? '增加' : '减少'} ${amount}`
    if (props.previousBalance < 0 && currentCents.value > 0) return `转为结余，增加 ${amount}`
    if (props.previousBalance > 0 && currentCents.value < 0) return `转为赤字，减少 ${amount}`
    if (currentCents.value < 0) return `${change.value > 0 ? '少亏' : '多亏'} ${amount}`
    return `${change.value > 0 ? '增加' : '减少'} ${amount}`
  }
  if (props.pct == null) return '新增'
  const arrow = props.pct > 0 ? '↑' : '↓'
  return `${arrow}${Math.abs(props.pct).toFixed(1)}%`
})

const deltaClass = computed(() => {
  if (change.value === 0) return 'delta-neutral'
  const up = change.value > 0
  const good = props.invert ? !up : up
  return good ? 'delta-up' : 'delta-down'
})
</script>

<style scoped>
.stat-delta {
  display: inline-flex;
  flex-wrap: wrap;
  overflow-wrap: anywhere;
  align-items: baseline;
  gap: 4px;
  font-size: 12px;
  font-weight: 700;
  font-family: var(--font-num);
}

.stat-delta small {
  color: var(--color-muted);
  font-weight: 500;
  font-family: var(--font-sans);
}

.delta-up {
  color: var(--color-success-text);
}

.delta-down {
  color: var(--color-danger-text);
}

.delta-neutral {
  color: var(--color-muted);
}
</style>
