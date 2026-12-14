import { describe, expect, it } from 'vitest'
import {
  buildRecurringBillPayload,
  dueRecurringBillCount,
  recurringBillStatus,
  recurringBillStatusLabel,
  validateRecurringBillForm,
  type RecurringBillFormState
} from './recurringBill'
import type { RecurringBill } from '@/types'

function form(overrides: Partial<RecurringBillFormState> = {}): RecurringBillFormState {
  return {
    name: '房租',
    enabled: true,
    amount: '3000',
    type: 'EXPENSE',
    description: '每月房租',
    categoryId: 1,
    accountId: 2,
    counterAccountId: '',
    parsedMerchant: '',
    relatedUser: '',
    note: '',
    dayOfMonth: 5,
    startDate: '2026-01-05',
    endDate: '',
    ...overrides
  }
}

describe('周期账单表单规则', () => {
  it('校验顺序与文案固定', () => {
    expect(validateRecurringBillForm(form())).toBeNull()
    expect(validateRecurringBillForm(form({ name: '' }))).toBe('请填写名称、金额和描述。')
    expect(validateRecurringBillForm(form({ description: '' }))).toBe('请填写名称、金额和描述。')
    expect(validateRecurringBillForm(form({ amount: '0' }))).toBe('请填写名称、金额和描述。')
    expect(validateRecurringBillForm(form({ categoryId: '' }))).toBe('请填写分类。')
    expect(validateRecurringBillForm(form({ dayOfMonth: 0 }))).toBe('每月生成日必须在 1-31 之间。')
    expect(validateRecurringBillForm(form({ dayOfMonth: 32 }))).toBe('每月生成日必须在 1-31 之间。')
  })

  it('转账规则优先于分类规则', () => {
    const transfer = form({ type: 'TRANSFER', categoryId: '', accountId: '' })
    expect(validateRecurringBillForm(transfer)).toBe('转账需选择转出和转入账户。')
    expect(validateRecurringBillForm(form({ type: 'TRANSFER', accountId: 1, counterAccountId: 1 })))
      .toBe('转出和转入账户不能相同。')
  })

  it('请求体按类型裁剪字段', () => {
    const expense = buildRecurringBillPayload(form(), [3, 4])
    expect(expense).toMatchObject({
      categoryId: 1,
      accountId: 2,
      counterAccountId: null,
      frequency: 'MONTHLY',
      dayOfMonth: 5,
      endDate: null,
      tagIds: [3, 4]
    })
    const transfer = buildRecurringBillPayload(
      form({ type: 'TRANSFER', categoryId: '', accountId: 1, counterAccountId: 2, endDate: '2026-12-31' }),
      []
    )
    expect(transfer).toMatchObject({
      categoryId: null,
      accountId: 1,
      counterAccountId: 2,
      endDate: '2026-12-31'
    })
    expect(buildRecurringBillPayload(form({ accountId: '' }), []).accountId).toBeNull()
  })

  it('状态由结束日期与启用标记共同决定', () => {
    expect(recurringBillStatus({ enabled: true, endDate: null }, '2026-11-30')).toBe('on')
    expect(recurringBillStatus({ enabled: false, endDate: null }, '2026-11-30')).toBe('off')
    expect(recurringBillStatus({ enabled: true, endDate: '2026-11-29' }, '2026-11-30')).toBe('ended')
    expect(recurringBillStatus({ enabled: true, endDate: '2026-11-29', nextRunDate: '2026-11-29' }, '2026-11-30')).toBe('on')
    expect(recurringBillStatus({ enabled: false, endDate: '2026-12-31' }, '2026-11-30')).toBe('off')
    expect(recurringBillStatusLabel('ended')).toBe('已结束')
  })

  it('只统计启用且已到期的规则', () => {
    const rules = [
      { enabled: true, nextRunDate: '2026-11-30' },
      { enabled: true, nextRunDate: '2026-12-01' },
      { enabled: false, nextRunDate: '2026-11-01' }
    ] as RecurringBill[]
    expect(dueRecurringBillCount(rules, '2026-11-30')).toBe(1)
  })
})
