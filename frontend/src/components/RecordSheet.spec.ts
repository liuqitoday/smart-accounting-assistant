import { enableAutoUnmount, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useRecording } from '@/stores/recording'
import RecordSheet from './RecordSheet.vue'

vi.mock('@/stores/ledger', () => ({ useLedgerStore: () => ({ state: {}, canEdit: { value: true } }) }))

enableAutoUnmount(afterEach)
beforeEach(() => {
  vi.useFakeTimers()
  useRecording().state.notice = null
})
afterEach(() => {
  vi.clearAllTimers()
  vi.useRealTimers()
})

describe('保存记账提示', () => {
  it('以固定的状态区域呈现待同步和已入账提示，连续保存重新计时', async () => {
    const wrapper = mount(RecordSheet, { global: { stubs: {
      UiModal: { template: '<div />' },
    } } })
    const region = wrapper.get('[role="status"]')
    expect(region.text()).toBe('')

    useRecording().notifySaved(true)
    await nextTick()
    expect(region.text()).toBe('已保存到本机，联网后自动同步')
    expect(region.get('.record-notice').classes()).toContain('queued')
    await vi.advanceTimersByTimeAsync(2000)

    useRecording().notifySaved()
    await vi.advanceTimersByTimeAsync(1500)
    expect(region.text()).toBe('已记下这一笔')
    expect(region.get('.record-notice').classes()).not.toContain('queued')
    await vi.advanceTimersByTimeAsync(2000)
    expect(region.text()).toBe('')
  })
})
