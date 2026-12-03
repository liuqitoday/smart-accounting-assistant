import { computed, onDeactivated, ref } from 'vue'

export function useDoughnutSelection() {
  const selected = ref<number | null>(null)
  const hovered = ref<number | null>(null)
  const focused = ref<number | null>(null)
  const active = computed(() => hovered.value ?? focused.value ?? selected.value)

  function previewPointer(key: number | null): void {
    hovered.value = key
  }

  function previewRow(event: PointerEvent, key: number | null): void {
    if (event.pointerType === 'mouse') previewPointer(key)
  }

  function previewFocus(event: FocusEvent, key: number): void {
    if (!(event.currentTarget as HTMLElement).matches(':focus-visible')) return
    hovered.value = null
    focused.value = key
  }

  function endFocus(): void {
    focused.value = null
  }

  function toggle(key: number | null, fromPointer = true): void {
    if (fromPointer) endFocus()
    selected.value = selected.value === key ? null : key
  }

  function clear(): void {
    selected.value = null
    hovered.value = null
    focused.value = null
  }

  function keep(keys: ReadonlySet<number>): void {
    if (selected.value !== null && !keys.has(selected.value)) selected.value = null
    if (hovered.value !== null && !keys.has(hovered.value)) hovered.value = null
    if (focused.value !== null && !keys.has(focused.value)) focused.value = null
  }

  onDeactivated(clear)

  return { active, selected, previewPointer, previewRow, previewFocus, endFocus, toggle, clear, keep }
}
