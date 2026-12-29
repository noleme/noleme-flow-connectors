import { onBeforeUnmount, watch } from 'vue'
import { errorText } from '@/services/api/client'

/**
 * Asks the server about what someone types, once they stop for a moment.
 * @param text of what is asked, which tells that it changed
 * @param told what it says to the last question, or why it refuses
 */
export function useCheck<T>(text: () => string, ask: () => Promise<T>, told: (answer: T | null, why: string) => void) {
  let checks = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  watch(text, () => {
    clearTimeout(timer)
    timer = setTimeout(async () => {
      const mine = ++checks
      const [answer, why] = await ask().then(answer => [answer, ''] as const, error => [null, errorText(error)] as const)
      if (mine === checks)
        told(answer, why)
    }, 200)
  }, { immediate: true })
  onBeforeUnmount(() => clearTimeout(timer))
}
