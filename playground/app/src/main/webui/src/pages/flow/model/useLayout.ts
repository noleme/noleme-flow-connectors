import { shallowRef } from 'vue'
import type { Place } from '@/domain/flow'
import { arrangeFlow } from '@/services/api/flows'
import { mayChange } from '@/services/tools/me'

/** Where the steps were put. It is kept as soon as it changes, one call after the other: the last one has to win. For someone who only looks, it isn't kept. */
export function useLayout(flow: string, onError: (error: unknown) => void) {
  const layout = shallowRef<Record<string, Place>>({})
  let saving: Promise<unknown> = Promise.resolve()

  function arrange(next: Record<string, Place>) {
    layout.value = next
    saving = saving.then(() => layout.value === next && mayChange.value ? arrangeFlow(flow, next) : undefined).catch(onError)
  }

  return { layout, arrange }
}
