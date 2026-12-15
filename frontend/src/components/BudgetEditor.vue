<template>
  <UiModal :model-value="true" title="月度预算" :subtitle="ledger.state.activeLedger?.name" @update:model-value="emit('close')">
    <form class="grid editor" @submit.prevent="save(false)">
      <div class="month-line">
        <button class="icon-button" type="button" :disabled="busy" aria-label="上个月" @click="move(-1)"><ChevronLeft /></button>
        <strong aria-live="polite">{{ source.month.replace('-', ' 年 ') }} 月</strong>
        <button class="icon-button" type="button" :disabled="busy" aria-label="下个月" @click="move(1)"><ChevronRight /></button>
      </div>
      <fieldset :disabled="busy" class="grid">
        <div class="form-field">
          <label for="budget-total">本月总预算（元）</label>
          <input id="budget-total" v-model.trim="total" class="input" type="text" inputmode="decimal" required placeholder="输入本月可用金额" maxlength="16" />
          <button v-if="source.hasPrevious" class="button ghost compact copy" type="button" @click="copyPrevious">沿用上月预算</button>
        </div>
        <div>
          <strong>分类预算（选填）</strong>
          <p class="details">按一级分类汇总，包含子分类。合计不能超过月预算。</p>
        </div>
        <div v-for="(row, index) in rows" :key="index" class="category-row">
          <select v-model="row.categoryId" class="select" :aria-label="`第 ${index + 1} 项支出分类`" required>
            <option v-for="option in options" :key="option.id" :value="option.id" :disabled="option.id !== row.categoryId && rows.some(item => item.categoryId === option.id)">{{ option.name }}</option>
          </select>
          <input v-model.trim="row.amount" class="input" type="text" required inputmode="decimal" maxlength="16" placeholder="金额（元）" :aria-label="`第 ${index + 1} 项预算金额（元）`" />
          <button class="icon-button" type="button" :aria-label="`移除第 ${index + 1} 项分类预算`" @click="rows.splice(index, 1)"><X /></button>
        </div>
        <button v-if="nextCategory" class="button secondary" type="button" @click="addCategory"><Plus />添加分类预算</button>
        <button v-if="source.total" class="button ghost remove" type="button" @click="save(true)">清除该月预算</button>
      </fieldset>
      <MessageBanner :message="message.text" :type="message.type" :auto-dismiss="false" @dismissed="clear" />
      <button v-if="conflict || optionsFailed" type="button" class="button secondary" :disabled="busy" @click="reload">{{ conflict ? '放弃输入，加载最新版本' : '重试加载分类' }}</button>
      <div class="row-actions">
        <button class="button" :disabled="busy || conflict || optionsFailed || !ledger.canEdit.value" type="submit">{{ busy ? '处理中…' : '保存预算' }}</button>
        <button class="button secondary" type="button" :disabled="busy" @click="emit('close')">取消</button>
      </div>
    </form>
  </UiModal>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ChevronLeft, ChevronRight, Plus, X } from 'lucide-vue-next'
import { budgetsApi, categoriesApi } from '@/api'
import { ApiError } from '@/api/http'
import { useConfirm } from '@/composables/useConfirm'
import { useMessage } from '@/composables/useMessage'
import { useLedgerStore } from '@/stores/ledger'
import type { Category, MonthlyBudget } from '@/types'
import UiModal from './UiModal.vue'
import MessageBanner from './MessageBanner.vue'

const props = defineProps<{ initial: MonthlyBudget }>()
const emit = defineEmits<{ close: []; saved: [message: string] }>()
const ledger = useLedgerStore()
const { confirm } = useConfirm()
const { message, showError, showInfo, clear } = useMessage()
const source = ref(props.initial)
const options = ref<Category[]>([])
const rows = ref<Array<{ categoryId: number; amount: string }>>([])
const total = ref('')
const conflict = ref(false)
const optionsFailed = ref(false)
const busy = ref(false)
const nextCategory = computed(() => options.value.find(option => !rows.value.some(row => row.categoryId === option.id)))
const dirty = computed(() => total.value !== (source.value.total?.amount ?? '') || rows.value.length !== source.value.categories.length ||
  rows.value.some((row, index) => row.categoryId !== source.value.categories[index]?.categoryId || row.amount !== source.value.categories[index]?.amount))

