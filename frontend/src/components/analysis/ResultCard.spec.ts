import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import ResultCard from './ResultCard.vue'
import type { AnalysisAggregateResult, AnalysisBreakdownResult, AnalysisQueryResult, AnalysisTrendResult, AnalysisUnknownResult } from '@/types'

const charts = vi.hoisted(() => ({ data: vi.fn(), options: vi.fn(), active: vi.fn(), hit: vi.fn() }))
vi.mock('chart.js', () => {
  class Chart {
    static register(): void {}
    data: { labels: string[]; datasets: { data: number[] }[] }
    constructor(_canvas: HTMLCanvasElement, configuration: { options: unknown; data: Chart['data'] }) {
      this.data = configuration.data
      charts.data(configuration.data)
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
  it('趋势图和读屏文案对笔数、均值、总额使用同一指标', async () => {
    const card: AnalysisTrendResult = {
      kind: 'TREND', title: '趋势', metric: 'COUNT', unit: 'COUNT', transactionType: 'EXPENSE',
      period, filters: {}, warnings: [], points: [{ period: '8月', count: 2, income: 0, expense: 50, value: 2 }]
    }
    const wrapper = mount(ResultCard, { props: { card } })
    const datasets = () => charts.data.mock.calls.at(-1)![0].datasets
    expect(datasets()).toMatchObject([{ label: '支出笔数', data: [2] }])
    expect(wrapper.get('canvas').attributes('aria-label')).toContain('支出笔数 2 笔')
    expect(charts.options.mock.calls.at(-1)![0].scales.y.ticks.callback(2)).toBe('2 笔')
    await wrapper.setProps({ card: { ...card, metric: 'AVG', unit: 'CNY', points: [{ ...card.points[0], value: 25 }] } })
    expect(datasets()).toMatchObject([{ label: '支出笔均金额', data: [25] }])
    expect(wrapper.get('canvas').attributes('aria-label')).toContain('¥25.00')
    const sum: AnalysisTrendResult = { ...card, metric: 'SUM', unit: 'CNY', points: [{ ...card.points[0], value: 50 }] }
    await wrapper.setProps({ card: sum })
    expect(datasets()).toMatchObject([{ label: '支出总额', data: [50] }])
    await wrapper.setProps({ card: { ...sum, transactionType: null } })
    expect(datasets()).toMatchObject([{ label: '收入', data: [0] }, { label: '支出', data: [50] }])
  })

  it('分类只列前几项时补上其余总额，笔均金额不画占比图', async () => {
    const card: AnalysisBreakdownResult = {
      kind: 'BREAKDOWN', title: '分类', metric: 'SUM', unit: 'CNY', transactionType: 'EXPENSE',
      period, filters: {}, warnings: [], associationShare: false, total: '100.01',
      rows: [{ label: '交通', value: 60, percentage: 60, count: 1 }]
    }
    const wrapper = mount(ResultCard, { props: { card } })
    expect(wrapper.text()).toContain('其余合计¥40.01')
    await wrapper.setProps({ card: { ...card, metric: 'AVG' } })
    expect(wrapper.find('canvas').exists()).toBe(false)
    expect(wrapper.text()).toContain('笔均 ¥60.00')
  })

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
