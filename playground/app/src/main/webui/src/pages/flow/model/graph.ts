import type { FlowDefinition, Place, Problem, RunInput, Step, StepType } from '@/domain/flow'
import { around, conditionOf, offered, type Frame, type FrameSet } from '@/pages/flow/model/around'
import { changed, problemsOf } from '@/pages/flow/model/changes'
import { conditions, refs, stepOf } from '@/pages/flow/model/edit'
import type { InsideView } from '@/pages/flow/model/inside'
import { arrange, settle, type Size } from '@/pages/flow/model/layout'

export interface StepPort { name: string; label: string }

export interface StepView {
  name: string
  type: StepType | undefined
  typeName: string
  /** The outermost first. */
  around: FrameSet[]
  /** Whether something more can go around it. */
  hasRoom: boolean
  /** The connection that it names. */
  connection: string
  inputs: StepPort[]
  outputs: StepPort[]
  /** The settings that take an input of the run, which arrives below the others. Those that are one of its inputs aren't there. */
  settings: StepPort[]
  problems: string[]
  place: Place
  /** Of a slice that is open. */
  inside: InsideView | undefined
}

export interface LinkView {
  id: string
  from: string
  output: string
  to: string
  input: string
  isFailure?: true
}

/** An input of the run that a step has in a setting: nothing goes through it, and the text of the setting makes it. */
export interface SettingView extends LinkView { setting: string }

export interface Graph {
  steps: StepView[]
  links: LinkView[]
  settings: SettingView[]
}

export const STEP_WIDTH = 200
const TITLE = 48, PORT = 22
/** From the top of a step to its first port. */
export const PORT_TOP = TITLE + PORT / 2

/** What is wrong is drawn as well as it can be: a link to a step that isn't there is left out, and the problems tell the rest. */
export function graphOf(definition: FlowDefinition, types: Map<string, StepType>, problems: Problem[], layout: Record<string, Place> = {}, insides: Record<string, InsideView> = {}, frames: Frame[] = [], inputs: RunInput[] = []): Graph {
  const steps = definition.steps ?? {}
  const names = Object.keys(steps)
  const views = new Map(names.map(name => [name, { ...view(name, steps[name]!, types, problems, frames), inside: insides[name] && here(name, steps[name]!, insides[name], problems, frames) }]))

  const links = names.flatMap(name => refs(steps[name]!).flatMap((ref, index): LinkView[] => {
    const from = stepOf(ref), port = ref.slice(from.length + 1)
    const source = views.get(from), input = views.get(name)!.inputs[index]
    if (!source || !input)
      return []
    if (source.around.some(frame => frame.output === port))
      return [{ id: `${name}/${index}`, from, output: port, to: name, input: input.name, isFailure: true }]
    const output = source.outputs.find(one => one.name === port) ?? source.outputs[0]
    return !output ? [] : [{ id: `${name}/${index}`, from, output: output.name, to: name, input: input.name }]
  }))

  for (const name of names) {
    for (const [branch, ref] of conditions(steps[name]!)) {
      const from = stepOf(ref), source = views.get(from), input = conditionOf(branch)
      const output = source?.outputs.find(one => one.name === ref.slice(from.length + 1)) ?? source?.outputs[0]
      if (output)
        links.push({ id: `${name}/${input}`, from, output: output.name, to: name, input })
    }
  }

  const settings = inputs.flatMap(({ step, takenBy }): SettingView[] => {
    const output = views.get(step)?.outputs[0]
    return output ? takenBy.filter(to => views.has(to.step)).map(to => ({ id: `${step} in ${to.step} ${to.setting}`, from: step, output: output.name, to: to.step, setting: to.setting, input: to.input ?? `in ${to.setting}` })) : []
  })
  for (const { to, setting, input } of settings) {
    const { inputs, settings: rows } = views.get(to)!
    if (![...inputs, ...rows].some(one => one.name === input))
      rows.push({ name: input, label: setting.replace(/(^|\.)(with|inside)\./g, '$1') })
  }

  const size = (name: string) => sizeOf(views.get(name)!)
  const ties = [...links, ...settings].map(({ from, output, to, input }) => ({ from, to, out: portAt(views.get(from)!, 'output', output), into: portAt(views.get(to)!, 'input', input) }))
  const arranged = arrange(names, ties, name => ({ ...size(name), first: firstPortOf(views.get(name)!) }))
  const places = settle(names, arranged, size, layout)
  return { steps: names.map(name => ({ ...views.get(name)!, place: places.get(name)! })), links, settings }
}

function view(name: string, step: Step, types: Map<string, StepType>, problems: Problem[], frames: Frame[]): Omit<StepView, 'inside'> {
  const type = types.get(step.type ?? '')
  return {
    name,
    type,
    typeName: step.type ?? 'no type',
    around: around(step, frames),
    hasRoom: offered(step, type, frames).length > 0,
    connection: step.connection ? String(step.connection) : '',
    /* Those of an unknown type are the ones it is given */
    inputs: type ? type.inputs.map(port) : refs(step).map((_, index) => ({ name: String(index), label: '' })),
    outputs: type ? type.outputs.map(port) : [{ name: 'value', label: '' }],
    settings: [],
    problems: toldOf(problems, name),
    place: { x: 0, y: 0 },
  }
}

const toldOf = (problems: Problem[], at: string) => problemsOf(problems, at).map(problem => problem.setting ? `${problem.setting} ${problem.message}` : problem.message)

/** What is in a step, with what the step changes in it. */
const here = (name: string, step: Step, inside: InsideView, problems: Problem[], frames: Frame[]): InsideView => ({
  ...inside,
  nodes: inside.nodes.map(node => {
    const change = step.inside?.[node.label] ?? {}
    return node.step ? { ...node, here: { isChanged: Object.keys(change).length > 0, around: around(changed(node.step, change), frames), problems: toldOf(problems, `${name}/${node.label}`) } } : node
  }),
})

/** The only one of a step is named "value", which tells nothing. */
const port = ({ name }: { name: string }): StepPort => ({ name, label: name === 'value' ? '' : name })

/** Around what is in a slice. */
const EDGE = 12

/** What each thing around a step takes: a line above, with its ports, and a little on the other sides. */
export const FRAME = { top: 20, side: 5, port: 9 }

/** From the top of what is around a step to its first port. */
const firstPortOf = ({ around }: StepView): number => FRAME.top * around.length + PORT_TOP

/** From that same top to one of its ports, or to one of what is around it. */
function portAt(step: StepView, side: 'input' | 'output', port: string): number {
  const frame = step.around.findIndex(one => one[side] === port)
  const rows = side === 'input' ? [...step.inputs, ...step.settings] : step.outputs
  return frame < 0 ? firstPortOf(step) + PORT * rows.findIndex(one => one.name === port) : FRAME.top * frame + FRAME.port
}

/** Without what is around it. */
export const widthOf = ({ inside }: StepView): number => Math.max(STEP_WIDTH, inside ? inside.width + 2 * EDGE : 0)

export const rowsOf = ({ inputs, outputs, settings }: StepView): number => Math.max(1, inputs.length + settings.length, outputs.length)

export const sizeOf = (step: StepView): Size => ({
  width: widthOf(step) + 2 * FRAME.side * step.around.length,
  height: TITLE + PORT * rowsOf(step) + 6 + (step.inside ? step.inside.height + 2 * EDGE : 0) + (FRAME.top + FRAME.side) * step.around.length,
})
