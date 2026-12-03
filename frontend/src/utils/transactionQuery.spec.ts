import { describe, expect, it } from 'vitest'
import type { LocationQuery } from 'vue-router'
import {
  filtersFromAnalysisResult,
  hydrateFiltersFromQuery,
  normalizedQueryKey,
  toTransactionQuery
} from './transactionQuery'
import type { AnalysisResultV2 } from '@/types'

describe('交易筛选与 URL 的往返', () => {
  it('完整筛选条件往返后保持不变', () => {
    const filters = {
      startDate: '2026-11-01',
      endDate: '2026-11-30',
      type: 'EXPENSE' as const,
      categoryId: 554619516733,
      accountId: 7,
      tagIds: [3, 1, 2],
      keyword: '午餐',
      merchant: '食堂',
      minAmount: '10.50',
      maxAmount: '99'
    }
    const query = toTransactionQuery(filters) as LocationQuery
    const hydrated = hydrateFiltersFromQuery(query)
    expect(hydrated).toMatchObject({
      type: 'EXPENSE',
      startDate: '2026-11-01',
      endDate: '2026-11-30',
      categoryId: 554619516733,
      accountId: 7,
      tagIds: [3, 1, 2],
      keyword: '午餐',
      merchant: '食堂',
      minAmount: '10.50',
      maxAmount: '99'
    })
  })

  it('空值与非法值被丢弃而不是写入 URL', () => {
    const query = toTransactionQuery({
      type: '',
      startDate: '',
      categoryId: 0,
      accountId: -1,
      tagIds: [0, 2, Number.NaN as unknown as number],
      keyword: '',
      minAmount: '',
      maxAmount: null as unknown as string
    }) as LocationQuery
    expect(query).toEqual({ tagIds: ['2'] })
    expect(hydrateFiltersFromQuery({ categoryId: 'abc', accountId: '0', type: 'NOPE' })).toMatchObject({
      type: '',
      categoryId: undefined,
      accountId: undefined
    })
  })

  it('标签顺序不影响查询键，内容变化才影响', () => {
    const a = normalizedQueryKey({ tagIds: ['2', '1'] } as LocationQuery)
    const b = normalizedQueryKey({ tagIds: ['1', '2'] } as LocationQuery)
    expect(a).toBe(b)
    expect(a).not.toBe(normalizedQueryKey({ tagIds: ['1', '3'] } as LocationQuery))
    expect(normalizedQueryKey({ keyword: '午餐' })).not.toBe(normalizedQueryKey({ keyword: '晚餐' }))
  })

  it('从分析结果跳转时只带可解释的筛选条件', () => {
    const card = {
      kind: 'TRANSACTIONS',
      title: '本月支出',
      metric: 'SUM',
      unit: 'CNY',
      transactionType: 'EXPENSE',
      period: { current: { start: '2026-11-01', end: '2026-11-30' } },
      filters: { categoryId: 8, accountId: null, tagIds: [2], keyword: '咖啡', merchant: null, minAmount: '5.00', maxAmount: null },
      warnings: [],
      values: { totalCount: 0, displayedCount: 1, detailsOmitted: false },
      transactions: []
    } as unknown as AnalysisResultV2
    expect(filtersFromAnalysisResult(card)).toEqual({
      startDate: '2026-11-01',
      endDate: '2026-11-30',
      type: 'EXPENSE',
      categoryId: 8,
      accountId: undefined,
      tagIds: [2],
      keyword: '咖啡',
      merchant: undefined,
      minAmount: '5.00',
      maxAmount: undefined
    })
  })
})