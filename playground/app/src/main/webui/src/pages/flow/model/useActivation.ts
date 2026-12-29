import { onBeforeUnmount, ref, shallowRef } from 'vue'
import { isOver, type Activation, type Given, type LogLine, type Outcome, type Pace, type Timing } from '@/domain/activation'
import { followActivation, getActivation } from '@/services/api/activations'

/** The run that a page shows. It goes on without the page: following it again tells everything from its start. */
export function useActivation() {
  const activation = shallowRef<Activation | null>(null)
  const yaml = ref('')
  const lines = shallowRef<LogLine[]>([])
  const given = shallowRef<Given>({})
  const timings = shallowRef<Record<string, Timing>>({})
  /** Of the streams that can be held back, while it runs. */
  const paces = shallowRef<Record<string, Pace>>({})
  /** Up to now while it runs: what its samples saw. */
  const outcome = shallowRef<Outcome | null>(null)
  let source: EventSource | undefined
  let followed = ''

  async function follow(id: string): Promise<void> {
    leave()
    followed = id
    const first = await getActivation(id)
    if (followed !== id)
      return
    show(first.activation, first.yaml, first.outcome)
    source = followActivation(id, {
      news: news => { lines.value = [...lines.value, ...news.lines] },
      progress: progress => {
        given.value = progress.given
        timings.value = progress.timings
        paces.value = progress.paces
      },
      outcome: now => { outcome.value = now },
      state: async now => {
        activation.value = now
        if (!isOver(now.state))
          return
        /* Left open, the browser would ask again and again */
        source?.close()
        paces.value = {}
        const last = await getActivation(id)
        if (followed === id)
          outcome.value = last.outcome
      },
    })
  }

  function show(now: Activation, text: string, result: Outcome | null) {
    activation.value = now
    yaml.value = text
    outcome.value = result
    lines.value = []
    given.value = {}
    timings.value = {}
    paces.value = {}
  }

  function leave() {
    source?.close()
    followed = ''
  }

  onBeforeUnmount(leave)
  return { activation, yaml, lines, given, timings, paces, outcome, follow }
}
