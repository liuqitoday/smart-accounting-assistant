<template>
  <span>
    <template v-if="rolling">
      <span class="number-roll-readable">{{ value }}</span>
      <span aria-hidden="true" @animationcancel="stopRoll">
        <span
          v-for="(glyph, index) in glyphs"
          :key="index"
          class="number-roll-glyph"
          @animationend="index === glyphs.length - 1 && stopRoll()"
        >{{ glyph }}</span>
      </span>
    </template>
    <template v-else>{{ value }}</template>
  </span>
</template>

<script setup lang="ts">
import { computed, onActivated, onDeactivated, onMounted, ref, watch } from 'vue'

const props = defineProps<{ value: string | number }>()
const glyphs = computed(() => Array.from(String(props.value)))
const rolling = ref(false)

function startRoll(): void {
  rolling.value = !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
}

function stopRoll(): void {
  rolling.value = false
}

onMounted(startRoll)
onActivated(startRoll)
onDeactivated(stopRoll)
watch(() => props.value, stopRoll)
</script>

<style scoped>
.number-roll-readable {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
  user-select: none;
}

.number-roll-glyph {
  display: inline-block;
  animation: number-roll 420ms cubic-bezier(0.34, 1.45, 0.64, 1) backwards;
}

.number-roll-glyph:nth-last-child(2) { animation-delay: 60ms; }
.number-roll-glyph:last-child:not(:only-child) { animation-delay: 120ms; }

@keyframes number-roll {
  from { transform: translateY(8px); opacity: 0; }
  to { transform: translateY(0); opacity: 1; }
}

@media (prefers-reduced-motion: reduce) {
  .number-roll-glyph { animation: none; }
}
</style>
