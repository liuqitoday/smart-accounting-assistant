import { ref, type Ref } from 'vue'
import { useDataRefresh } from '@/composables/useDataRefresh'

export interface AsyncList<T> {
  items: Ref<T[]>
  loading: Ref<boolean>
  failed: Ref<boolean>
  refresh: () => Promise<void>
}

/**
 * 列表型资源的标准加载状态。
 *
 * 三个视图此前各自写 `loading=true; try { items = await api() } catch { … }
 * finally { loading=false }`，既无法防止并发加载互相覆盖，也没有统一的失败
 * 语义。这里把"同时只跑一次、失败置 failed、成功后清空、可见时刷新"收敛为
 * 一个实现；错误文案仍由调用方决定（onError）。
 */
export function useAsyncList<T>(
  load: () => Promise<T[]>,
  options: { onError?: (error: unknown) => void; autoRefresh?: boolean } = {}
): AsyncList<T> {
  const items = ref<T[]>([]) as Ref<T[]>
  const loading = ref(false)
  const failed = ref(false)
  let inFlight: Promise<void> | null = null
  let queued = false

  function refresh(): Promise<void> {
    // 正在加载时再请求刷新，意味着调用方要"更新于本次调用之后"的数据：
    // 不能在飞行的旧请求上打转，而是排队再取一次（与 useDataRefresh 同语义）。
    if (inFlight) {
      queued = true
      return inFlight
    }
    loading.value = true
    inFlight = (async () => {
      do {
        queued = false
        try {
          items.value = await load()
          failed.value = false
        } catch (error) {
          failed.value = true
          options.onError?.(error)
        }
      } while (queued)
      loading.value = false
      inFlight = null
    })()
    return inFlight
  }

  if (options.autoRefresh !== false) useDataRefresh(refresh)
  return { items, loading, failed, refresh }
}