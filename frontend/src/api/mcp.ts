import { get, post } from '@/api/http'

export interface McpConnection {
  id: string
  name: string
  tokenPrefix: string
  scopes: string[]
  ledgerIds: number[]
  defaultLedgerId: number | null
  writable: boolean
  createdAt: string
  expiresAt: string
  lastUsedAt: string | null
  lastClientName?: string | null
  lastClientVersion?: string | null
  lastUserAgent?: string | null
  lastClientIp?: string | null
  status: 'ACTIVE' | 'REVOKED' | 'EXPIRED'
}

export interface McpIssued { connection: McpConnection; token: string }
export interface McpCall {
  id: string
  toolName: string
  ledgerId: number | null
  transactionId: number | null
  outcome: string
  errorCode: string | null
  createdAt: string
  durationMs: number
  clientName?: string | null
  clientVersion?: string | null
  protocolVersion?: string | null
  userAgent?: string | null
  clientIp?: string | null
}

export const mcpApi = {
  status: () => get<{ enabled: boolean }>('/api/mcp/status'),
  list: () => get<McpConnection[]>('/api/mcp/connections', undefined, { force: true }),
  create: (body: { name: string; ledgerIds: number[]; defaultLedgerId: number | null; writable: boolean; expiresInDays: number }) =>
    post<McpIssued>('/api/mcp/connections', body),
  revoke: (id: string) => post<void>(`/api/mcp/connections/${id}/revoke`),
  rotate: (id: string) => post<McpIssued>(`/api/mcp/connections/${id}/rotate`),
  calls: (id: string) => get<McpCall[]>(`/api/mcp/connections/${id}/calls`, undefined, { force: true })
}
