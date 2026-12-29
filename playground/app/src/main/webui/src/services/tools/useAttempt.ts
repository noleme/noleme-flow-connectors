import { ref, shallowRef } from 'vue'
import { errorText } from '@/services/api/client'

/** What someone asks for: whether it is being done, and why it was refused. A page can tell something else in `refused`. */
export function useAttempt() {
  const refused = ref('')
  const error = shallowRef<unknown>(null)
  const isBusy = ref(false)

  async function attempt(action: () => Promise<unknown>): Promise<void> {
    refused.value = ''
    error.value = null
    isBusy.value = true
    try {
      await action()
    }
    catch (caught) {
      refused.value = errorText(caught)
      error.value = caught
    }
    finally {
      isBusy.value = false
    }
  }

  return { refused, error, isBusy, attempt }
}
