import { computed, ref, shallowRef, watch } from 'vue'
import type { SavedFlow } from '@/domain/flow'
import { readDraft, writeDraft } from '@/pages/flow/model/draft'
import { ApiError } from '@/services/api/client'
import { getFlow, saveFlow } from '@/services/api/flows'
import { callsDone } from '@/services/tools/chat'
import type { useAttempt } from '@/services/tools/useAttempt'

/** The flow as it was last saved, and its text as it is typed. Someone else can save it meanwhile, and the browser keeps what isn't saved. */
export function useSaving(id: string, { error, attempt }: Pick<ReturnType<typeof useAttempt>, 'error' | 'attempt'>, onSaved: () => void) {
  const flow = shallowRef<SavedFlow | null>(null)
  const text = ref('')
  /** The version that the text was made from: someone may have saved another one since. */
  const edited = ref(0)
  const isChanged = computed(() => flow.value !== null && text.value !== flow.value.yaml)
  /** It has no name either. */
  const isNew = computed(() => flow.value?.version === 0)
  /** The page shows what was typed, and nothing of what was saved since. */
  const isBehind = computed(() => isChanged.value && edited.value < flow.value!.version)
  const isConflict = computed(() => error.value instanceof ApiError && error.value.status === 409)

  function show(saved: SavedFlow, yaml: string, version: number) {
    flow.value = saved
    text.value = yaml
    edited.value = version
  }

  /** As it was left. */
  function open(saved: SavedFlow) {
    const draft = readDraft(id)
    show(saved, draft?.yaml ?? saved.yaml, draft?.version ?? saved.version)
  }

  function showSaved(saved: SavedFlow) {
    /* What was typed meanwhile stays */
    show(saved, text.value, saved.version)
    onSaved()
  }

  const save = () => attempt(async () => showSaved(await saveFlow(id, edited.value, text.value)))

  const saveOver = () => attempt(async () => {
    edited.value = (await getFlow(id)).version
    showSaved(await saveFlow(id, edited.value, text.value))
  })

  const dropMine = () => attempt(async () => {
    const saved = await getFlow(id)
    show(saved, saved.yaml, saved.version)
  })

  /* The assistant may have saved another one. What was typed here stays */
  watch(callsDone, async () => {
    const saved = await getFlow(id).catch(() => null)
    if (saved && flow.value && saved.version > flow.value.version)
      show(saved, isChanged.value ? text.value : saved.yaml, isChanged.value ? edited.value : saved.version)
  })
  watch([text, flow], () => writeDraft(id, isChanged.value ? { version: edited.value, yaml: text.value } : null))

  return { flow, text, edited, isChanged, isNew, isBehind, isConflict, open, showSaved, save, saveOver, dropMine }
}