function fill(data: MonthlyBudget) {
  total.value = data.total?.amount ?? ''
  rows.value = data.categories.map(({ categoryId, amount }) => ({ categoryId, amount }))
}
fill(source.value)

function addCategory() {
  if (nextCategory.value) rows.value.push({ categoryId: nextCategory.value.id, amount: '' })
}

async function loadCategories() {
  busy.value = true
  try {
    options.value = await categoriesApi.list('EXPENSE')
    optionsFailed.value = false
  } catch (error) {
    optionsFailed.value = true
    showError(error, '分类加载失败')
  } finally { busy.value = false }
}
onMounted(loadCategories)

async function load(month: string, copy = false) {
  busy.value = true
  clear()
  try {
    const data = await budgetsApi.get(month)
    if (copy) {
      if (!data.total) return showInfo('上月预算已清除。')
      showInfo('已填入上月额度，保存后生效。')
    } else {
      source.value = data
      conflict.value = false
    }
    fill(data)
  } catch (error) { showError(error, '预算加载失败') }
  finally { busy.value = false }
}

async function reload() {
  clear()
  if (optionsFailed.value) await loadCategories()
  else await load(source.value.month)
}

async function move(delta: number) {
  if (dirty.value && !await confirm({ title: '切换月份', message: '当前输入尚未保存，切换后将丢失。', confirmText: '放弃并切换' })) return
  const date = new Date(`${source.value.month}-01T00:00:00Z`)
  date.setUTCMonth(date.getUTCMonth() + delta)
  await load(date.toISOString().slice(0, 7))
}

async function copyPrevious() {
  if (dirty.value && !await confirm({ title: '沿用上月预算', message: '将用上月的总预算和分类额度替换当前输入。', confirmText: '替换输入' })) return
  await load(source.value.previousMonth, true)
}

async function save(remove: boolean) {
  if (busy.value || conflict.value || !ledger.canEdit.value) return
  const { month, version } = source.value
  if (remove && !await confirm({ title: '清除该月预算', message: `所有成员的 ${month} 总预算和分类额度将被清除，账单会保留。`, confirmText: '确认清除', danger: true })) return
  clear()
  busy.value = true
  try {
    await budgetsApi.save({ month, expectedVersion: version, ...(remove ? { clear: true } : { total: total.value, categories: rows.value }) })
    emit('saved', `${month} 预算已${remove ? '清除' : '保存'}`)
  } catch (error) {
    conflict.value = error instanceof ApiError && error.status === 409
    showError(error, '预算保存失败，你的输入已保留。')
  } finally { busy.value = false }
}
</script>

<style scoped>
.editor, fieldset { min-width: 0; grid-template-columns: minmax(0, 1fr); font-size: 15px; }
fieldset { padding: 0; margin: 0; border: 0; }
.month-line { display: flex; align-items: center; justify-content: space-between; background: var(--color-surface-soft); border-radius: var(--radius-sm); }
.category-row { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) 44px; gap: 6px; }
.input, .select { min-width: 0; min-height: 46px; padding-inline: 8px; }
.icon-button, .copy { min-height: 44px; min-width: 44px; }
.icon-button::after, .copy::after { content: none; }
.details { color: var(--color-muted); font-size: 13px; line-height: 1.6; margin: 5px 0 0; }
.copy { justify-self: start; color: var(--color-primary-text); }
.button.remove { color: var(--color-danger-text); }
.row-actions .button:first-child { flex: 1; }
</style>
