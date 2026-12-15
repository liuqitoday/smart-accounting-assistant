import { del, get, getOptional, post, put, queryString, rawFetch } from '@/api/http'
import type {
  Account,
  AccountOption,
  AccountType,
  AnalysisChatResponse,
  AnalysisMessage,
  AuthResponse,
  BudgetUpdate,
  Category,
  CategoryStatistic,
  GenerateRecurringBillsResult,
  ImportReceipt,
  ImportResult,
  ImageTransactionParseResponse,
  Ledger,
  LedgerMember,
  LedgerRole,
  MonthlyBudget,
  PageResponse,
  RecurringBill,
  SaveTransactionRequest,
  SaveRecurringBillRequest,
  StatisticsSummary,
  Tag,
  Transaction,
  TransactionCapabilities,
  TransactionFilters,
  TransactionPage,
  TransactionParseResponse,
  TransactionType,
  UpdateTransactionRequest,
  TrendData
} from '@/types'

export const authApi = {
  login(username: string, password: string) {
    return post<AuthResponse>('/api/auth/login', { username, password })
  },
  register(username: string, password: string) {
    return post<AuthResponse>('/api/auth/register', { username, password })
  },
  me() {
    return getOptional<AuthResponse>('/api/auth/me')
  },
  logout() {
    return post<void>('/api/auth/logout')
  },
  changePassword(payload: { currentPassword: string; newPassword: string }) {
    return put<void>('/api/auth/password', payload)
  }
}

export const ledgerApi = {
  list(force = false) {
    return get<Ledger[]>('/api/ledgers', undefined, { force })
  },
  create(payload: Pick<Ledger, 'name' | 'description' | 'icon' | 'color'>) {
    return post<Ledger>('/api/ledgers', payload)
  },
  update(id: number, payload: Partial<Pick<Ledger, 'name' | 'description' | 'icon' | 'color'>>) {
    return put<Ledger>(`/api/ledgers/${id}`, payload)
  },
  delete(id: number) {
    return del<void>(`/api/ledgers/${id}`)
  },
  setDefault(id: number) {
    return put<void>(`/api/ledgers/${id}/default`)
  },
  members(id: number) {
    return get<LedgerMember[]>(`/api/ledgers/${id}/members`)
  },
  inviteMember(id: number, username: string, role: LedgerRole) {
    return post<LedgerMember>(`/api/ledgers/${id}/members`, { username, role })
  },
  updateMemberRole(id: number, memberUsername: string, role: LedgerRole) {
    return put<LedgerMember>(`/api/ledgers/${id}/members/${encodeURIComponent(memberUsername)}`, { role })
  },
  removeMember(id: number, memberUsername: string) {
    return del<void>(`/api/ledgers/${id}/members/${encodeURIComponent(memberUsername)}`)
  },
  leave(id: number) {
    return post<void>(`/api/ledgers/${id}/leave`)
  },
  transfer(id: number, username: string) {
    return post<void>(`/api/ledgers/${id}/transfer`, { username })
  }
}

export const budgetsApi = {
  get(month?: string) {
    return get<MonthlyBudget>('/api/budgets', { month }, { force: true })
  },
  save(input: BudgetUpdate) {
    return put<{ version: number }>('/api/budgets', input)
  }
}

export const categoriesApi = {
  list(type?: TransactionType | '') {
    return get<Category[]>('/api/categories', { type })
  }
}

export const transactionsApi = {
  capabilities() {
    return get<TransactionCapabilities>('/api/transactions/capabilities')
  },
  parseImage(file: File, ledgerId: number, signal?: AbortSignal) {
    const data = new FormData()
    data.append('file', file)
    return post<ImageTransactionParseResponse>('/api/transactions/parse-image', data, {
      signal,
      headers: { 'X-Ledger-Id': String(ledgerId) }
    })
  },
  parseOnly(text: string, signal?: AbortSignal) {
    return post<TransactionParseResponse>('/api/transactions/parse-only', { text }, { signal })
  },
  save(payload: SaveTransactionRequest, ledgerId?: number) {
    return post<TransactionParseResponse>('/api/transactions/save', payload, ledgerId == null
      ? {}
      : { headers: { 'X-Ledger-Id': String(ledgerId) } })
  },
  list(filters: TransactionFilters = {}) {
    return get<TransactionPage>('/api/transactions', { ...filters, summaries: 1 })
  },
  get(id: number) {
    return get<Transaction>(`/api/transactions/${id}`, undefined, { force: true })
  },
  update(id: number, payload: UpdateTransactionRequest) {
    return put<Transaction>(`/api/transactions/${id}`, payload)
  },
  delete(id: number, expectedVersion: number) {
    return del<Transaction>(`/api/transactions/${id}?expectedVersion=${expectedVersion}`)
  },
  restore(id: number, expectedVersion: number) {
    return post<Transaction>(`/api/transactions/${id}/restore?expectedVersion=${expectedVersion}`)
  },
  updateTags(id: number, tagIds: number[], expectedVersion: number) {
    return post<void>(`/api/transactions/${id}/tags`, { tagIds, expectedVersion })
  },
  async export(filters: TransactionFilters = {}) {
    const response = await rawFetch(`/api/transactions/export${queryString(filters as Record<string, unknown>)}`)
    return response.blob()
  },
  importHistory() {
    return get<ImportReceipt[]>('/api/transactions/import/history')
  },
  import(file: File, batchId: string, allowDuplicates = false, previewToken?: string) {
    const data = new FormData()
    data.append('file', file)
    data.append('batchId', batchId)
    if (allowDuplicates) data.append('duplicatePolicy', 'allow')
    if (previewToken) data.append('previewToken', previewToken)
    return post<ImportResult>(`/api/transactions/import/${previewToken ? 'confirm' : 'preview'}`, data)
  },
  undoImport(undoId: string) {
    return post<{ undoneCount: number }>('/api/transactions/import/undo', { undoId })
  }
}

