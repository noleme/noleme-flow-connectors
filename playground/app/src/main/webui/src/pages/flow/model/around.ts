import type { Module, Setting, Step, StepType } from '@/domain/flow'
import { TAKES, type Takes } from '@/pages/flow/model/edit'
import { shortOf, titleOf, toldOf } from '@/pages/flow/model/settings'

/** What can go around a step, and deals with its failures: what it is called through, where they go, or going on without the values that it fails for. */
export interface Frame {
  /** That of a wrapper, such as `resilience.retry`, `nonFatal`, or `onError` with the name of an output. */
  id: string
  /** Without that of the module. */
  name: string
  description: string
  pictogram: string | null
  settings: Setting
  /** For a new output of the failures: those that it is for, before that is filled. */
  takes?: Takes
}

/** One that a step has, with what it is set to. One for its failures gives them, and may have an input for what decides on them. */
export interface FrameSet extends Frame { set: Record<string, unknown>; input?: string; output?: string }

export const NON_FATAL = 'nonFatal'
const nonFatal: Frame = { id: NON_FATAL, name: 'non-fatal', description: 'When it fails for a value, the run goes on without that one', pictogram: 'M2 16h3a7 7 0 0 1 14 0h2M18 13l3 3-3 3M10 15l4 4M14 15l-4 4', settings: {} }

const ON_ERROR = 'M4 7h6a4 4 0 0 1 4 4v6M10 13l4 4 4-4M14 7h6'
const onError = (name: string, takes: Takes, description: string): Frame => ({ id: name, name, takes, description, pictogram: ON_ERROR, settings: {} })
/** What a step can still have for its failures, as often as it takes: only one can be for all of them. */
const NEW_BRANCHES = [
  onError('on error', {}, 'Sends the values that it fails for to another step'),
  onError('on error, by type', { type: '' }, 'Sends the values that it fails for to another step, but only for one type of exception, such as `ConnectException`'),
  onError('on error, by message', { matching: '' }, 'Sends the values that it fails for to another step, but only when the error message contains a text, such as `returned 404`'),
  onError('on error, chosen by a step', { if: '' }, 'Sends the values that it fails for to another step, but only those for which a step that you choose gives `true`'),
]

/** An input of a step has no space in its name. */
const IF = 'if '
export const conditionOf = (branch: string): string => IF + branch
/** The output that such an input decides on. Undefined for any other input. */
export const decidedBy = (input: string): string | undefined => input.startsWith(IF) ? input.slice(IF.length) : undefined

const BRANCH = 'onError.'
export const frameOf = (branch: string): string => BRANCH + branch
/** The output of that frame. Undefined for one that isn't for that. */
export const branchOf = (frame: string): string | undefined => frame.startsWith(BRANCH) ? frame.slice(BRANCH.length) : undefined

/** The outputs of the failures of a step. The one that is tried first is the closest to it. */
export const branches = (step: Step): FrameSet[] => Object.entries(step.onError ?? {}).map(([name, takes]): FrameSet => ({
  id: frameOf(name), name: 'on error', pictogram: ON_ERROR, settings: {}, set: { ...takes }, output: name, input: isSet(takes?.if) ? conditionOf(name) : undefined,
  description: 'Gives the `error`, and the `value` that it failed for',
})).reverse()

const isSet = (value: unknown) => value !== undefined && value !== null
/** What decides which ones go there. Undefined if they all do. */
export const decidedOn = (takes: Takes | null | undefined): keyof Takes | undefined => TAKES.find(key => isSet(takes?.[key]))
export const isForAll = (takes: Takes | null | undefined): boolean => decidedOn(takes) === undefined

const nameOf = (wrapper: string) => wrapper.slice(wrapper.lastIndexOf('.') + 1)

/** All of them, the outermost first: the server tells the closest to the step first. */
export const framesOf = (modules: Module[]): Frame[] => [
  nonFatal,
  ...modules.flatMap(module => module.wrappers.map(({ wrapper, description, settings }) => ({ id: wrapper, name: nameOf(wrapper), description, pictogram: module.pictogram, settings }))).reverse(),
]

/** Those that a step has. One that no module has is there too, to be seen and taken off. */
export function around(step: Step, frames: Frame[]): FrameSet[] {
  const through = step.with ?? {}
  const unknown = Object.keys(through).filter(id => !frames.some(frame => frame.id === id)).map(id => ({ id, name: nameOf(id), description: '', pictogram: null, settings: {} }))
  const own = [...unknown, ...frames.filter(({ id }) => id === NON_FATAL ? step.nonFatal === true : Object.hasOwn(through, id))].map((frame): FrameSet => {
    const set = through[frame.id]
    return { ...frame, set: typeof set === 'object' && set !== null ? set : {} }
  })
  const last = own.findIndex(({ id }) => id === NON_FATAL) + 1
  return [...own.slice(0, last), ...branches(step), ...own.slice(last)]
}

/** Those that could go around it as well. @param isInside of a flow used as a step, which decides where its failures go */
export const offered = (step: Step, type: StepType | undefined, frames: Frame[], isInside = false): Frame[] => {
  const there = around(step, frames).map(frame => frame.id)
  const more = frames.filter(({ id }) => type?.options.includes(id === NON_FATAL ? 'nonFatal' : 'with') && !there.includes(id))
  const own = NEW_BRANCHES.filter(({ takes }) => !isInside && type?.options.includes('onError') && !(isForAll(takes) && Object.values(step.onError ?? {}).some(isForAll)))
  return [...more.filter(({ id }) => id === NON_FATAL), ...own, ...more.filter(({ id }) => id !== NON_FATAL)]
}

/** What it is set to, in a few words, such as `after 10s`. */
export const told = ({ set, settings, output }: FrameSet): string => output !== undefined ? (isSet(set.if) ? 'if' : String(set.type ?? set.matching ?? 'any')) : Object.entries(set)
  .map(([name, value]) => `${titleOf(name)} ${settings.properties?.[name]?.format === 'duration' ? shortOf(value) : toldOf(value)}`)
  .join(', ')
