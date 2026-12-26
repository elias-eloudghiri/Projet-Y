import { ref, watch } from 'vue'
import { refreshSession } from '@/api/http'

/**
 * Loading of an image of the story (US-10). The access cookie may expire during a long reading,
 * and an `<img>` cannot refresh it the way `request` does (api/http.ts): after a first failure, the
 * session is refreshed and the image requested once more, by a new element (`attempt` is meant as
 * its `key`). A second failure, or a refused refresh (guest), is final: `failed`.
 */
export function useImageLoading(src: () => string) {
  const attempt = ref(0)
  const failed = ref(false)

  watch(src, () => {
    attempt.value = 0
    failed.value = false
  })

  async function onError() {
    const current = src()
    const retry = attempt.value === 0 && (await refreshSession())
    if (src() !== current) {
      // Another image meanwhile: this failure is not its own.
      return
    }
    if (retry) {
      attempt.value++
    } else {
      failed.value = true
    }
  }

  return { attempt, failed, onError }
}
