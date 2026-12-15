import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { h, KeepAlive, ref } from 'vue'

const api = vi.hoisted(() => ({ summary: vi.fn(), byCategory: vi.fn(), dailyTrend: vi.fn(), trend: vi.fn(), topExpenses: vi.fn() }))
const charts = vi.hoisted(() => ({ created: vi.fn(), updated: vi.fn(), destroyed: vi.fn(), active: vi.fn(), hit: vi.fn() }))
vi.mock('@/api', () => ({ statisticsApi: api, transactionsApi: { capabilities: async () => ({ textParsingEnabled: false }) } }))
vi.mock('chart.js', () => {
  class Chart {
    static register(): void {}
    canvas: unknown
    data: { labels: unknown[]; datasets: { data: unknown[]; backgroundColor?: unknown }[] }
    constructor(canvas: unknown, config: { data: Chart['data'] }) { this.canvas = canvas; this.data = config.data; charts.created(config) }
    destroy() { charts.destroyed() }
    update(mode: string) { charts.updated(mode) }
    resize(): void {}
    render(): void {}
    getDatasetMeta() { return { data: this.data.datasets[0].data.map(() => ({ tooltipPosition: () => ({ x: 1, y: 1 }) })) } }
    getElementsAtEventForMode() { return charts.hit() ?? [] }
    setActiveElements(elements: unknown) { charts.active(elements) }
  }
  return { Chart, ArcElement: {}, BarController: {}, BarElement: {}, CategoryScale: {}, DoughnutController: {}, Legend: {}, LinearScale: {}, LineController: {}, LineElement: {}, PointElement: {}, Tooltip: {} }
})
import StatisticsView from './StatisticsView.vue'
const stubs = {
  PageHeader: { template: '<div />' },
  RouterLink: { props: ['to'], template: '<a :data-target="JSON.stringify(to)"><slot /></a>' },
  MessageBanner: { template: '<div />' },
  StatDelta: { template: '<span />' }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (error: Error) => void
  const promise = new Promise<T>((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
const summary = { totalIncome: 1000, totalExpense: 200, balance: 800, transactionCount: 3 }
const category = [{ categoryId: 1, categoryName: '餐饮', amount: 200, percentage: 100, transactionCount: 3 }]
const trend = [{ month: '2026-11-10', income: 1000, expense: 200, balance: 800 }]
const expenses = [{ id: 1, amount: 88, description: '晚餐', transactionDate: '2026-11-10', type: 'EXPENSE' }]
const summaryValues = ['¥1,000.00', '¥200.00', '¥800.00', '3']
function mountView() { return mount(StatisticsView, { global: { stubs } }) }
async function tap(element: Element) {
  element.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }))
  await flushPromises()
}

enableAutoUnmount(afterEach)
beforeEach(() => {
  vi.clearAllMocks()
  charts.hit.mockReset()
  api.summary.mockReset().mockResolvedValue(summary)
  api.byCategory.mockReset().mockResolvedValue(category)
  api.dailyTrend.mockReset().mockResolvedValue(trend)
  api.trend.mockReset().mockResolvedValue(trend)
  api.topExpenses.mockReset().mockResolvedValue(expenses)
})

