import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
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
  duplicateCount: 0,
  duplicates: [],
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

async function press(wrapper: ReturnType<typeof mountModal>, text: string) {
  await wrapper.findAll('button').find(item => item.text().includes(text))!.trigger('click')
  await flushPromises()
}

describe('ImportTransactionsModal', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.spyOn(transactionsApi, 'importHistory').mockResolvedValue([])
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
  })
  afterEach(() => vi.restoreAllMocks())

  it('未选择文件时不能提交', async () => {
    const spy = vi.spyOn(transactionsApi, 'import')
    const wrapper = mountModal()
    const button = wrapper.findAll('button').find(item => item.text().includes('预览导入'))
    expect(button?.attributes('disabled')).toBeDefined()
    await button?.trigger('click')
    expect(spy).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('先预览错误，确认后才写入，撤销仅针对本次新增', async () => {
    const spy = vi.spyOn(transactionsApi, 'import')
      .mockResolvedValueOnce({ ...importResult, previewToken: 'review' })
      .mockResolvedValueOnce({ ...importResult, undoId: 'receipt' })
    const undo = vi.spyOn(transactionsApi, 'undoImport').mockResolvedValue({ undoneCount: 9 })
    const wrapper = mountModal()
    await chooseFile(wrapper)
    await press(wrapper, '预览导入')
    expect(spy).toHaveBeenCalledTimes(1)
    expect(wrapper.emitted('imported')).toBeUndefined()
    expect(wrapper.text()).toContain('尚未写入')
    expect(wrapper.text()).toContain('更新内容无法批量撤销')
    expect(wrapper.text()).toContain('12')
    expect(wrapper.text()).toContain('第 7 行：分类 不存在')
    await press(wrapper, '确认导入 11 行')
    expect(spy.mock.calls[1]).toEqual([...spy.mock.calls[0].slice(0, 3), 'review'])
    expect(wrapper.emitted('imported')).toHaveLength(1)
    await press(wrapper, '撤销本次新增的 9 笔')
    expect(undo).not.toHaveBeenCalled()
    useConfirmHost().settle(true)
    await flushPromises()
    expect(undo).toHaveBeenCalledWith('receipt')
    expect(wrapper.emitted('imported')).toHaveLength(2)
    expect(wrapper.text()).toContain('最近删除')
    wrapper.unmount()
  })

  it('重开页面重试沿用批次，明确确认新批次后才换号', async () => {
    const spy = vi.spyOn(transactionsApi, 'import').mockImplementation(async (_file, _batch, _allow, token) =>
      token ? importResult : { ...importResult, previewToken: 'review' })
    const first = mountModal()
    await chooseFile(first)
    await press(first, '预览导入')
    await press(first, '确认导入')
    first.unmount()
    const second = mountModal()
    await chooseFile(second)
    await press(second, '预览重试原批次')
    expect(spy.mock.calls[2][1]).toEqual(spy.mock.calls[0][1])
    await second.findAll('button').find(item => item.text() === '开始新批次')!.trigger('click')
    useConfirmHost().settle(true)
    await flushPromises()
    await chooseFile(second)
    await press(second, '预览导入')
    expect(spy.mock.calls[3][1]).not.toEqual(spy.mock.calls[0][1])
    second.unmount()
    spy.mockRestore()
  })

  it('只含重复行时禁止确认，放行后重新预览，换文件恢复查重', async () => {
    const spy = vi.spyOn(transactionsApi, 'import').mockResolvedValueOnce({
      ...importResult, totalRows: 1, createdCount: 0, updatedCount: 0, errorCount: 0, errors: [], skippedCount: 1,
      duplicateCount: 1, previewToken: 'skip',
      duplicates: [{ row: 2, transactionId: 17, sourceRow: 0, date: '2026-01-01', description: '午饭', amount: '15.00' }]
    }).mockResolvedValue({ ...importResult, previewToken: 'allow' })
    const wrapper = mountModal()
    await chooseFile(wrapper)
    await press(wrapper, '预览导入')
    expect(wrapper.text()).toContain('匹配账单 #17')
    await press(wrapper, '确认导入 0 行')
    expect(spy).toHaveBeenCalledTimes(1)
    await wrapper.get('input[type=checkbox]').setValue(true)
    await flushPromises()
    expect(spy.mock.calls[1].slice(2)).toEqual([true, undefined])
    await chooseFile(wrapper)
    await press(wrapper, '预览导入')
    expect(spy.mock.calls[2].slice(2)).toEqual([false, undefined])
    wrapper.unmount()
  })

  it('导入失败时保留文件并显示服务端文案', async () => {
    const spy = vi.spyOn(transactionsApi, 'import').mockRejectedValue(new ApiError('CSV不能超过5MiB', 400))
    const wrapper = mountModal()
    await chooseFile(wrapper)
    await press(wrapper, '预览导入')
    expect(wrapper.text()).toContain('CSV不能超过5MiB')
    expect(wrapper.emitted('imported')).toBeUndefined()
    wrapper.unmount()
    spy.mockRestore()
  })

  it('确认响应丢失时核对回执，重开和换文件后仍可撤销', async () => {
    const receipt = { ...importResult, receiptId: 'review', undoId: 'saved', importedAt: '2026-12-01T08:30:00' }
    vi.mocked(transactionsApi.importHistory).mockResolvedValueOnce([]).mockResolvedValue([receipt])
    vi.spyOn(transactionsApi, 'import').mockResolvedValueOnce({ ...importResult, previewToken: 'review' }).mockRejectedValue(new TypeError('network'))
    const undo = vi.spyOn(transactionsApi, 'undoImport').mockResolvedValue({ undoneCount: 9 })
    const first = mountModal()
    await chooseFile(first)
    await press(first, '预览导入')
    await press(first, '确认导入')
    expect(first.text()).toContain('确认写入成功')
    expect(first.emitted('imported')).toHaveLength(1)
    first.unmount()
    const second = mountModal()
    await flushPromises()
    await chooseFile(second)
    await press(second, '撤销新增 9 笔')
    useConfirmHost().settle(true)
    await flushPromises()
    expect(undo).toHaveBeenCalledWith('saved')
    expect(second.text()).toContain('新增已撤销')
    second.unmount()
  })
})
