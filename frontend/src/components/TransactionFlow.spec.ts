import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { Transaction } from '@/types'
import TransactionFlow from './TransactionFlow.vue'

const animate = vi.fn().mockReturnValue({ finished: Promise.resolve() })
const animateDescriptor = Object.getOwnPropertyDescriptor(Element.prototype, 'animate')

function transaction(id: number): Transaction {
  return { id, amount: 22, type: 'EXPENSE', category: '餐饮', description: `账单${id}`, transactionDate: '2026-11-10' } as Transaction
}

function mountFlow() {
  return mount(TransactionFlow, { props: { transactions: [transaction(1), transaction(2)] }, global: { stubs: { TransitionGroup: false } } })
}

enableAutoUnmount(afterEach)
beforeEach(() => {
  animate.mockClear()
  Object.defineProperty(Element.prototype, 'animate', { configurable: true, value: animate })
  vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({ matches: false }))
})
afterEach(() => {
  if (animateDescriptor) Object.defineProperty(Element.prototype, 'animate', animateDescriptor)
  else Reflect.deleteProperty(Element.prototype, 'animate')
  vi.unstubAllGlobals()
})

describe('TransactionFlow localized motion', () => {
  it('uses server totals across pages and labels them as filtered full-day totals', async () => {
    const flow = mountFlow()
    await flow.setProps({ transactions: [transaction(3)], daySummaries: { '2026-11-10': { income: 0, expense: 21 } } })
    expect(flow.get('.flow-day-sums').text()).toContain('当日匹配')
    expect(flow.get('.flow-day-sums').text()).toContain('21.00')
  })

  it('marks only the edited article, not its group, without replacing the row element', async () => {
    const flow = mountFlow()
    const row = flow.get('[data-transaction-id="1"]').element
    await flow.setProps({ transactions: [{ ...transaction(1), description: '已编辑' }, transaction(2)], editedRowId: 1 })
    expect(flow.findAll('[data-row-edited]').map(element => element.element)).toEqual([row])
    expect(flow.get('[data-row-edited]').text()).toContain('已编辑')
    await flow.setProps({ editedRowId: null })
    expect(flow.find('[data-row-edited]').exists()).toBe(false)
    expect(animate).not.toHaveBeenCalled()
  })

  it('animates only a confirmed removal and restore, never ordinary list replacement', async () => {
    const flow = mountFlow()
    await flow.setProps({ rowMotion: { id: 1, kind: 'remove' } })
    await flow.setProps({ transactions: [transaction(2)] })
    await flushPromises()
    expect(animate).toHaveBeenCalledTimes(1)
    expect(flow.find('[data-transaction-id="1"]').exists()).toBe(false)
    await flow.setProps({ transactions: [transaction(1), transaction(2)], rowMotion: { id: 1, kind: 'restore' } })
    await flushPromises()
    expect(animate).toHaveBeenCalledTimes(2)
    await flow.setProps({ transactions: [transaction(3)], rowMotion: null })
    expect(animate).toHaveBeenCalledTimes(2)
  })

  it('skips animation if reduced motion is requested, including a whole date group leaving', async () => {
    vi.mocked(window.matchMedia).mockReturnValue({ matches: true } as MediaQueryList)
    const flow = mountFlow()
    await flow.setProps({ transactions: [transaction(1)], rowMotion: { id: 1, kind: 'remove' } })
    await flow.setProps({ transactions: [] })
    expect(flow.find('.flow-group').exists()).toBe(false)
    expect(animate).not.toHaveBeenCalled()
  })
})
