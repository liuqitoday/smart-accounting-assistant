import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import { useAsyncList, type AsyncList } from './useAsyncList'

/** 在真实组件生命周期内使用 composable（useDataRefresh 依赖 mounted 钩子）。 */
function mountList<T>(load: () => Promise<T[]>, onError?: (error: unknown) => void) {
  let api: AsyncList<T> | null = null
  const wrapper = mount(defineComponent({
    setup() {
      api = useAsyncList<T>(load, { onError })
      return () => h('div')
    }
  }))
  return { wrapper, list: api as unknown as AsyncList<T> }
}

describe('useAsyncList', () => {
  it('挂载后加载一次并暴露结果', async () => {
    const load = vi.fn(async () => [1, 2, 3])
    const { wrapper, list } = mountList(load)
    await vi.waitFor(() => expect(list.items.value).toEqual([1, 2, 3]))
    expect(load).toHaveBeenCalledTimes(1)
    expect(list.loading.value).toBe(false)
    expect(list.failed.value).toBe(false)
    wrapper.unmount()
  })

  it('加载中再次刷新会排队再取一次，而不是复用旧请求', async () => {
    const releases: Array<() => void> = []
    const load = vi.fn(() => new Promise<number[]>((resolve) => { releases.push(() => resolve([load.mock.calls.length])) }))
    const { wrapper, list } = mountList(load)
    await vi.waitFor(() => expect(load).toHaveBeenCalledTimes(1))
    // 并发刷新合并为一次排队请求：两个调用方都不应拿到旧数据。
    void list.refresh()
    const third = list.refresh()
    releases[0]?.()
    await vi.waitFor(() => expect(load).toHaveBeenCalledTimes(2))
    releases[1]?.()
    await third
    expect(load).toHaveBeenCalledTimes(2)
    expect(list.items.value).toEqual([2])
    wrapper.unmount()
  })

  it('失败时设置 failed 并交给调用方处理，成功后清空', async () => {
    const onError = vi.fn()
    let fail = true
    const load = vi.fn(async () => {
      if (fail) throw new Error('offline')
      return [1]
    })
    const { wrapper, list } = mountList(load, onError)
    await vi.waitFor(() => expect(list.failed.value).toBe(true))
    expect(onError).toHaveBeenCalledTimes(1)

    fail = false
    await list.refresh()
    expect(list.failed.value).toBe(false)
    expect(list.items.value).toEqual([1])
    wrapper.unmount()
  })
})