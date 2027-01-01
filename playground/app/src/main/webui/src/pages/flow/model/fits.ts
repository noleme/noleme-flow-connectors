import type { FlowDefinition, InputPort, Port, StepType } from '@/domain/flow'
import { branches, type FrameSet } from '@/pages/flow/model/around'
import type { Graph } from '@/pages/flow/model/graph'

/** An output, as another step names it. */
export interface Reference { ref: string; type: string }

const FAILED = 'com.noleme.flow.connect.module.item.Failed', BOOLEAN = 'java.lang.Boolean', ANYTHING = 'java.lang.Object'

/** What a step gives, and the failures that go on. @param around at least what is there for them */
export const outputsOf = (type: StepType | undefined, around: FrameSet[]): Port[] =>
  [...type?.outputs ?? [], ...around.flatMap(({ output }) => output === undefined ? [] : [{ name: output, type: FAILED }])]

/** What a step takes, and what decides on its failures. */
export const inputsOf = (type: StepType | undefined, around: FrameSet[]): InputPort[] =>
  [...type?.inputs ?? [], ...around.flatMap(({ input }) => input === undefined ? [] : [{ name: input, type: BOOLEAN, accepts: [BOOLEAN, ANYTHING], isSetting: false }])]

export const fits = (output: { type: string }, input: InputPort): boolean => input.accepts.includes(output.type)

/** @param outputs those of its type: the only one needs no name, but a failure does */
export const refOf = (step: string, output: string, outputs: Port[]): string => outputs.length > 1 || !outputs.some(({ name }) => name === output) ? `${step}.${output}` : step

export function referencesOf(definition: FlowDefinition, types: Map<string, StepType>): Reference[] {
  return Object.entries(definition.steps ?? {}).flatMap(([name, step]) => {
    const type = types.get(step.type ?? '')
    return outputsOf(type, branches(step)).map(output => ({ ref: refOf(name, output.name, type?.outputs ?? []), type: output.type }))
  })
}

/** Whether a value can go that way: its type is taken, and it doesn't come back to where it was. */
export function canLink(graph: Graph, from: string, output: string, to: string, input: string): boolean {
  const giver = graph.steps.find(step => step.name === from), taker = graph.steps.find(step => step.name === to)
  const source = giver && outputsOf(giver.type, giver.around).find(port => port.name === output)
  const target = taker && inputsOf(taker.type, taker.around).find(port => port.name === input)
  return source !== undefined && target !== undefined && fits(source, target) && !comesAfter(graph, from, to)
}

/** Whether a step is another one, or follows it, through any number of others. */
export function comesAfter(graph: Graph, step: string, other: string): boolean {
  const seen = new Set([other])
  for (const name of seen) {
    if (name === step)
      return true
    for (const link of graph.links) {
      if (link.from === name)
        seen.add(link.to)
    }
  }
  return false
}
