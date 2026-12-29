import { computed, shallowRef, watch, type Ref } from 'vue'
import type { FlowDefinition } from '@/domain/flow'
import { insideOf, type InsideView } from '@/pages/flow/model/inside'
import { openStep } from '@/services/api/flows'

/** The slices that are open. What is in one is asked again when the step changes, and stays as it was if that is wrong for now. */
export function useInsides(workspace: Ref<string>, text: Ref<string>, definition: Ref<FlowDefinition>, refused: (error: unknown) => void) {
  const open = shallowRef(new Map<string, { of: string; view: InsideView | null }>())
  const madeOf = (step: string) => {
    const { type, connection, config, inside } = definition.value.steps?.[step] ?? {}
    return JSON.stringify([type, connection, config, inside])
  }
  const put = (step: string, of: string, view: InsideView | null) => { open.value = new Map(open.value).set(step, { of, view }) }

  async function ask(step: string) {
    const former = open.value.get(step), of = madeOf(step)
    put(step, of, former?.view ?? null)
    try {
      const view = insideOf(await openStep(workspace.value, text.value, step))
      if (open.value.get(step)?.of === of)
        put(step, of, view)
    }
    catch (error) {
      if (former)
        return
      close(step)
      refused(error)
    }
  }

  function close(step: string) {
    const left = new Map(open.value)
    left.delete(step)
    open.value = left
  }

  watch(definition, () => {
    for (const [step, { of }] of open.value) {
      if (!definition.value.steps?.[step])
        close(step)
      else if (madeOf(step) !== of)
        ask(step)
    }
  })
  return {
    insides: computed(() => Object.fromEntries([...open.value].flatMap(([step, { view }]) => view ? [[step, view]] : []))),
    toggle: (step: string) => open.value.has(step) ? close(step) : ask(step),
  }
}
