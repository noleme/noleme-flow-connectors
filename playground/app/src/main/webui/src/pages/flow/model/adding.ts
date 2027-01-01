import { rankOf } from '@/domain/families'
import type { FlowDefinition, Module, Place, StepType } from '@/domain/flow'
import { branches } from '@/pages/flow/model/around'
import { freeName } from '@/pages/flow/model/edit'
import { fits, inputsOf, outputsOf, referencesOf, refOf } from '@/pages/flow/model/fits'
import { settingsOf } from '@/pages/flow/model/settings'
import { isFound } from '@/services/tools/filters'

/** The end of a link that goes nowhere yet. */
export interface LooseLink {
  step: string
  /** Of its outputs, or of its inputs. */
  port: string
  isOutput: boolean
}

/** Where someone asked for a new step. */
export interface Adding {
  /** On the screen, for the menu. */
  x: number
  y: number
  /** The step that it follows. */
  after: string | null
  /** In the graph, if a place was pointed at. */
  at: Place | null
  /** What it is linked to, if it was asked by letting go of a link. */
  link: LooseLink | null
  /** Not a step, but what goes around that one. */
  isAround?: boolean
}

/** Where a menu goes for the button that opens it. */
export function below(event: MouseEvent) {
  const { left, bottom } = (event.currentTarget as HTMLElement).getBoundingClientRect()
  return { x: left, y: bottom + 6 }
}

/** A step of that type, whose first input that can takes what the other one gives. */
export function newStep(definition: FlowDefinition, types: Map<string, StepType>, type: StepType, { after, link }: Pick<Adding, 'after' | 'link'>) {
  const steps = definition.steps ?? {}
  /* A flow can be named with more than a step can */
  const base = type.type.replace(/^(flows|.*)\./, '').replace(/[^\w-]+/g, '-').replace(/^-+|-+$/g, '') || 'step'
  const name = freeName(base, one => Object.hasOwn(steps, one))

  const source = link?.isOutput ? link.step : after
  const pulled = link?.isOutput ? refOf(link.step, link.port, types.get(steps[link.step]?.type ?? '')?.outputs ?? []) : null
  const given = (source && steps[source] ? referencesOf({ steps: { [source]: steps[source] } }, types) : []).filter(output => pulled === null || output.ref === pulled)
  const inputs = type.inputs.map(() => ''), config = settingsOf(type, name)
  for (const [index, input] of type.inputs.entries()) {
    const found = given.find(output => fits(output, input))
    if (found) {
      inputs[index] = found.ref
      if (input.isSetting)
        delete config[input.name]
      break
    }
  }
  return { name, step: { type: type.type, in: inputs, config } }
}

/** What goes from a new step to the input that a link was pulled from. */
export function linkBack(definition: FlowDefinition, types: Map<string, StepType>, type: StepType, name: string, link: LooseLink) {
  const input = portsOf(definition, types, link.step).inputs.find(port => port.name === link.port)
  const output = input && type.outputs.find(one => fits(one, input))
  return output && refOf(name, output.name, type.outputs)
}

function portsOf(definition: FlowDefinition, types: Map<string, StepType>, name: string) {
  const step = definition.steps?.[name] ?? {}, type = types.get(step.type ?? ''), own = branches(step)
  return { inputs: inputsOf(type, own), outputs: outputsOf(type, own) }
}

/** With only the types that can be at the other end of a link. */
export function reachable(modules: Module[], definition: FlowDefinition, types: Map<string, StepType>, link: LooseLink): Module[] {
  const { inputs, outputs } = portsOf(definition, types, link.step)
  const output = outputs.find(port => port.name === link.port), input = inputs.find(port => port.name === link.port)
  const isOne = (one: StepType) => link.isOutput
    ? output !== undefined && one.inputs.some(port => fits(output, port))
    : input !== undefined && one.outputs.some(port => fits(port, input))
  return modules.map(module => ({ ...module, types: module.types.filter(isOne) })).filter(module => module.types.length)
}

export interface Group {
  /** None for what was looked for, which is one list. */
  module: Module | null
  types: { type: StepType; module: Module }[]
}

/** By module, then by kind. With words to look for, one list: those named so first. */
export function groupsOf(modules: Module[], search: string): Group[] {
  const all = modules.map(module => ({ module, types: module.types.map(type => ({ type, module })) })).filter(group => group.types.length)
  if (!search.trim())
    return all.map(group => ({ ...group, types: group.types.toSorted((one, other) => rankOf(one.type.kind) - rankOf(other.type.kind)) }))
  const has = (text: string) => isFound(text, search)
  const types = all.flatMap(group => group.types)
  const named = types.filter(({ type }) => has(type.type))
  return [{ module: null, types: [...named, ...types.filter(one => !named.includes(one) && has(`${one.type.type} ${one.type.kind} ${one.type.description}`))] }]
}
