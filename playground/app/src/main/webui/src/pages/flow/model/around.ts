import type { Module, Setting, Step, StepType } from '@/domain/flow'
import { titleOf, toldOf } from '@/pages/flow/model/settings'

/** What can go around a step, and deals with its failures: what it is called through, or going on without the values that it fails for. */
export interface Frame {
  /** That of a wrapper, such as `resilience.retry`, or `nonFatal`. */
  id: string
  /** Without that of the module. */
  name: string
  description: string
  pictogram: string | null
  settings: Setting
}

/** One that a step has, with what it is set to. */
export interface FrameSet extends Frame { set: Record<string, unknown> }

export const NON_FATAL = 'nonFatal'
const nonFatal: Frame = { id: NON_FATAL, name: 'non-fatal', description: 'When it fails for a value, the run goes on without that one', pictogram: 'M2 16h3a7 7 0 0 1 14 0h2M18 13l3 3-3 3M10 15l4 4M14 15l-4 4', settings: {} }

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
  return [...unknown, ...frames.filter(({ id }) => id === NON_FATAL ? step.nonFatal === true : Object.hasOwn(through, id))].map(frame => {
    const set = through[frame.id]
    return { ...frame, set: typeof set === 'object' && set !== null ? set : {} }
  })
}

/** Those that could go around it as well. */
export const offered = (step: Step, type: StepType | undefined, frames: Frame[]): Frame[] => {
  const there = around(step, frames).map(frame => frame.id)
  return frames.filter(({ id }) => type?.options.includes(id === NON_FATAL ? 'nonFatal' : 'with') && !there.includes(id))
}

/** What it is set to, in a few words, such as `after 10s`. */
export const told = ({ set, settings }: FrameSet): string => Object.entries(set)
  .map(([name, value]) => `${titleOf(name)} ${settings.properties?.[name]?.format === 'duration' ? String(value).replace(/^P(?=.)T?/, '').toLowerCase() : toldOf(value)}`)
  .join(', ')
