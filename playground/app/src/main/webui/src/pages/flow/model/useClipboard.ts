import { onBeforeUnmount, onMounted, type Ref } from 'vue'
import type { Place, StepType } from '@/domain/flow'
import type { Frame } from '@/pages/flow/model/around'
import { copySteps, pasteSteps, readFlow } from '@/pages/flow/model/edit'
import { graphOf, sizeOf, type Graph } from '@/pages/flow/model/graph'
import { freePlace } from '@/pages/flow/model/layout'
import { isNamed } from '@/pages/flow/model/settings'

const PLACES = 'application/x-flow-places'

/** It has its own keys, and its own text to copy. */
export const isField = (target: EventTarget | null) => target instanceof Element && target.closest('input, textarea, select, [contenteditable="true"]') !== null

/** What it needs of the page that it copies from and pastes in. */
interface Page {
  text: Ref<string>
  selected: Ref<string[]>
  graph: Ref<Graph>
  types: Ref<Map<string, StepType>>
  frames: Ref<Frame[]>
  message: Ref<string>
  mayCopy: () => boolean
  mayPaste: () => boolean
  /** Where someone looks in the graph. */
  middle: () => Place
  /** Gives nothing if the text can't be changed that way. */
  tried: <T>(change: (text: string) => T) => T | undefined
  move: (places: Record<string, Place>) => void
  remove: (steps: string[]) => void
}

/** What is copied is a text, for another flow or for a message. The places go along with it. */
export function useClipboard({ text, selected, graph, types, frames, message, mayCopy, mayPaste, middle, tried, move, remove }: Page) {
  function copy(event: ClipboardEvent) {
    /* A text that someone selected goes first */
    if (isField(event.target) || window.getSelection()?.toString() || !mayCopy() || !selected.value.length)
      return
    const steps = selected.value, places = graph.value.steps.filter(step => steps.includes(step.name)).map(step => [step.name, step.place])
    event.clipboardData!.setData('text/plain', copySteps(text.value, steps))
    event.clipboardData!.setData(PLACES, JSON.stringify(Object.fromEntries(places)))
    event.preventDefault()
    if (event.type === 'cut')
      remove(steps)
  }

  /** Around the mouse, or in the middle of what is seen, as they were to each other. */
  function paste(event: ClipboardEvent) {
    const copied = event.clipboardData!.getData('text/plain'), read = readFlow(copied)
    if (isField(event.target) || !mayPaste() || !copied.trim())
      return
    event.preventDefault()
    message.value = ''
    if (!read || !Object.keys(read.steps ?? {}).length) {
      message.value = 'There is no step in what was copied'
      return
    }
    const before = graph.value.steps, boxOf = (step: typeof before[number]) => ({ ...step.place, ...sizeOf(step) })
    const boxes = graphOf(read, types.value, [], JSON.parse(event.clipboardData!.getData(PLACES) || '{}'), {}, frames.value).steps.map(step => ({ name: step.name, ...boxOf(step) }))
    const pasted = tried(text => pasteSteps(text, copied, type => isNamed(types.value.get(type))))
    if (!pasted?.names.size)
      return
    text.value = pasted.text
    const left = Math.min(...boxes.map(box => box.x)), top = Math.min(...boxes.map(box => box.y))
    const size = { width: Math.max(...boxes.map(box => box.x + box.width)) - left, height: Math.max(...boxes.map(box => box.y + box.height)) - top }
    const center = middle()
    const at = freePlace({ x: Math.round(center.x - size.width / 2), y: Math.round(center.y - size.height / 2) }, size, before.map(boxOf))
    move({ ...Object.fromEntries(before.map(one => [one.name, one.place])), ...Object.fromEntries(boxes.map(({ name, x, y }) => [pasted.names.get(name)!, { x: at.x + x - left, y: at.y + y - top }])) })
    selected.value = [...pasted.names.values()]
  }

  onMounted(() => {
    window.addEventListener('copy', copy)
    window.addEventListener('cut', copy)
    window.addEventListener('paste', paste)
  })
  onBeforeUnmount(() => {
    window.removeEventListener('copy', copy)
    window.removeEventListener('cut', copy)
    window.removeEventListener('paste', paste)
  })
}
