<template>
  <UiModal keep-mounted :model-value="recording.state.open" title="记一笔" :subtitle="ledger.state.activeLedger?.name" size="lg" variant="record" @update:model-value="requestClose">
    <div class="record-sheet">
      <div v-if="modes.length > 1" class="pill-tabs record-modes" role="tablist" aria-label="记账方式">
        <button v-for="mode in modes" :id="`record-tab-${mode.value}`" :key="mode.value" type="button" role="tab"
          :class="{ active: recording.state.mode === mode.value }" :aria-selected="recording.state.mode === mode.value"
          :aria-controls="`record-panel-${mode.value}`" :tabindex="recording.state.mode === mode.value ? 0 : -1" :disabled="busy" @keydown="onModeKeydown" @click="recording.state.mode = mode.value">
          <component :is="mode.icon" aria-hidden="true" />{{ mode.label }}
        </button>
      </div>
      <p v-if="!ledger.canEdit.value" class="message info">当前账本为只读，无法新增交易。</p>
      <p v-if="resourceError" class="message error" role="alert">{{ resourceError }} <button class="button ghost" type="button" @click="loadOptions">重试</button></p>
      <div id="record-panel-text" v-show="recording.state.mode === 'text'" role="tabpanel" aria-labelledby="record-tab-text">
        <TransactionComposer :accounts="accounts" :tags="tags" :active="recording.state.open && recording.state.mode === 'text'" @busy="busy = $event" @manual="switchToManual" @saved="onSaved($event, true)" />
      </div>
      <div id="record-panel-manual" v-show="recording.state.mode === 'manual'" :role="modes.length > 1 ? 'tabpanel' : undefined" :aria-labelledby="modes.length > 1 ? 'record-tab-manual' : undefined">
        <p v-if="manualHint" class="message info" role="status">{{ manualHint }}</p>
        <ManualTransactionModal ref="manual" embedded :model-value="recording.state.open && recording.state.mode === 'manual'" :accounts="accounts" :tags="tags" @busy="busy = $event" @saved="onSaved($event, true)" />
      </div>
      <div v-if="capabilities?.imageParsingEnabled" id="record-panel-image" v-show="recording.state.mode === 'image'" role="tabpanel" aria-labelledby="record-tab-image">
        <ImageTransactionModal embedded :model-value="recording.state.open && recording.state.mode === 'image'" :capabilities="capabilities" :accounts="accounts" @busy="busy = $event" @saved="onSaved($event, false)" @update:model-value="requestClose" />
      </div>
      <p v-else-if="recording.state.mode === 'image'" class="message info">截图识别暂不可用，可以使用文字或手动记账。</p>
    </div>
  </UiModal>
  <div class="record-notice-region" role="status" aria-live="polite" aria-atomic="true">
    <Transition name="record-notice">
      <div v-if="recording.state.notice" class="record-notice" :class="{ queued: recording.state.notice.queued }">
        <component :is="recording.state.notice.queued ? CloudUpload : CheckCircle2" aria-hidden="true" />
        {{ recording.state.notice.text }}
      </div>
    </Transition>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { CheckCircle2, CloudUpload, ImagePlus, PencilLine, Sparkles } from 'lucide-vue-next'
import UiModal from '@/components/UiModal.vue'
import ManualTransactionModal from '@/components/ManualTransactionModal.vue'
import ImageTransactionModal from '@/components/ImageTransactionModal.vue'
import TransactionComposer from '@/components/TransactionComposer.vue'
import { accountsApi, tagsApi, transactionsApi } from '@/api'
import { useRecording, type RecordingMode } from '@/stores/recording'
import { useLedgerStore } from '@/stores/ledger'
import { useConnectivity } from '@/composables/useConnectivity'
import type { AccountOption, Tag, TransactionCapabilities } from '@/types'

