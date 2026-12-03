import { reactive } from 'vue'

export type RecordingMode = 'text' | 'manual' | 'image'
type RecordingNotice = { text: string; queued: boolean }
const state = reactive({ open: false, mode: 'text' as RecordingMode, notice: null as RecordingNotice | null })
let noticeTimer: ReturnType<typeof setTimeout> | undefined

export function openRecording(mode: RecordingMode = 'text'): void {
  state.mode = mode
  state.open = true
}

export function useRecording() {
  return {
    state,
    open: openRecording,
    close() { state.open = false },
    notifySaved(queued = false) {
      state.notice = { text: queued ? '已保存到本机，联网后自动同步' : '已记下这一笔', queued }
      clearTimeout(noticeTimer)
      noticeTimer = setTimeout(() => { state.notice = null }, 3500)
    }
  }
}
