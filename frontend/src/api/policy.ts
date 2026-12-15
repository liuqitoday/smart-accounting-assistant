/**
 * 请求策略表：超时、缓存与失效都按"路径 → 行为"解释一次。
 *
 * 这些规则原先散落在 http.ts 的三个内联三元表达式里，既不可测试，也不容易
 * 回答"为什么改标签会刷新统计"。所有判定都是纯函数，供 http.ts 与单测共用。
 */

/** 服务端允许 AI 请求 120 秒，浏览器截止时间必须覆盖服务端写预算。 */
export const LONG_REQUEST_TIMEOUT_MS = 150_000
export const DEFAULT_REQUEST_TIMEOUT_MS = 20_000

const LONG_RUNNING_PATHS = /\/parse-|\/analysis\/chat|\/transactions\/import/

/** 认证与 MCP 管理端点结果随权限变化，永远不进入查询缓存。 */
const UNCACHEABLE_PATHS = /\/auth\/|\/members|\/api\/mcp\/|\/transactions\/import\/history/

const CACHE_TTL_MS = 30_000
const STABLE_REFERENCE_TTL_MS = 5 * 60_000
const STABLE_REFERENCE_PATHS = new Set(['/api/categories', '/api/transactions/capabilities'])

export function requestTimeoutMs(path: string): number {
  return LONG_RUNNING_PATHS.test(path) ? LONG_REQUEST_TIMEOUT_MS : DEFAULT_REQUEST_TIMEOUT_MS
}

export interface CachePolicy {
  cacheable: boolean
  ttl: number
}

export function cachePolicy(path: string): CachePolicy {
  const clean = path.split('?')[0]
  if (UNCACHEABLE_PATHS.test(clean)) return { cacheable: false, ttl: 0 }
  return {
    cacheable: true,
    ttl: STABLE_REFERENCE_PATHS.has(clean) ? STABLE_REFERENCE_TTL_MS : CACHE_TTL_MS
  }
}

/**
 * 一次写请求对本地缓存的影响。
 *
 * - `skip`：认证/解析/问数由调用方自行处理，不触发全局刷新。
 * - `prefixes`：需要失效的查询前缀。
 * - `flush`：未知写操作按"刷新当前账本全部缓存"处理，宁可多取一次也不显示旧数据。
 */
export interface MutationEffect {
  skip: boolean
  prefixes: string[]
  flush: boolean
}

const transactionPrefixes = ['/api/transactions', '/api/statistics', '/api/accounts', '/api/analysis', '/api/recurring-bills', '/api/budgets']
const accountPrefixes = ['/api/accounts', '/api/statistics']
const tagPrefixes = ['/api/tags', '/api/transactions', '/api/recurring-bills']

const MUTATION_EFFECTS: Array<{ matches: (path: string) => boolean; effect: MutationEffect }> = [
  {
    matches: path => path === '/api/transactions/import/preview' || /\/auth\/|\/parse-|\/analysis\/chat/.test(path),
    effect: { skip: true, prefixes: [], flush: false }
  },
  {
    matches: path => path === '/api/transactions/import/confirm',
    effect: { skip: false, prefixes: [...transactionPrefixes, '/api/tags'], flush: false }
  },
  {
    matches: path => /^\/api\/(transactions|transfers|recurring-bills)/.test(path),
    effect: { skip: false, prefixes: transactionPrefixes, flush: false }
  },
  {
    matches: path => path === '/api/budgets',
    effect: { skip: false, prefixes: ['/api/budgets'], flush: false }
  },
  {
    matches: path => path.startsWith('/api/accounts'),
    effect: { skip: false, prefixes: accountPrefixes, flush: false }
  },
  {
    matches: path => path.startsWith('/api/tags'),
    effect: { skip: false, prefixes: tagPrefixes, flush: false }
  },
  {
    // 账本、成员、MCP 连接等未知写操作：刷新当前账本的全部缓存。
    matches: () => true,
    effect: { skip: false, prefixes: [], flush: true }
  }
]

export function mutationEffect(path: string): MutationEffect {
  return MUTATION_EFFECTS.find(rule => rule.matches(path))!.effect
}
