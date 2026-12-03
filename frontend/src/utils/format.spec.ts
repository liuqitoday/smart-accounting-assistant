import { describe, expect, it } from 'vitest'
import {
  amountClass,
  amountSign,
  colorChoices,
  formatDate,
  formatDateTime,
  formatMoney,
  formatPlainMoney,
  formatSignedMoney,
  formatSignedPlainMoney,
  transactionTypeLabel
} from './format'
import { chartPalette } from './chartTheme'

describe('金额与收支符号的唯一渲染', () => {
  it('给出与交易类型一致的符号和颜色类', () => {
    expect(amountSign('INCOME')).toBe('+')
    expect(amountSign('EXPENSE')).toBe('−')
    expect(amountSign('TRANSFER')).toBe('')
    expect(amountSign('')).toBe('')
    expect(amountClass('INCOME')).toBe('positive')
    expect(amountClass('EXPENSE')).toBe('negative')
    expect(amountClass('TRANSFER')).toBe('')
  })

  it('把符号、货币与千分位组合成一个字符串', () => {
    expect(formatMoney('1234.5')).toBe('¥1,234.50')
    expect(formatPlainMoney('1234.5')).toBe('1,234.50')
    expect(formatSignedMoney('12.34', 'EXPENSE')).toBe('−¥12.34')
    expect(formatSignedMoney('12.34', 'INCOME')).toBe('+¥12.34')
    expect(formatSignedMoney('12.34', 'TRANSFER')).toBe('¥12.34')
    expect(formatSignedPlainMoney('12.34', 'EXPENSE')).toBe('−12.34')
    expect(formatSignedPlainMoney(null, 'INCOME')).toBe('+0.00')
  })

  it('交易类型文案只有一个来源', () => {
    expect(transactionTypeLabel('INCOME')).toBe('收入')
    expect(transactionTypeLabel('EXPENSE')).toBe('支出')
    expect(transactionTypeLabel('TRANSFER')).toBe('转账')
    expect(transactionTypeLabel('')).toBe('全部')
  })

  it('时间展示固定 Asia/Shanghai 时区', () => {
    expect(formatDate('2026-11-30T12:00:00')).toBe('2026-11-30')
    expect(formatDate(null)).toBe('-')
    expect(formatDateTime('2026-11-30T00:00:00Z')).toContain('2026')
    expect(formatDateTime(null)).toBe('-')
  })

  it('图表序列色板与用户可选配色是两个语义，不能合并', () => {
    expect(colorChoices.length).toBeGreaterThan(chartPalette.length)
    expect(new Set(colorChoices).size).toBe(colorChoices.length)
    expect(new Set(chartPalette).size).toBe(chartPalette.length)
  })
})