describe('StatisticsView summary entry motion', () => {
  it('rolls in the first available summary with full values for assistive technology', async () => {
    const pending = deferred<typeof summary>()
    api.summary.mockReturnValueOnce(pending.promise)
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.find('.number-roll-glyph').exists()).toBe(false)

    pending.resolve(summary)
    await flushPromises()
    expect(wrapper.findAll('.number-roll-readable').map(node => node.text())).toEqual(summaryValues)
    const amount = wrapper.get('.stat-value.positive')
    const visual = amount.get('[aria-hidden="true"]')
    expect(visual.findAll('.number-roll-glyph').map(node => node.text()).join('')).toBe(summaryValues[0])
    await visual.findAll('.number-roll-glyph').at(-1)!.trigger('animationend')
    expect(amount.text()).toBe(summaryValues[0])
    expect(amount.find('.number-roll-glyph').exists()).toBe(false)
  })

  it('rolls again on a cached page return, but not on later period or background updates', async () => {
    const showStatistics = ref(true)
    const wrapper = mount({
      setup: () => () => h(KeepAlive, null, () => showStatistics.value ? h(StatisticsView) : h('div'))
    }, { global: { stubs } })
    await flushPromises()
    const amount = wrapper.get('.stat-value.positive').element
    await wrapper.get('.stat-value.positive').findAll('.number-roll-glyph').at(-1)!.trigger('animationend')

    api.summary.mockResolvedValueOnce({ ...summary, totalIncome: 6000 })
    await wrapper.get('#period-tab-last_3_months').trigger('click')
    await flushPromises()
    expect(wrapper.get('.stat-value.positive').element).toBe(amount)
    expect(amount.textContent).toBe('¥6,000.00')

    api.summary.mockResolvedValue({ ...summary, totalIncome: 7000 })
    window.dispatchEvent(new Event('app:data-changed'))
    await flushPromises()
    expect(amount.textContent).toBe('¥7,000.00')

    showStatistics.value = false
    await flushPromises()
    expect(wrapper.find('.stat-value').exists()).toBe(false)
    showStatistics.value = true
    await flushPromises()
    expect(wrapper.get('.stat-value.positive').element).toBe(amount)
    expect(wrapper.get('.stat-value.positive .number-roll-readable').text()).toBe('¥7,000.00')
  })

  it('shows exact values immediately for reduced motion', async () => {
    vi.stubGlobal('matchMedia', vi.fn(query => ({ matches: query === '(prefers-reduced-motion: reduce)' })))
    try {
      const wrapper = mountView()
      await flushPromises()
      expect(wrapper.findAll('.stat-value').map(node => node.text())).toEqual(summaryValues)
      expect(wrapper.find('.number-roll-glyph').exists()).toBe(false)
    } finally {
      vi.unstubAllGlobals()
    }
  })
})