export const recurringBillsApi = {
  list() {
    return get<RecurringBill[]>('/api/recurring-bills')
  },
  create(payload: SaveRecurringBillRequest) {
    return post<RecurringBill>('/api/recurring-bills', payload)
  },
  update(id: number, payload: SaveRecurringBillRequest) {
    return put<RecurringBill>(`/api/recurring-bills/${id}`, payload)
  },
  setEnabled(id: number, enabled: boolean) {
    return put<RecurringBill>(`/api/recurring-bills/${id}/enabled`, { enabled })
  },
  delete(id: number) {
    return del<void>(`/api/recurring-bills/${id}`)
  },
  generateDue() {
    return post<GenerateRecurringBillsResult>('/api/recurring-bills/generate-due')
  },
  generateDueForBill(id: number) {
    return post<GenerateRecurringBillsResult>(`/api/recurring-bills/${id}/generate-due`)
  }
}

export type StatisticsRange = { startDate: string; endDate: string }

function statisticsParams(period: string | StatisticsRange) {
  return typeof period === 'string' ? { period } : { period: 'custom', ...period }
}

export const statisticsApi = {
  summary(period: string | StatisticsRange) {
    return get<StatisticsSummary>('/api/statistics/summary', statisticsParams(period))
  },
  byCategory(period: string | StatisticsRange, type: TransactionType = 'EXPENSE') {
    return get<CategoryStatistic[]>('/api/statistics/by-category', { ...statisticsParams(period), type })
  },
  trend(months: number | StatisticsRange = 6) {
    return get<TrendData[]>('/api/statistics/trend', typeof months === 'number' ? { months } : statisticsParams(months))
  },
  dailyTrend(period: string | StatisticsRange) {
    return get<TrendData[]>('/api/statistics/trend/daily', statisticsParams(period))
  },
  topExpenses(period: string | StatisticsRange) {
    return get<Transaction[]>('/api/statistics/top-expenses', statisticsParams(period))
  },
  recent() {
    return get<Transaction[]>('/api/statistics/recent')
  }
}

export const accountsApi = {
  options() {
    return get<AccountOption[]>('/api/accounts/options')
  },
  list() {
    return get<Account[]>('/api/accounts')
  },
  create(payload: {
    name: string
    type: AccountType
    initialBalance?: number | string
    icon?: string
    color?: string
  }) {
    return post<Account>('/api/accounts', payload)
  },
  update(id: number, payload: Partial<Pick<Account, 'name' | 'type' | 'initialBalance' | 'icon' | 'color' | 'active'>>) {
    return put<Account>(`/api/accounts/${id}`, payload)
  },
  /** 设置当前用户在本账本的默认账户；传 null 清除（默认账户是可选设置） */
  setDefault(accountId: number | null) {
    return put<void>('/api/accounts/default', { accountId })
  },
  delete(id: number) {
    return del<void>(`/api/accounts/${id}`)
  }
}

export const tagsApi = {
  list() {
    return get<Tag[]>('/api/tags')
  },
  create(payload: Pick<Tag, 'name' | 'color'>) {
    return post<Tag>('/api/tags', payload)
  },
  update(id: number, payload: Partial<Pick<Tag, 'name' | 'color'>>) {
    return put<Tag>(`/api/tags/${id}`, payload)
  },
  delete(id: number) {
    return del<void>(`/api/tags/${id}`)
  }
}

export const transfersApi = {
  create(payload: {
    clientRequestId: string
    fromAccountId: number
    toAccountId: number
    amount: number | string
    transferDate?: string
    note?: string | null
  }, ledgerId?: number) {
    const init = ledgerId == null ? {} : { headers: { 'X-Ledger-Id': String(ledgerId) } }
    return post<Transaction>('/api/transfers', payload, init)
  }
}

export const analysisApi = {
  chat(question: string) {
    return post<AnalysisChatResponse>('/api/analysis/chat', { question })
  },
  messages(page = 0, size = 20) {
    return get<PageResponse<AnalysisMessage>>('/api/analysis/messages', { page, size })
  },
  clearMessages() {
    return del<void>('/api/analysis/messages')
  }
}
