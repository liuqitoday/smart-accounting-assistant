<template>
  <div class="stats-status">
    <span v-if="context" :id="contextId" class="stats-context">{{ context }}</span>
    <span class="stats-refresh" role="status">{{ loading && !error ? '正在更新…' : '' }}</span>
    <div v-if="error" class="stats-error">
      <span role="alert">{{ error }}</span>
      <button class="button ghost compact" type="button" @click="$emit('retry')">{{ retryLabel }}</button>
    </div>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  context?: string
  contextId?: string
  loading: boolean
  error: string
  retryLabel: string
}>()

defineEmits<{ retry: [] }>()
</script>

<style scoped>
.stats-status { display: flex; flex-wrap: wrap; align-items: center; min-height: 34px; column-gap: 8px; padding: 0 var(--space-lg); color: var(--color-muted); font-size: 13px; }
.stats-context { flex: 1; }
.stats-error { display: flex; align-items: center; flex-wrap: wrap; column-gap: 6px; color: var(--color-danger-text); }
</style>