describe('StatisticsView category chart selection', () => {
  it('自定义日期仅在应用后统一更新图表与明细，长区间按月汇总', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.get('#period-tab-custom').trigger('click')
    const [start, end] = wrapper.findAll('.custom-range input')
    await start.setValue('2024-02-29')
    await end.setValue('2024-02-28')
    expect(wrapper.get('.custom-range button').attributes('disabled')).toBeDefined()
    expect(api.summary).toHaveBeenCalledTimes(1)
    const range = { startDate: '2024-02-29', endDate: '2024-03-01' }
    api.summary.mockResolvedValue({ ...summary, periodStart: range.startDate, periodEnd: range.endDate })
    await end.setValue(range.endDate)
    await wrapper.get('.custom-range').trigger('submit')
    await flushPromises()
    expect(api.summary).toHaveBeenLastCalledWith(range)
    expect(api.dailyTrend).toHaveBeenLastCalledWith(range)
    expect(api.byCategory).toHaveBeenLastCalledWith(range, 'EXPENSE')
    expect(api.topExpenses).toHaveBeenLastCalledWith(range)
    expect(JSON.parse(wrapper.get('.category-link').attributes('data-target')).query).toMatchObject(range)
    await end.setValue('2024-11-10')
    await wrapper.get('.custom-range').trigger('submit')
    await flushPromises()
    expect(api.trend).toHaveBeenLastCalledWith({ ...range, endDate: '2024-11-10' })
  })

  it('选择上月后分类明细与汇总使用相同日期范围', async () => {
    api.summary.mockResolvedValue({ ...summary, periodStart: '2026-10-01', periodEnd: '2026-10-31' })
    const wrapper = mountView()
    await flushPromises()
    await wrapper.get('#period-tab-last_month').trigger('click')
    await flushPromises()
    expect(api.dailyTrend).toHaveBeenLastCalledWith('last_month')
    expect(JSON.parse(wrapper.get('.category-link').attributes('data-target'))).toEqual({
      name: 'transactions', query: { startDate: '2026-10-01', endDate: '2026-10-31', type: 'EXPENSE', categoryId: '1' }
    })
  })

  const transportation = { categoryId: 4, categoryName: '交通', amount: 50, percentage: 20, transactionCount: 2 }
  const categoryRows = [...category, transportation]

  it('previews the matching category in both directions and allows keyboard focus and dismissal', async () => {
    api.byCategory.mockResolvedValue(categoryRows)
    const wrapper = mount(StatisticsView, { attachTo: document.body, global: { stubs } })
    await flushPromises()
    const canvas = wrapper.get('#category-chart-panel canvas')
    const [food, travel] = wrapper.findAll('.category-row')

    await food.trigger('pointerenter', { pointerType: 'mouse' })
    expect(food.classes()).toContain('is-chart-active')
    expect(food.get('button').attributes('aria-pressed')).toBe('false')
    expect(charts.active).toHaveBeenLastCalledWith([{ datasetIndex: 0, index: 0 }])
    await food.trigger('pointerleave', { pointerType: 'mouse' })
    expect(food.classes()).not.toContain('is-chart-active')

    charts.hit.mockReturnValue([{ index: 1 }])
    await canvas.trigger('pointermove', { pointerType: 'mouse' })
    expect(travel.classes()).toContain('is-chart-active')
    expect(charts.active).toHaveBeenLastCalledWith([{ datasetIndex: 0, index: 1 }])
    await canvas.trigger('pointerleave', { pointerType: 'mouse' })
    expect(travel.classes()).not.toContain('is-chart-active')

    const control = food.get('button')
    control.element.focus()
    await flushPromises()
    expect(document.activeElement).toBe(control.element)
    expect(food.classes()).toContain('is-chart-active')
    await canvas.trigger('pointermove', { pointerType: 'mouse' })
    expect(travel.classes()).toContain('is-chart-active')
    await canvas.trigger('pointerleave', { pointerType: 'mouse' })
    expect(food.classes()).toContain('is-chart-active')
    expect(charts.active).toHaveBeenLastCalledWith([{ datasetIndex: 0, index: 0 }])
    await control.trigger('keydown.esc')
    expect(food.classes()).not.toContain('is-chart-active')
    expect(charts.active).toHaveBeenLastCalledWith([])
  })

  it('toggles taps, preserves the selected category through reordering, and clears when the result changes', async () => {
    api.byCategory.mockResolvedValue(categoryRows)
    const wrapper = mountView()
    await flushPromises()
    const canvas = wrapper.get('#category-chart-panel canvas')
    const [food, travel] = wrapper.findAll('.category-row')
    await food.trigger('pointerenter', { pointerType: 'touch' })
    expect(food.classes()).not.toContain('is-chart-active')
    await tap(food.get('button').element)
    expect(food.get('button').attributes('aria-pressed')).toBe('true')

    charts.hit.mockReturnValue([{ index: 1 }])
    await tap(canvas.element)
    expect(food.get('button').attributes('aria-pressed')).toBe('false')
    expect(travel.get('button').attributes('aria-pressed')).toBe('true')
    await tap(canvas.element)
    expect(travel.classes()).not.toContain('is-chart-active')
    expect(charts.active).toHaveBeenLastCalledWith([])
    await tap(travel.get('button').element)

    api.byCategory.mockResolvedValue([transportation, ...category])
    window.dispatchEvent(new Event('app:data-changed'))
    await flushPromises()
    expect(travel.get('button').attributes('aria-pressed')).toBe('true')
    expect(charts.active).toHaveBeenLastCalledWith([{ datasetIndex: 0, index: 0 }])

    await wrapper.get('#category-tab-income').trigger('click')
    await flushPromises()
    expect(travel.get('button').attributes('aria-pressed')).toBe('false')
    expect(charts.active).toHaveBeenLastCalledWith([])
  })
})

