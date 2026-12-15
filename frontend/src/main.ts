import { createApp, watch } from 'vue'
import { setUnauthorizedHandler } from '@/api/http'
import App from '@/App.vue'
import router from '@/router'
import { useAuthStore } from '@/stores/auth'
import '@/styles.css'

const auth = useAuthStore()
setUnauthorizedHandler(() => auth.forceLogout(true))
watch(() => auth.state.expired, expired => {
  if (expired && router.currentRoute.value.name && !router.currentRoute.value.meta.public) {
    void router.replace({ name: 'login', query: { expired: '1', redirect: router.currentRoute.value.fullPath } })
  }
})

createApp(App).use(router).mount('#app')
