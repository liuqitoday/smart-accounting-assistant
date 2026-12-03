import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import ResultCard from './ResultCard.vue'
import type { AnalysisAggregateResult, AnalysisBreakdownResult, AnalysisQueryResult, AnalysisUnknownResult } from '@/types'

const charts = vi.hoisted(() => ({ options: vi.fn(), active: vi.fn(), hit: vi.fn() }))
vi.mock('chart.js', () => {
  class Chart {
    static register(): void {}
    data: { labels: string[]; datasets: { data: number[] }[] }
    constructor(_canvas: HTMLCanvasElement, configuration: { options: unknown; data: Chart['data'] }) {
      this.data = configuration.data
      charts.options(configuration.options)
    }
    destroy(): void {}
    update(): void {}
    render(): void {}
    getDatasetMeta() { return { data: this.data.datasets[0].data.map(() => ({ tooltipPosition: () => ({ x: 1, y: 1 }) })) } }
    getElementsAtEventForMode() { return charts.hit() ?? [] }
    setActiveElements(elements: unknown) { charts.active(elements) }
  }
  return {
    Chart,
    ArcElement: {},
    CategoryScale: {},
    DoughnutController: {},
    Legend: {},
    LinearScale: {},
    LineController: {},
    LineElement: {},
    PointElement: {},
    Tooltip: {},
  }
})

const period = { current: { start: '2026-08-01', end: '2026-08-25' } }

describe('ResultCard', () => {
  it('shows 标签关联占比 for V2 breakdown association share', () => {
    const card: AnalysisBreakdownResult = {
      kind: 'BREAKDOWN',
      title: '分类构成',
      metric: 'SUM',
      unit: 'CNY',
      transactionType: 'EXPENSE',
      period,
      filters: {},
      warnings: [{ code: 'ASSOCIATION_SHARE', message: '标签关联占比' }],
      associationShare: true,
      rows: [
        {
          id: 1,
          label: '餐饮',
          parentLabel: '生活',
          value: '120.00',
          count: 2,
          percentage: '60.00',
        },
      ],
    }
    const wrapper = mount(ResultCard, { props: { card } })
    expect(wrapper.text()).toContain('标签关联占比')
    expect(wrapper.text()).toContain('餐饮')
    expect(charts.options).toHaveBeenLastCalledWith(expect.objectContaining({ animation: false }))
  })

  it('links the legacy breakdown legend with its own chart, and clears stale selection on replacement', async () => {
    const card: AnalysisQueryResult = {
      queryType: 'GROUP_BY', title: '分类笔数', metric: 'COUNT', rows: [['餐饮', 3], ['交通', 2]], rowCount: 2
    }
    const wrapper = mount(ResultCard, { props: { card } })
    const [food, travel] = wrapper.findAll('.legend-button')
    expect(food.text()).toContain('3 笔')
    await food.trigger('pointerenter', { pointerType: 'mouse' })
    expect(food.classes()).toContain('is-chart-active')
    expect(charts.active).toHaveBeenLastCalledWith([{ datasetIndex: 0, index: 0 }])
    await food.trigger('pointerleave', { pointerType: 'mouse' })

    charts.hit.mockReturnValueOnce([{ index: 1 }])
    wrapper.get('canvas').element.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }))
    await flushPromises()
    expect(travel.attributes('aria-pressed')).toBe('true')
    expect(charts.active).toHaveBeenLastCalledWith([{ datasetIndex: 0, index: 1 }])

    await wrapper.setProps({ card: { ...card, rows: [['餐饮', 5]], rowCount: 1 } })
    expect(wrapper.findAll('.legend-button')).toHaveLength(1)
    expect(food.attributes('aria-pressed')).toBe('false')
    expect(charts.active).toHaveBeenLastCalledWith([])
  })

  it('renders V2 aggregate with named values', () => {
    const card: AnalysisAggregateResult = {
      kind: 'AGGREGATE',
      title: '本月支出',
      metric: 'SUM',
      unit: 'CNY',
      transactionType: 'EXPENSE',
      period,
      filters: {},
      warnings: [],
      values: { value: '3280.5', count: 12 },
    }
    const wrapper = mount(ResultCard, { props: { card } })
    expect(wrapper.text()).toContain('本月支出')
    expect(wrapper.text()).toContain('¥3,280.50')
    expect(wrapper.text()).toContain('2026-08-01 ~ 2026-08-25')
    expect(wrapper.text()).toContain('支出')
    expect(wrapper.text()).toContain('查看明细')
  })

  it('shows a visible warning for UNKNOWN kind instead of a blank card', () => {
    const card: AnalysisUnknownResult = {
      kind: 'UNKNOWN',
      title: '',
      metric: 'SUM',
      unit: 'CNY',
      transactionType: null,
      period,
      filters: {},
      warnings: [{ code: 'UNKNOWN_KIND', message: '无法展示该结果类型' }],
      originalKind: 'UNKNOWN_KIND',
      raw: { kind: 'UNKNOWN_KIND' },
    }
    const wrapper = mount(ResultCard, { props: { card } })
    expect(wrapper.text().trim().length).toBeGreaterThan(0)
    expect(wrapper.text()).toMatch(/无法展示|不支持|未知/)
    expect(wrapper.text()).not.toContain('查看明细')
  })
})
