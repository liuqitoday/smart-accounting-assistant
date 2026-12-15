import { nextTick } from 'vue'
import { createRouter, createWebHistory, type RouteLocationNormalized } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useLedgerStore } from '@/stores/ledger'
import { useNavigation } from '@/stores/navigation'
import { closeModalsForNavigation } from '@/utils/modalHistory'
import { loginDestination } from '@/utils/loginDestination'

const navigation = useNavigation()

function isTransactionQueryChange(to: RouteLocationNormalized, from: RouteLocationNormalized): boolean {
  return to.name === 'transactions' && from.name === to.name && from.path === to.path && from.hash === to.hash
}

const router = createRouter({
  history: createWebHistory(),
  async scrollBehavior(to, from, savedPosition) {
    await nextTick()
    if (savedPosition) return savedPosition
    if (isTransactionQueryChange(to, from)) return false
    return navigation.position(to.fullPath) || { left: 0, top: 0 }
  },
  routes: [
    { path: '/', redirect: '/dashboard' },
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true, title: '登录' } },
    { path: '/dashboard', name: 'dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '智能记账' } },
    { path: '/transactions', name: 'transactions', component: () => import('@/views/TransactionsView.vue'), meta: { title: '账单明细' } },
    { path: '/statistics', name: 'statistics', component: () => import('@/views/StatisticsView.vue'), meta: { title: '统计分析' } },
    { path: '/analysis', name: 'analysis', component: () => import('@/views/AnalysisView.vue'), meta: { title: 'AI 分析' } },
    { path: '/accounts', name: 'accounts', component: () => import('@/views/AccountsView.vue'), meta: { title: '账户管理' } },
    { path: '/tags', name: 'tags', component: () => import('@/views/TagsView.vue'), meta: { title: '标签管理' } },
    { path: '/ledgers', name: 'ledgers', component: () => import('@/views/LedgersView.vue'), meta: { title: '账本管理' } },
    { path: '/profile', name: 'profile', component: () => import('@/views/ProfileView.vue'), meta: { title: '个人中心' } },
    { path: '/mcp-connections', name: 'mcp-connections', component: () => import('@/views/McpConnectionsView.vue'), meta: { title: 'MCP 连接' } },
    { path: '/index.html', redirect: '/dashboard' },
    { path: '/login.html', redirect: '/login' },
    { path: '/transactions.html', redirect: '/transactions' },
    { path: '/statistics.html', redirect: '/statistics' },
    { path: '/accounts.html', redirect: '/accounts' },
    { path: '/tags.html', redirect: '/tags' },
    { path: '/ledgers.html', redirect: '/ledgers' },
    { path: '/:pathMatch(.*)*', redirect: '/dashboard' }
  ]
})

router.beforeEach(async (to, from) => {
  if (to.fullPath !== from.fullPath) closeModalsForNavigation()
  navigation.saveScroll(from.fullPath)
  const auth = useAuthStore()
  await auth.initialize()

  if (!to.meta.public && !auth.isAuthenticated.value) {
    return { name: 'login', query: { expired: auth.state.expired ? '1' : undefined, redirect: to.fullPath } }
  }
  if (to.name === 'login' && auth.isAuthenticated.value) {
    return loginDestination(router, to.query.redirect)
  }
  if (!to.meta.public && auth.isAuthenticated.value) {
    const ledger = useLedgerStore()
    if (!ledger.state.initialized) {
      try { await ledger.load() } catch { /* App shell offers a retry without discarding the session. */ }
    }
    if (ledger.state.initialized && !ledger.state.ledgers.length && to.name !== 'ledgers') {
      return { name: 'ledgers' }
    }
  }
  return true
})

router.afterEach(async (to, from, failure) => {
  if (failure) return
  navigation.remember(to.path, to.fullPath)
  const title = typeof to.meta.title === 'string' ? to.meta.title : '记账助手'
  document.title = title === '记账助手' ? title : `${title} · 记账助手`
  if (to.fullPath === from.fullPath || to.query.focus || isTransactionQueryChange(to, from)) return

  await nextTick()
  window.requestAnimationFrame(() => {
    if (router.currentRoute.value.fullPath !== to.fullPath) return
    const heading = document.querySelector<HTMLElement>('main h1')
    if (!heading) return
    const hadTabindex = heading.hasAttribute('tabindex')
    if (!hadTabindex) heading.setAttribute('tabindex', '-1')
    heading.focus({ preventScroll: true })
    if (!hadTabindex) {
      heading.addEventListener('blur', () => heading.removeAttribute('tabindex'), { once: true })
    }
  })
})

export default router
