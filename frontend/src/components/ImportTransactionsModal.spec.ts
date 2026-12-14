import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ImportTransactionsModal from './ImportTransactionsModal.vue'
import { transactionsApi } from '@/api'
import { ApiError } from '@/api/http'
import { useConfirmHost } from '@/composables/useConfirm'

const importResult = {
  totalRows: 12,
  createdCount: 9,
  updatedCount: 2,
  skippedCount: 0,
  errorCount: 1,
  errors: [{ row: 7, field: '分类', message: '不存在' }]
}

function mountModal() {
  return mount(ImportTransactionsModal, {
    props: { modelValue: true },
    global: { stubs: { Teleport: true } }
  })
}

async function chooseFile(wrapper: ReturnType<typeof mountModal>): Promise<void> {
  const input = wrapper.find('#transaction-import-file')
  const file = new File(['ID,交易日期'], 'transactions.csv', { type: 'text/csv' })
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
}

describe('ImportTransactionsModal', () => {
  beforeEach(() => localStorage.clear())

  it('未选择文件时不能提交', async () => {
    const spy = vi.spyOn(transactionsApi, 'import')
    const wrapper = mountModal()
    const button = wrapper.findAll('button').find(item => item.text().includes('开始导入'))
    expect(button?.attributes('disabled')).toBeDefined()
    await button?.trigger('click')
    expect(spy).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('选择文件后导入并展示逐行错误', async () => {
    const spy = vi.spyOn(transactionsApi, 'import').mockResolvedValue(importResult)
    const wrapper = mountModal()
    await chooseFile(wrapper)
    const button = wrapper.findAll('button').find(item => item.text().includes('开始导入'))
    await button?.trigger('click')
    await flushPromises()
    expect(spy).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('12')
    expect(wrapper.text()).toContain('第 7 行：分类 不存在')
    expect(wrapper.emitted('imported')).toHaveLength(1)
    wrapper.unmount()
    spy.mockRestore()
  })

  it('重开页面重试沿用批次，明确确认新批次后才换号', async () => {
    const spy = vi.spyOn(transactionsApi, 'import').mockResolvedValue(importResult)
    const first = mountModal()
    await chooseFile(first)
    await first.findAll('button').find(item => item.text() === '开始导入')!.trigger('click')
    await flushPromises()
    first.unmount()
    const second = mountModal()
    await chooseFile(second)
    await second.findAll('button').find(item => item.text() === '重试原批次')!.trigger('click')
    await flushPromises()
    expect(spy.mock.calls[1][1]).toEqual(spy.mock.calls[0][1])
    await second.findAll('button').find(item => item.text() === '开始新批次')!.trigger('click')
    useConfirmHost().settle(true)
    await flushPromises()
    await chooseFile(second)
    await second.findAll('button').find(item => item.text() === '开始导入')!.trigger('click')
    await flushPromises()
    expect(spy.mock.calls[2][1]).not.toEqual(spy.mock.calls[0][1])
    second.unmount()
    spy.mockRestore()
  })

  it('导入失败时保留文件并显示服务端文案', async () => {
    const spy = vi.spyOn(transactionsApi, 'import').mockRejectedValue(new ApiError('CSV不能超过5MiB', 400))
    const wrapper = mountModal()
    await chooseFile(wrapper)
    const button = wrapper.findAll('button').find(item => item.text().includes('开始导入'))
    await button?.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('CSV不能超过5MiB')
    expect(wrapper.emitted('imported')).toBeUndefined()
    wrapper.unmount()
    spy.mockRestore()
  })
})
