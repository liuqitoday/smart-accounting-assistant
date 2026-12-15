import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import router from './router'
import { loginDestination } from '@/utils/loginDestination'

vi.mock('@/stores/auth', () => ({ useAuthStore: () => ({ initialize: async () => {}, isAuthenticated: { value: true } }) }))
vi.mock('@/stores/ledger', () => ({ useLedgerStore: () => ({ state: { initialized: true, ledgers: [{ id: 1 }] } }) }))
vi.mock('@/views/DashboardView.vue', () => ({ default: {} }))
vi.mock('@/views/TransactionsView.vue', () => ({ default: {} }))

afterEach(() => {
  vi.restoreAllMocks()
  document.body.replaceChildren()
})

describe('transaction query navigation', () => {
  it('restores only protected app routes with their filters after login', () => {
    const target = '/transactions?startDate=2026-12-01&type=EXPENSE#list'
    expect(loginDestination(router, target)).toBe(target)
    for (const invalid of ['/login', '/unknown', '//example.com', 'https://example.com', ['/transactions']]) {
      expect(loginDestination(router, invalid)).toEqual({ name: 'dashboard' })
    }
  })
  it('leaves same-view pushes in place but honors browser scroll restoration', async () => {
    const from = router.resolve({ name: 'transactions' })
    const to = router.resolve({ name: 'transactions', query: { keyword: '午餐' } })
    const saved = { left: 0, top: 420 }
    expect(await router.options.scrollBehavior?.(to, from, null)).toBe(false)
    expect(await router.options.scrollBehavior?.(to, from, saved)).toEqual(saved)
    expect(await router.options.scrollBehavior?.(to, router.resolve({ name: 'dashboard' }), null)).toEqual({ left: 0, top: 0 })
  })

  it('keeps filter focus on query changes and focuses the page heading across views', async () => {
    document.body.innerHTML = '<main><h1>账单明细</h1><input aria-label="搜索" /></main>'
    const heading = document.querySelector('h1')!
    const input = document.querySelector('input')!
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => { callback(0); return 1 })
    await router.push({ name: 'dashboard' })
    await flushPromises()
    expect(document.activeElement).toBe(heading)
    await router.push({ name: 'transactions' })
    await flushPromises()
    expect(document.activeElement).toBe(heading)
    input.focus()
    await router.push({ name: 'transactions', query: { sort: 'asc' } })
    await flushPromises()
    expect(document.activeElement).toBe(input)
  })

  it('does not reclaim focus when a history entry returns to the same page URL', async () => {
    document.body.innerHTML = '<main><h1>智能记账</h1><button>手动记账</button></main>'
    const trigger = document.querySelector('button')!
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => { callback(0); return 1 })
    await router.push({ name: 'dashboard' })
    await flushPromises()
    trigger.focus()

    window.history.pushState({ ...window.history.state }, '')
    const afterHistory = vi.fn()
    const stop = router.afterEach(afterHistory)
    try {
      window.history.back()
      await vi.waitFor(() => expect(afterHistory).toHaveBeenCalledTimes(1))
      await flushPromises()
      expect(document.activeElement).toBe(trigger)
    } finally {
      stop()
    }
  })
})
