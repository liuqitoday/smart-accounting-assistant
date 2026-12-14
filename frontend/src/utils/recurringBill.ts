import type { RecurringBill, SaveRecurringBillRequest, TransactionType } from '@/types'
import { toNumber } from '@/utils/format'

/**
 * 周期账单表单的领域逻辑：校验、请求体构造、状态判定。
 *
 * 这些规则原先埋在 RecurringBillsModal.vue 的 973 行里，既无法单独测试，
 * 也无法被其他入口复用。规则只依赖表单值，因此集中在这里并配单测。
 */
export interface RecurringBillFormState {
  name: string
  enabled: boolean
  amount: string
  type: TransactionType
  description: string
  categoryId: number | ''
  accountId: number | ''
  counterAccountId: number | ''
  parsedMerchant: string
  relatedUser: string
  note: string
  dayOfMonth: number
  startDate: string
  endDate: string
}

/** 校验顺序即用户修正顺序：名称/金额/描述 → 转账账户 → 分类 → 生成日。 */
export function validateRecurringBillForm(form: RecurringBillFormState): string | null {
  if (!form.name || !form.description || toNumber(form.amount) <= 0) {
    return '请填写名称、金额和描述。'
  }
  if (form.type === 'TRANSFER') {
    if (form.accountId === '' || form.counterAccountId === '') {
      return '转账需选择转出和转入账户。'
    }
    if (Number(form.accountId) === Number(form.counterAccountId)) {
      return '转出和转入账户不能相同。'
    }
  } else if (!form.categoryId) {
    return '请填写分类。'
  }
  if (form.dayOfMonth < 1 || form.dayOfMonth > 31) {
    return '每月生成日必须在 1-31 之间。'
  }
  return null
}

/** 转账没有分类与转入账户语义；普通收支的 counterAccountId 必须为 null。 */
export function buildRecurringBillPayload(form: RecurringBillFormState, tagIds: number[]): SaveRecurringBillRequest {
  const isTransfer = form.type === 'TRANSFER'
  return {
    name: form.name,
    enabled: form.enabled,
    amount: form.amount,
    type: form.type,
    description: form.description,
    categoryId: isTransfer ? null : Number(form.categoryId),
    accountId: form.accountId === '' ? null : Number(form.accountId),
    counterAccountId: isTransfer && form.counterAccountId !== '' ? Number(form.counterAccountId) : null,
    parsedMerchant: form.parsedMerchant || null,
    relatedUser: form.relatedUser || null,
    note: form.note || null,
    frequency: 'MONTHLY',
    dayOfMonth: Number(form.dayOfMonth),
    startDate: form.startDate,
    endDate: form.endDate || null,
    tagIds
  }
}

export type RecurringBillStatus = 'on' | 'off' | 'ended'

export function recurringBillStatus(rule: Pick<RecurringBill, 'enabled' | 'endDate'> & { nextRunDate?: string }, today: string): RecurringBillStatus {
  const pending = rule.enabled && rule.nextRunDate && rule.endDate && rule.nextRunDate <= rule.endDate
  if (rule.endDate && rule.endDate < today && !pending) return 'ended'
  return rule.enabled ? 'on' : 'off'
}

const statusLabels: Record<RecurringBillStatus, string> = {
  on: '启用',
  off: '停用',
  ended: '已结束'
}

export function recurringBillStatusLabel(status: RecurringBillStatus): string {
  return statusLabels[status]
}

/** 到期规则数：仅统计启用且 nextRunDate 不晚于今天的规则。 */
export function dueRecurringBillCount(rules: RecurringBill[], today: string): number {
  return rules.filter(rule => recurringBillStatus(rule, today) === 'on' && rule.nextRunDate <= today).length
}
