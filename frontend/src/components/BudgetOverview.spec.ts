import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { budgetsApi, categoriesApi } from '@/api'
import { ApiError } from '@/api/http'
import { useLedgerStore } from '@/stores/ledger'
import type { Ledger, MonthlyBudget } from '@/types'
import BudgetOverview from './BudgetOverview.vue'

const total = { amount: '100.00', spent: '80.00', pending: '8.00', remaining: '20.00', daily: '1.25', percent: 80 }
const budget: MonthlyBudget = {
  month: '2026-12', previousMonth: '2026-11', today: '2026-12-16', endDate: '2026-12-31', daysLeft: 16,
  version: 2, hasPrevious: true, total,
  categories: [{ ...total, categoryId: 12, name: '食品酒水', amount: '80.00', percent: 100, remaining: '0.00' }]
}
const wrappers: ReturnType<typeof mount>[] = []

async function render() {
  const wrapper = mount(BudgetOverview, { global: { stubs: {
    RouterLink: { props: ['to'], template: '<a :data-start="to.query.startDate" :data-end="to.query.endDate"><slot /></a>' },
    UiModal: { template: '<section><slot /></section>' }
  } } })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  useLedgerStore().state.activeLedger = { id: 1, name: '家庭账本', myRole: 'OWNER' } as Ledger
  vi.spyOn(budgetsApi, 'get').mockResolvedValue(budget)
  vi.spyOn(budgetsApi, 'save').mockResolvedValue({ version: 3 })
  vi.spyOn(categoriesApi, 'list').mockResolvedValue([{ id: 12, name: '食品酒水', type: 'EXPENSE', level: 1 }])
})

afterEach(() => {
  wrappers.splice(0).forEach(wrapper => wrapper.unmount())
  vi.restoreAllMocks()
})

describe('首页预算', () => {
  it('只读成员可以核对实际和待发生支出，分类满额时提示', async () => {
    useLedgerStore().state.activeLedger!.myRole = 'VIEWER'
    const wrapper = await render()
    expect(wrapper.find('.manage').exists()).toBe(false)
    expect(wrapper.text()).toContain('1 项已用完或超支')
    expect(wrapper.get('.progress-link').classes()).toContain('warning')
    expect(wrapper.get('.progress-link').attributes('data-end')).toBe('2026-12-16')
    expect(wrapper.get('.pending').attributes('data-start')).toBe('2026-12-17')
    await wrapper.get('.toggle').trigger('click')
    expect(wrapper.text()).toContain('预算已用完')
  })

  it('沿用上月只填金额，按当前月份和版本保存', async () => {
    vi.mocked(budgetsApi.get).mockResolvedValueOnce({ ...budget, version: 0, total: null, categories: [] })
    const wrapper = await render()
    await wrapper.get('.manage').trigger('click')
    await flushPromises()
    await wrapper.get('.copy').trigger('click')
    await flushPromises()
    expect(budgetsApi.get).toHaveBeenCalledWith('2026-11')
    expect(budgetsApi.save).not.toHaveBeenCalled()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(budgetsApi.save).toHaveBeenCalledWith({ month: '2026-12', expectedVersion: 0, total: '100.00', categories: [{ categoryId: 12, amount: '80.00' }] })
    expect(wrapper.text()).toContain('预算已保存')
  })

  it('协作冲突后保留输入，禁止直接覆盖', async () => {
    vi.mocked(budgetsApi.save).mockRejectedValue(new ApiError('请核对最新版本', 409))
    const wrapper = await render()
    await wrapper.get('.manage').trigger('click')
    await flushPromises()
    await wrapper.get('#budget-total').setValue('130.55')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('放弃输入，加载最新版本')
    expect(wrapper.get<HTMLInputElement>('#budget-total').element.value).toBe('130.55')
    expect(wrapper.get('[type=submit]').attributes('disabled')).toBeDefined()
  })
})
