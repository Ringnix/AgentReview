import { onScopeDispose, ref, watch } from 'vue'
import { friendlyDetail } from './friendly-errors'

export function useResource(load, sources = []) {
  const data = ref(null)
  const pending = ref(false)
  const error = ref('')
  let request = 0

  async function refresh() {
    const current = ++request
    pending.value = true
    error.value = ''
    try {
      const result = await load()
      if (current === request) data.value = result
    } catch (failure) {
      if (current === request) error.value = friendlyDetail(failure.message, '暂时无法加载内容，请重试。')
    } finally {
      if (current === request) pending.value = false
    }
  }

  watch(sources, () => {
    data.value = null
    refresh()
  }, { immediate: true })
  onScopeDispose(() => { request++ })
  return { data, pending, error, refresh }
}