const recording = useRecording()
const ledger = useLedgerStore()
const accounts = ref<AccountOption[]>([])
const tags = ref<Tag[]>([])
const capabilities = ref<TransactionCapabilities | null>(null)
const resourceError = ref('')
const manual = ref<InstanceType<typeof ManualTransactionModal> | null>(null)
const manualHint = ref('')
const busy = ref(false)
const { online } = useConnectivity()
const modes = computed(() => [
  ...(capabilities.value?.textParsingEnabled !== false && (online.value || recording.state.mode === 'text') ? [{ value: 'text' as RecordingMode, label: '文字', icon: Sparkles }] : []),
  { value: 'manual' as RecordingMode, label: '手动', icon: PencilLine },
  ...(capabilities.value?.imageParsingEnabled && (online.value || recording.state.mode === 'image') ? [{ value: 'image' as RecordingMode, label: '截图', icon: ImagePlus }] : [])
])
watch(online, async available => {
  if (!available) return
  try { capabilities.value = await transactionsApi.capabilities() }
  catch { return }
  if (recording.state.open && recording.state.mode === 'text' && capabilities.value.textParsingEnabled === false) recording.state.mode = 'manual'
}, { immediate: true })
watch(() => recording.state.open, open => { if (open) void loadOptions() }, { immediate: true })
onBeforeUnmount(() => recording.close())
function switchToManual(text: string): void {
  manualHint.value = manual.value?.prefillDescription(text)
    ? '原文已带入描述，请填写金额并核对分类。' : '已保留原有手动草稿，输入的原文仍在文字页。'
  recording.state.mode = 'manual'
}
async function loadOptions(): Promise<void> {
  resourceError.value = ''
  manualHint.value = ''
  if (!online.value || capabilities.value?.textParsingEnabled === false) recording.state.mode = 'manual'
  const results = await Promise.allSettled([accountsApi.options(), tagsApi.list(), transactionsApi.capabilities()])
  if (results[0].status === 'fulfilled') accounts.value = results[0].value
  if (results[1].status === 'fulfilled') tags.value = results[1].value
  if (results[2].status === 'fulfilled') capabilities.value = results[2].value
  if (!modes.value.some(mode => mode.value === recording.state.mode)) recording.state.mode = 'manual'
  if (results[0].status === 'rejected' || results[1].status === 'rejected') resourceError.value = '部分选项未能加载，已有草稿仍然保留。'
}
function onModeKeydown(event: KeyboardEvent): void {
  if (busy.value || !['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
  event.preventDefault()
  const options = modes.value
  const index = options.findIndex(mode => mode.value === recording.state.mode)
  const next = event.key === 'Home' ? 0 : event.key === 'End' ? options.length - 1
    : (index + (event.key === 'ArrowRight' ? 1 : -1) + options.length) % options.length
  recording.state.mode = options[next].value
  const buttons = (event.currentTarget as HTMLElement).parentElement?.querySelectorAll<HTMLButtonElement>('[role="tab"]')
  buttons?.[next]?.focus()
}
function requestClose(value: boolean): void { recording.state.open = value }
function onSaved(result: { queued: boolean } | undefined, close: boolean): void {
  recording.notifySaved(result?.queued)
  if (close) recording.close()
}
</script>

<style scoped>
.record-sheet { display: grid; gap: 12px; }
.record-modes { display: flex; width: 100%; }
.record-modes button { display: inline-flex; flex: 1; justify-content: center; align-items: center; gap: 7px; min-width: 0; min-height: 44px; padding: 8px 10px; white-space: nowrap; }
.record-modes svg { flex: none; width: 18px; height: 18px; }
.record-notice-region { position: fixed; z-index: 1500; left: 50%; bottom: calc(94px + env(safe-area-inset-bottom)); transform: translateX(-50%); pointer-events: none; }
.record-notice { display: flex; align-items: center; gap: 9px; width: max-content; max-width: calc(100vw - 32px); padding: 13px 18px; color: var(--color-text); background: var(--color-surface); border: 1px solid var(--color-border); border-radius: var(--radius-md); box-shadow: var(--shadow-soft); }
.record-notice svg { flex: none; width: 20px; height: 20px; color: var(--color-success); }
.record-notice.queued svg { color: var(--color-primary-text); }
.record-notice-enter-active, .record-notice-leave-active { transition: opacity 120ms var(--modal-ease), transform 120ms var(--modal-ease); }
.record-notice-leave-active { transition-duration: 96ms; }
.record-notice-enter-from, .record-notice-leave-to { opacity: 0; transform: translateY(6px); }
@media (max-width: 820px) {
  .record-notice-enter-active { transition-duration: 180ms; }
  .record-notice-leave-active { transition-duration: 144ms; }
}
@media (prefers-reduced-motion: reduce) {
  .record-notice-enter-active, .record-notice-leave-active { transition: none; }
  .record-notice-enter-from, .record-notice-leave-to { opacity: 1; transform: none; }
}
</style>
