import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'
import { ApiError } from '@/api/http'
import { useConfirmHost } from '@/composables/useConfirm'
import { useLedgerStore } from '@/stores/ledger'
import type { Category, Ledger, PageResponse, Transaction } from '@/types'
import { lockBodyScroll, unlockBodyScroll } from '@/utils/modalScrollLock'

const api = vi.hoisted(() => ({ list: vi.fn(), detail: vi.fn(), categories: vi.fn(), update: vi.fn(), updateTags: vi.fn(), remove: vi.fn(), restore: vi.fn() }))
const route = reactive({ name: 'transactions', query: {} as Record<string, string> })
const push = vi.fn(async ({ query }: { query: Record<string, string> }) => { route.query = query })
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => ({ push }) }))
vi.mock('@/api', () => ({
  transactionsApi: { list: api.list, get: api.detail, update: api.update, updateTags: api.updateTags, delete: api.remove, restore: api.restore },
  categoriesApi: { list: api.categories },
  accountsApi: { options: vi.fn().mockResolvedValue([]) },
  tagsApi: { list: vi.fn().mockResolvedValue([]) }
}))
import TransactionsView from './TransactionsView.vue'

const stubs = {
  PageHeader: { template: '<div><slot name="actions" /></div>' },
  MessageBanner: { template: '<div><slot name="actions" /></div>' },
  UiModal: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
  CategorySelector: { template: '<div />' },
  TagSelector: { template: '<div />' },
  RecurringBillsModal: { template: '<div />' },
  TransactionFlow: {
    props: ['transactions', 'canEdit', 'editedRowId'],
    emits: ['edit', 'remove', 'restore'],
    template: `<div class="test-flow"><div v-for="item in transactions" :key="item.id" :data-transaction-id="item.id" :data-row-edited="item.id === editedRowId ? '' : undefined">
      {{ item.description }}<button :disabled="!canEdit" @click="$emit('edit', item)">编辑</button>
      <button class="test-delete" :disabled="!canEdit" @click="$emit('remove', item)">删除</button>
      <button v-if="item.deletedAt" class="test-restore" :disabled="!canEdit" @click="$emit('restore', item)">恢复</button>
    </div></div>`
  }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (error: Error) => void
  const promise = new Promise<T>((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
function transaction(id: number, description = `账单${id}`): Transaction {
  return { id, version: 3, amount: 28, type: 'EXPENSE', description, categoryId: 1, category: '餐饮', transactionDate: '2026-11-10', tags: [{ id: 7, name: '旅行', color: '#000', system: true }] } as Transaction
}
function page(description: string, number = 0): PageResponse<Transaction> {
  return { content: [transaction(number + 1, description)], number, size: 20, totalElements: 40, totalPages: 2, first: number === 0, last: number === 1 }
}
const categories: Category[] = [{ id: 1, name: '餐饮', level: 1, type: 'EXPENSE' }]
function mountView() { return mount(TransactionsView, { attachTo: document.body, global: { stubs } }) }

enableAutoUnmount(afterEach)
afterEach(() => vi.useRealTimers())
beforeEach(() => {
  vi.clearAllMocks()
  route.name = 'transactions'
  route.query = {}
  api.list.mockReset().mockResolvedValue(page('原来的账单'))
  api.categories.mockReset().mockResolvedValue(categories)
  api.detail.mockReset().mockResolvedValue(transaction(1, '详情账单'))
  api.update.mockReset().mockResolvedValue(transaction(1))
  api.remove.mockReset().mockImplementation(async id => ({ ...transaction(id, id === 1 ? '原来的账单' : undefined), version: 4 }))
  api.restore.mockReset().mockResolvedValue(undefined)
  useLedgerStore().state.activeLedger = { id: 1, name: '测试账本', myRole: 'OWNER' } as Ledger
  window.matchMedia = vi.fn().mockReturnValue({ matches: false, addEventListener: vi.fn(), removeEventListener: vi.fn() })
})

describe('TransactionsView responsive data flow', () => {
  it('keeps the previous list visible and only applies the latest filter response', async () => {
    const wrapper = mountView()
    await flushPromises()
    const older = deferred<PageResponse<Transaction>>()
    const newer = deferred<PageResponse<Transaction>>()
    api.list.mockReturnValueOnce(older.promise).mockReturnValueOnce(newer.promise)
    route.query = { keyword: '旧查询' }
    await flushPromises()
    expect(wrapper.find('.test-flow').text()).toContain('原来的账单')
    expect(wrapper.get('.flow-summary').text()).toBe('正在更新账单，当前显示：全部账单')
    expect(wrapper.get('.test-delete').attributes('disabled')).toBeDefined()
    route.query = { keyword: '最新查询' }
    await flushPromises()
    newer.resolve(page('新结果'))
    await flushPromises()
    older.resolve(page('过时结果'))
    await flushPromises()
    expect(wrapper.find('.test-flow').text()).toContain('新结果')
    expect(wrapper.get('.flow-summary').text()).toBe('关键词：最新查询')
    expect(wrapper.get('.test-delete').attributes('disabled')).toBeUndefined()
    expect(wrapper.text()).not.toContain('过时结果')
  })

  it('puts applied filters and pagination into the URL and hydrates browser navigation', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.find('#transaction-search').setValue('午餐')
    await wrapper.find('#transaction-search').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(push).toHaveBeenLastCalledWith({ name: 'transactions', query: { keyword: '午餐' } })
    expect(api.list).toHaveBeenLastCalledWith(expect.objectContaining({ keyword: '午餐', page: 0 }))
    await wrapper.find('#transaction-search').setValue('尚未提交')
    const heading = wrapper.get('.flow-toolbar h2').element
    const scrollIntoView = vi.fn()
    Object.assign(heading, { scrollIntoView })
    const next = wrapper.findAll('button').find(button => button.text() === '下一页')!
    await next.trigger('click')
    await flushPromises()
    expect(push).toHaveBeenLastCalledWith({ name: 'transactions', query: { keyword: '午餐', page: '1' } })
    expect(document.activeElement).toBe(heading)
    expect(scrollIntoView).toHaveBeenCalledWith({ block: 'start' })
    route.query = { keyword: '浏览器返回', page: '0', sort: 'asc' }
    await flushPromises()
    expect((wrapper.find('#transaction-search').element as HTMLInputElement).value).toBe('浏览器返回')
    expect(api.list).toHaveBeenLastCalledWith(expect.objectContaining({ keyword: '浏览器返回', page: 0, sort: 'transactionDate,asc' }))
  })

  it('returns mobile focus to the collapsed filter control and shows applied conditions', async () => {
    vi.mocked(window.matchMedia).mockReturnValue({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() } as unknown as MediaQueryList)
    const wrapper = mountView()
    await flushPromises()
    const toggle = wrapper.get<HTMLButtonElement>('.filter-toggle')
    await toggle.trigger('click')
    const search = wrapper.get<HTMLInputElement>('#transaction-search')
    await search.setValue('午饭')
    search.element.focus()
    const composing = new KeyboardEvent('keydown', { key: 'Enter', isComposing: true, cancelable: true })
    expect(search.element.dispatchEvent(composing)).toBe(true)
    expect(push).not.toHaveBeenCalled()
    expect(toggle.attributes('aria-expanded')).toBe('true')
    const submit = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true })
    expect(search.element.dispatchEvent(submit)).toBe(false)
    await flushPromises()
    expect(document.activeElement).toBe(toggle.element)
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(toggle.text()).toContain('1 项')
    expect(wrapper.get('.flow-summary').text()).toContain('关键词：午饭')
  })

  it('shows a retry instead of presenting a failed initial request as an empty ledger', async () => {
    api.list.mockRejectedValueOnce(new Error('offline'))
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.text()).toContain('账单加载失败')
    expect(wrapper.text()).not.toContain('这段时间还没有账单')
    await wrapper.findAll('button').find(button => button.text() === '重新加载')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('原来的账单')
  })

  it('opens editing immediately, loads detail and categories together, and saves tags atomically', async () => {
    const wrapper = mountView()
    await flushPromises()
    const detail = deferred<Transaction>()
    const category = deferred<Category[]>()
    api.detail.mockReturnValueOnce(detail.promise)
    api.categories.mockReturnValueOnce(category.promise)
    await wrapper.find('.test-flow button').trigger('click')
    expect(wrapper.find('#edit-transaction-description').exists()).toBe(true)
    expect((wrapper.find('#edit-transaction-description').element as HTMLInputElement).value).toBe('原来的账单')
    expect(wrapper.find('fieldset').attributes('disabled')).toBeDefined()
    expect(api.detail).toHaveBeenCalledWith(1)
    expect(api.categories).toHaveBeenCalledTimes(2)
    category.resolve(categories)
    detail.resolve(transaction(1, '已核对的账单'))
    await flushPromises()
    expect(wrapper.find('fieldset').attributes('disabled')).toBeUndefined()
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(api.update).toHaveBeenCalledWith(1, expect.objectContaining({ tagIds: [7], description: '已核对的账单' }))
    expect(api.updateTags).not.toHaveBeenCalled()
  })

  it('keeps the draft on conflict and merges only the note into the latest version after confirmation', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.get('.test-flow button').trigger('click')
    await flushPromises()
    await wrapper.get('#edit-transaction-note').setValue('新备注')
    api.update.mockRejectedValueOnce(new ApiError('交易已经变更', 409, { success: false, data: null, message: '', errorCode: 'VERSION_CONFLICT' }))
    api.detail.mockResolvedValueOnce({ ...transaction(1), amount: 35, version: 5, tags: [] })
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.update).toHaveBeenCalledWith(1, expect.objectContaining({ expectedVersion: 3, amount: 28 }))
    expect(wrapper.get('[role="alert"]').text()).toContain('35.00')
    expect(wrapper.get<HTMLTextAreaElement>('#edit-transaction-note').element.value).toBe('新备注')
    await wrapper.get('[role="alert"] button').trigger('click')
    await flushPromises()
    expect(api.update).toHaveBeenLastCalledWith(1, expect.objectContaining({ expectedVersion: 5, amount: 35, tagIds: [], note: '新备注' }))
  })

  it('calls out only the edited row once the fresh list and modal exit are ready', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    const result = { ...page('已编辑账单'), content: [transaction(1, '已编辑账单'), transaction(2)] }
    const refreshed = deferred<PageResponse<Transaction>>()
    const wrapper = mountView()
    await flushPromises()
    const edit = wrapper.get<HTMLButtonElement>('.test-flow button')
    edit.element.focus()
    await edit.trigger('click')
    lockBodyScroll()
    try {
      await flushPromises()
      api.list.mockReturnValueOnce(refreshed.promise)
      await wrapper.get('form').trigger('submit')
      await flushPromises()
      expect(wrapper.get('.transaction-notice').text()).toBe('交易记录已更新。')
      expect(wrapper.find('[data-row-edited]').exists()).toBe(false)
      refreshed.resolve(result)
      await flushPromises()
      expect(wrapper.find('[data-row-edited]').exists()).toBe(false)
    } finally {
      unlockBodyScroll()
      scrollTo.mockRestore()
    }
    await flushPromises()
    expect(wrapper.findAll('[data-row-edited]').map(row => row.attributes('data-transaction-id'))).toEqual(['1'])
    expect(wrapper.get('[data-row-edited]').text()).toContain('已编辑账单')
    expect(document.activeElement).toBe(edit.element)
    await vi.advanceTimersByTimeAsync(1000)
    expect(wrapper.find('[data-row-edited]').exists()).toBe(false)
    api.list.mockResolvedValueOnce(result)
    window.dispatchEvent(new Event('app:data-changed'))
    await flushPromises()
    expect(wrapper.find('[data-row-edited]').exists()).toBe(false)
  })

  it.each(['missing', 'failed'] as const)('does not highlight an edited row when the refreshed result is %s', async scenario => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.get('.test-flow button').trigger('click')
    await flushPromises()
    if (scenario === 'failed') api.list.mockRejectedValueOnce(new Error('offline'))
    else api.list.mockResolvedValueOnce({ ...page('账单已不匹配'), content: [transaction(2)] })
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('.transaction-notice').text()).toBe('交易记录已更新。')
    expect(wrapper.find('[data-row-edited]').exists()).toBe(false)
  })

  it('does not replay a save highlight after leaving and returning to the same query', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.get('.test-flow button').trigger('click')
    await flushPromises()
    const saved = deferred<Transaction>()
    api.update.mockReturnValueOnce(saved.promise)
    await wrapper.get('form').trigger('submit')
    route.query = { keyword: '切换查询' }
    await flushPromises()
    route.query = {}
    await flushPromises()
    saved.resolve(transaction(1, '编辑成功'))
    await flushPromises()
    expect(wrapper.get('.transaction-notice').text()).toBe('交易记录已更新。')
    expect(wrapper.find('[data-row-edited]').exists()).toBe(false)
  })

  it('does not apply unsubmitted filter text during background refresh', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.find('#transaction-search').setValue('尚未查询')
    window.dispatchEvent(new Event('app:data-changed'))
    await flushPromises()
    expect(api.list).toHaveBeenLastCalledWith(expect.objectContaining({ keyword: undefined }))
    expect((wrapper.find('#transaction-search').element as HTMLInputElement).value).toBe('尚未查询')
  })

  it('offers focused undo outside the list, then restores the matching row and its focus', async () => {
    const initialPage = page('原来的账单')
    const wrapper = mountView()
    await flushPromises()
    api.list.mockResolvedValueOnce({ ...initialPage, content: [] }).mockResolvedValueOnce(initialPage)
    const remove = wrapper.get<HTMLButtonElement>('.test-delete')
    remove.element.focus()
    await remove.trigger('click')
    useConfirmHost().settle(true)
    await flushPromises()
    expect(api.remove).toHaveBeenCalledWith(1, 3)
    expect(wrapper.find('[data-transaction-id="1"]').exists()).toBe(false)
    const undo = wrapper.get<HTMLButtonElement>('.transaction-notice button')
    expect(undo.attributes('aria-label')).toBe('撤销删除「原来的账单」')
    expect(document.activeElement).toBe(undo.element)
    expect(wrapper.get('.mutation-announcement').text()).toContain('5 秒内可撤销')
    await undo.trigger('click')
    await flushPromises()
    expect(api.restore).toHaveBeenCalledWith(1, 4)
    expect(wrapper.get('.transaction-notice').text()).toBe('已恢复「原来的账单」。')
    expect(document.activeElement).toBe(wrapper.get('[data-transaction-id="1"] button').element)
  })

  it('从最近删除确认恢复时使用列表中的版本，随后移除对应行', async () => {
    route.query = { status: 'deleted' }
    api.list.mockResolvedValueOnce({ ...page('已删账单'), content: [{ ...transaction(8), deletedAt: '2026-12-12', version: 6 }] })
      .mockResolvedValueOnce({ ...page('已删账单'), content: [] })
    const wrapper = mountView()
    await flushPromises()
    expect(api.list).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'deleted' }))
    await wrapper.get('.test-restore').trigger('click')
    expect(api.restore).not.toHaveBeenCalled()
    useConfirmHost().settle(true)
    await flushPromises()
    expect(api.restore).toHaveBeenCalledWith(8, 6)
    expect(wrapper.find('.test-restore').exists()).toBe(false)
  })

  it('keeps a pending deletion undo when another row is edited', async () => {
    api.list.mockResolvedValueOnce({ ...page('原来的账单'), content: [transaction(1), transaction(2)] })
    const wrapper = mountView()
    await flushPromises()
    await wrapper.get('[data-transaction-id="2"] .test-delete').trigger('click')
    useConfirmHost().settle(true)
    await flushPromises()
    await wrapper.get('[data-transaction-id="1"] button').trigger('click')
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const undo = wrapper.get('.transaction-notice button')
    expect(undo.attributes('aria-label')).toBe('撤销删除「账单2」')
    expect(wrapper.get('.transaction-notice').text()).toContain('交易记录已更新。')
    await undo.trigger('click')
    await flushPromises()
    expect(api.restore).toHaveBeenCalledWith(2, 4)
  })

  it('expires undo after five seconds without waiting for a delayed list refresh', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const wrapper = mountView()
    await flushPromises()
    const refresh = deferred<PageResponse<Transaction>>()
    api.list.mockReturnValueOnce(refresh.promise)
    await wrapper.get('.test-delete').trigger('click')
    useConfirmHost().settle(true)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(4999)
    expect(wrapper.find('.transaction-notice button').exists()).toBe(true)
    await vi.advanceTimersByTimeAsync(1)
    expect(wrapper.find('.transaction-notice').exists()).toBe(false)
    expect(wrapper.get('.mutation-announcement').text()).toBe('')
    refresh.resolve({ ...page('原来的账单'), content: [] })
    await flushPromises()
  })
})