describe('StatisticsView independent loading', () => {
  it('renders completed modules while another request is still pending, with a local retry on failure', async () => {
    const slow = deferred<typeof category>()
    api.byCategory.mockReturnValueOnce(slow.promise)
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.text()).toContain('1,000.00')
    expect(wrapper.text()).toContain('晚餐')
    expect(wrapper.findAll('canvas')).toHaveLength(1)
    slow.reject(new Error('unavailable'))
    await flushPromises()
    expect(wrapper.text()).toContain('分类统计加载失败')
    expect(wrapper.text()).toContain('晚餐')
    await wrapper.findAll('button').find(button => button.text() === '重试分类')!.trigger('click')
    await flushPromises()
    expect(wrapper.findAll('canvas')).toHaveLength(2)
    expect(wrapper.text()).not.toContain('分类统计加载失败')
    expect(api.summary).toHaveBeenCalledTimes(1)
  })

  it('keeps charts mounted while refreshing and updates existing instances', async () => {
    const wrapper = mountView()
    await flushPromises()
    const canvas = wrapper.findAll('canvas').map(node => node.element)
    const statusAreas = wrapper.findAll('.stats-status').map(node => node.element)
    const amount = wrapper.get('.stat-value.negative').element
    const nextSummary = deferred<typeof summary>()
    const nextCategories = deferred<typeof category>()
    const nextTrend = deferred<typeof trend>()
    api.summary.mockReturnValueOnce(nextSummary.promise)
    api.byCategory.mockReturnValueOnce(nextCategories.promise)
    api.dailyTrend.mockReturnValueOnce(nextTrend.promise)
    window.dispatchEvent(new Event('app:data-changed'))
    await flushPromises()
    expect(wrapper.findAll('canvas').map(node => node.element)).toEqual(canvas)
    expect(wrapper.findAll('.stats-status').map(node => node.element)).toEqual(statusAreas)
    expect(charts.destroyed).not.toHaveBeenCalled()
    nextSummary.resolve({ ...summary, totalExpense: 250 })
    nextCategories.resolve([{ ...category[0], amount: 250 }])
    nextTrend.resolve([{ ...trend[0], expense: 250 }])
    await flushPromises()
    expect(wrapper.get('.stat-value.negative').element).toBe(amount)
    expect(amount.textContent).toBe('¥250.00')
    expect(charts.created).toHaveBeenCalledTimes(2)
    expect(charts.updated).toHaveBeenCalledTimes(2)
    expect(charts.updated).toHaveBeenCalledWith('none')
    expect(charts.destroyed).not.toHaveBeenCalled()
  })

  it('labels each module by the period of its visible result, including on failure', async () => {
    const wrapper = mountView()
    await flushPromises()
    const nextSummary = deferred<typeof summary>()
    const nextCategory = deferred<typeof category>()
    const nextTrend = deferred<typeof trend>()
    const nextExpenses = deferred<typeof expenses>()
    api.summary.mockReturnValueOnce(nextSummary.promise)
    api.byCategory.mockReturnValueOnce(nextCategory.promise)
    api.trend.mockReturnValueOnce(nextTrend.promise)
    api.topExpenses.mockReturnValueOnce(nextExpenses.promise)
    await wrapper.get('#period-tab-last_3_months').trigger('click')
    expect(wrapper.get('#period-tab-last_3_months').attributes('aria-selected')).toBe('true')
    expect(wrapper.get('#statistics-period-panel').attributes('aria-labelledby')).toBe('statistics-summary-context')
    expect(wrapper.get('#statistics-summary-context').text()).toBe('本月汇总')
    expect(wrapper.get('#statistics-category-context').text()).toBe('本月 · 支出分类')
    expect(wrapper.get('.top-expenses-section h2').text()).toBe('本月大额支出')
    expect(wrapper.findAll('canvas')[1].attributes('aria-label')).toMatch(/^本月每日趋势。2026-11-10/)
    expect(wrapper.findAll('.chart-grid h2')[1].text()).toBe('本月每日趋势')

    nextSummary.resolve({ ...summary, totalIncome: 6000 })
    nextCategory.resolve([])
    nextTrend.reject(new Error('unavailable'))
    nextExpenses.resolve([{ ...expenses[0], description: '商旅' }])
    await flushPromises()
    expect(wrapper.get('#statistics-summary-context').text()).toBe('近 3 月汇总')
    expect(wrapper.get('.stat-value.positive').text()).toBe('¥6,000.00')
    expect(wrapper.get('#statistics-category-context').text()).toBe('近 3 月 · 支出分类')
    expect(wrapper.get('#category-chart-panel .empty-state').text()).toContain('暂无分类统计')
    expect(wrapper.get('.top-expenses-section h2').text()).toBe('近 3 月大额支出')
    expect(wrapper.get('.rank-desc').text()).toBe('商旅')
    const previousTrendCanvas = wrapper.get('canvas').element
    expect(wrapper.get('canvas').attributes('aria-label')).toMatch(/^本月每日趋势。2026-11-10/)
    expect(wrapper.findAll('.chart-grid h2')[1].text()).toBe('本月每日趋势')
    expect(wrapper.get('[role="alert"]').text()).toBe('趋势更新失败')

    api.trend.mockResolvedValueOnce([{ month: '2026-11', income: 6000, expense: 88, balance: 5912 }])
    await wrapper.findAll('button').find(button => button.text() === '重试趋势')!.trigger('click')
    await flushPromises()
    expect(api.trend).toHaveBeenLastCalledWith(3)
    expect(wrapper.findAll('.chart-grid h2')[1].text()).toBe('近 3 月趋势')
    expect(wrapper.get('canvas').attributes('aria-label')).toMatch(/^近 3 月趋势。2026-11：/)
    expect(wrapper.get('canvas').element).toBe(previousTrendCanvas)
    expect(charts.created).toHaveBeenLastCalledWith(expect.objectContaining({
      type: 'line', options: expect.objectContaining({ animation: false })
    }))
  })

  it('keeps a category chart and table labeled for the displayed type until new data is ready', async () => {
    const wrapper = mountView()
    await flushPromises()
    const panel = wrapper.get('#category-chart-panel')
    const chart = panel.get('canvas').element
    const nextCategory = deferred<typeof category>()
    api.byCategory.mockReturnValueOnce(nextCategory.promise)
    await wrapper.get('#category-tab-income').trigger('click')
    expect(wrapper.get('#category-tab-income').attributes('aria-selected')).toBe('true')
    expect(panel.attributes('aria-labelledby')).toBe('statistics-category-context')
    expect(panel.get('#statistics-category-context').text()).toBe('本月 · 支出分类')
    expect(panel.get('canvas').attributes('aria-label')).toMatch(/^本月 · 支出分类构成。餐饮/)
    expect(panel.get('tbody').text()).toContain('餐饮')
    expect(panel.get('[role="status"]').text()).toBe('正在更新…')

    nextCategory.reject(new Error('unavailable'))
    await flushPromises()
    expect(panel.get('[role="alert"]').text()).toBe('分类更新失败')
    expect(panel.get('canvas').attributes('aria-label')).toMatch(/^本月 · 支出分类构成。餐饮/)
    api.byCategory.mockResolvedValueOnce([{ ...category[0], categoryId: 2, categoryName: '工资', amount: 1000 }])
    await panel.get('.stats-status button').trigger('click')
    await flushPromises()
    expect(api.byCategory).toHaveBeenLastCalledWith('current_month', 'INCOME')
    expect(panel.get('#statistics-category-context').text()).toBe('本月 · 收入分类')
    expect(panel.get('canvas').attributes('aria-label')).toMatch(/^本月 · 收入分类构成。工资/)
    expect(panel.get('tbody').text()).toContain('工资')
    expect(panel.get('canvas').element).toBe(chart)
    expect(charts.created).toHaveBeenCalledTimes(2)
    expect(charts.destroyed).not.toHaveBeenCalled()
  })

  it('ignores an older period response that completes after the latest period', async () => {
    const wrapper = mountView()
    await flushPromises()
    const older = deferred<typeof summary>()
    const newer = deferred<typeof summary>()
    api.summary.mockReturnValueOnce(older.promise).mockReturnValueOnce(newer.promise)
    await wrapper.find('#period-tab-last_3_months').trigger('click')
    await wrapper.find('#period-tab-last_6_months').trigger('click')
    newer.resolve({ ...summary, totalIncome: 6000 })
    await flushPromises()
    older.resolve({ ...summary, totalIncome: 3000 })
    await flushPromises()
    expect(wrapper.text()).toContain('6,000.00')
    expect(wrapper.text()).not.toContain('3,000.00')
    expect(wrapper.find('#period-tab-last_6_months').attributes('aria-selected')).toBe('true')
  })
})
