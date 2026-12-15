import type { Router } from 'vue-router'

export function loginDestination(router: Router, target: unknown) {
  if (typeof target === 'string' && /^\/[^/\\]/.test(target)) {
    const route = router.resolve(target)
    if (route.name && !route.meta.public) return route.fullPath
  }
  return { name: 'dashboard' }
}
