import type { FlowDefinition, Problem, Step } from '@/domain/flow'
import { readFlow, setOption, setSetting, type Option, type Path } from '@/pages/flow/model/edit'

/* A step inside a flow that is used as one has an address: `few/checked` is the step `checked` of the flow that `few` is */

/** What the text says of a step. Of one inside, only what differs from what its flow says. */
export function writtenAt(definition: FlowDefinition, at: string): Step {
  const [name, inner] = at.split('/') as [string, string?], step = definition.steps?.[name] ?? {}
  return inner === undefined ? step : step.inside?.[inner] ?? {}
}

/** A step of a flow, with what differs where that flow is used: as the server reads it. */
export const changed = (step: Step, change: Step): Step => ({
  ...step,
  ...Object.fromEntries(Object.entries(change).filter(([, value]) => value !== null)),
  config: { ...step.config, ...change.config },
})

/** Those of a step, or of one inside it as if it were on its own. */
export function problemsOf(problems: Problem[], at: string): Problem[] {
  const [name, inner] = at.split('/'), mine = problems.filter(problem => problem.step === name), start = `inside.${inner}`
  return inner === undefined ? mine : mine.filter(({ setting }) => setting === start || setting?.startsWith(`${start}.`)).map(problem => ({ ...problem, setting: problem.setting!.slice(start.length + 1) || null }))
}

const same = (one: unknown, other: unknown) => JSON.stringify(one) === JSON.stringify(other)

function put(whole: unknown, [key, ...rest]: Path, value: unknown): unknown {
  if (key === undefined)
    return value
  if (typeof key === 'number')
    return ((whole ?? []) as unknown[]).with(key, put((whole as unknown[])[key], rest, value))
  const { [key]: former, ...others } = (whole ?? {}) as Record<string, unknown>, next = put(former, rest, value)
  /* In its place */
  return next === undefined ? others : { ...(whole as object), [key]: next }
}

/**
 * Changes a step inside. A setting is written whole, as is all that goes around the step, and neither is there when it is as its flow says.
 *
 * @param source the step as it is in its flow
 * @param path starts with `config`, `with`, or the name of another option
 */
export function setInside(text: string, at: string, source: Step, path: Path, value: unknown): string {
  const next = put(changed(source, writtenAt(readFlow(text) ?? {}, at)), path, value) as Step
  if (path[0] === 'config') {
    const key = String(path[1]), setting = next.config?.[key]
    return setSetting(text, at, [key], same(setting, source.config?.[key]) ? undefined : setting)
  }
  const option = path[0] as Option, none = { with: {}, nonFatal: false, connection: undefined, maxParallelism: undefined }[option]
  return setOption(text, at, option, same(next[option] ?? none, source[option] ?? none) ? undefined : next[option] ?? none)
}
