import type { FlowDefinition, InputPort, Port, StepType } from '@/domain/flow'
import type { Graph } from '@/pages/flow/model/graph'

/** An output, as another step names it. */
export interface Reference { ref: string; type: string }

export const fits = (output: { type: string }, input: InputPort): boolean => input.accepts.includes(output.type)

export const refOf = (step: string, output: string, outputs: Port[]): string => outputs.length > 1 ? `${step}.${output}` : step

export function referencesOf(definition: FlowDefinition, types: Map<string, StepType>): Reference[] {
  return Object.entries(definition.steps ?? {}).flatMap(([name, step]) => {
    const outputs = types.get(step.type ?? '')?.outputs ?? []
    return outputs.map(output => ({ ref: refOf(name, output.name, outputs), type: output.type }))
  })
}

/** Whether a value can go that way: its type is taken, and it doesn't come back to where it was. */
export function canLink(graph: Graph, from: string, output: string, to: string, input: string): boolean {
  const source = graph.steps.find(step => step.name === from)?.type?.outputs.find(port => port.name === output)
  const target = graph.steps.find(step => step.name === to)?.type?.inputs.find(port => port.name === input)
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
