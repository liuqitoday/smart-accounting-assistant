import { describe, expect, it } from 'vitest'
import { cachePolicy, mutationEffect, requestTimeoutMs } from './policy'

describe('请求策略表', () => {
  it('长耗时端点使用 150 秒预算，其余 20 秒', () => {
    expect(requestTimeoutMs('/api/transactions/parse-image')).toBe(150_000)
    expect(requestTimeoutMs('/api/transactions/parse-only')).toBe(150_000)
    expect(requestTimeoutMs('/api/analysis/chat')).toBe(150_000)
    expect(requestTimeoutMs('/api/transactions')).toBe(20_000)
    expect(requestTimeoutMs('/api/transactions/import/confirm')).toBe(150_000)
  })

  it('认证、成员与 MCP 管理端点不进入缓存', () => {
    expect(cachePolicy('/api/auth/me').cacheable).toBe(false)
    expect(cachePolicy('/api/ledgers/1/members').cacheable).toBe(false)
    expect(cachePolicy('/api/mcp/connections').cacheable).toBe(false)
  })

  it('稳定引用数据缓存 5 分钟，其余 30 秒', () => {
    expect(cachePolicy('/api/categories?type=EXPENSE')).toEqual({ cacheable: true, ttl: 300_000 })
    expect(cachePolicy('/api/transactions/capabilities')).toEqual({ cacheable: true, ttl: 300_000 })
    expect(cachePolicy('/api/transactions').ttl).toBe(30_000)
  })

  it('写操作按资源声明失效范围', () => {
    expect(mutationEffect('/api/transactions/save')).toEqual({
      skip: false,
      prefixes: ['/api/transactions', '/api/statistics', '/api/accounts', '/api/analysis', '/api/recurring-bills', '/api/budgets'],
      flush: false
    })
    expect(mutationEffect('/api/transfers').prefixes).toContain('/api/statistics')
    expect(mutationEffect('/api/recurring-bills/1')).toEqual({
      skip: false,
      prefixes: ['/api/transactions', '/api/statistics', '/api/accounts', '/api/analysis', '/api/recurring-bills', '/api/budgets'],
      flush: false
    })
    expect(mutationEffect('/api/accounts/default').prefixes).toEqual(['/api/accounts', '/api/statistics'])
    expect(mutationEffect('/api/tags/3').prefixes).toEqual(['/api/tags', '/api/transactions', '/api/recurring-bills'])
  })

  it('认证/解析/问数不触发全局刷新，未知写操作刷新当前账本', () => {
    expect(mutationEffect('/api/auth/logout').skip).toBe(true)
    expect(mutationEffect('/api/transactions/parse-only').skip).toBe(true)
    expect(mutationEffect('/api/transactions/import/preview').skip).toBe(true)
    expect(mutationEffect('/api/transactions/import/confirm').prefixes).toContain('/api/tags')
    expect(mutationEffect('/api/transactions/import/undo').prefixes).toContain('/api/statistics')
    expect(mutationEffect('/api/analysis/chat').skip).toBe(true)
    expect(mutationEffect('/api/ledgers/9')).toEqual({ skip: false, prefixes: [], flush: true })
  })
})
