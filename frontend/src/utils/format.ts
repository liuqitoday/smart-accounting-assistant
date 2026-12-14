import type { AccountType, LedgerRole, TransactionType } from '@/types'

/**
 * 用户可为账本、账户和标签选择的配色。与图表的 series 调色板（chartTheme.ts）
 * 语义不同：这里是"用户可选"，那里是"序列自动取色"，不可互相替代。
 */
export const colorChoices = [
  '#EB5E28',
  '#F2A33C',
  '#D85A8A',
  '#A47148',
  '#2F9C63',
  '#7CB342',
  '#3BA8A0',
  '#4A90D9',
  '#8E7CC3',
  '#95876F'
]

export const accountTypeOptions: Array<{ value: AccountType; label: string; icon: string }> = [
  { value: 'CASH', label: '现金', icon: '💵' },
  { value: 'DEBIT_CARD', label: '银行卡', icon: '💳' },
  { value: 'VIRTUAL', label: '网络支付', icon: '📱' },
  { value: 'INVESTMENT', label: '投资理财', icon: '📈' },
  { value: 'PREPAID', label: '储值卡', icon: '🎫' },
  { value: 'OTHER', label: '其他', icon: '🏦' }
]

export function ledgerIcon(value?: string | null): string {
  return !value || value === 'book-open' ? '📒' : value
}

export function toNumber(value: number | string | null | undefined): number {
  if (value === null || value === undefined || value === '') {
    return 0
  }
  return Number(value)
}

export function formatMoney(value: number | string | null | undefined): string {
  return toNumber(value).toLocaleString('zh-CN', {
    style: 'currency',
    currency: 'CNY',
    minimumFractionDigits: 2
  })
}

export function formatPlainMoney(value: number | string | null | undefined): string {
  return toNumber(value).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  })
}

export function formatPercent(value: number | string | null | undefined, digits = 1): string {
  return toNumber(value).toFixed(digits)
}

const transactionTypeLabels: Record<TransactionType, string> = {
  INCOME: '收入',
  EXPENSE: '支出',
  TRANSFER: '转账'
}

/** 交易类型的唯一文案映射；空值表示"全部"（仅用于筛选项）。 */
export function transactionTypeLabel(type?: TransactionType | ''): string {
  return type ? transactionTypeLabels[type] : '全部'
}

/** 金额前缀符号：收入 +、支出 −（U+2212）、转账无符号。全站统一。 */
export function amountSign(type?: TransactionType | ''): '' | '+' | '−' {
  if (type === 'INCOME') return '+'
  if (type === 'EXPENSE') return '−'
  return ''
}

/** 金额颜色类：收入 positive、支出 negative、转账无色。 */
export function amountClass(type?: TransactionType | ''): '' | 'positive' | 'negative' {
  if (type === 'INCOME') return 'positive'
  if (type === 'EXPENSE') return 'negative'
  return ''
}

/** 带货币符号与收支符号的金额，例如 `−¥12.34`。 */
export function formatSignedMoney(value: number | string | null | undefined, type?: TransactionType | ''): string {
  return `${amountSign(type)}${formatMoney(value)}`
}

/** 带收支符号的金额，不含货币符号，例如 `−12.34`。 */
export function formatSignedPlainMoney(value: number | string | null | undefined, type?: TransactionType | ''): string {
  return `${amountSign(type)}${formatPlainMoney(value)}`
}

export function roleLabel(role?: LedgerRole): string {
  const labels: Record<LedgerRole, string> = {
    OWNER: '所有者',
    EDITOR: '可编辑',
    VIEWER: '仅查看'
  }
  return role ? labels[role] : ''
}

export function accountTypeLabel(type?: AccountType): string {
  return accountTypeOptions.find(option => option.value === type)?.label || '其他'
}

export function defaultAccountIcon(type?: AccountType): string {
  return accountTypeOptions.find(option => option.value === type)?.icon || '🏦'
}

export function formatDate(value?: string | null): string {
  if (!value) return '-'
  return value.slice(0, 10)
}

/** 服务器时间是 Asia/Shanghai 的 ISO 字符串，展示时固定同一时区。 */
export function formatDateTime(value?: string | null): string {
  if (!value) return '-'
  return new Date(value).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
}

export function today(): string {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}

export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  URL.revokeObjectURL(url)
}
