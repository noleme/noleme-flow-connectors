import type { Activation } from '@/domain/activation'
import type { Endpoint } from '@/domain/endpoint'
import type { Schedule } from '@/domain/schedule'

/** Where a step is in the graph. */
export interface Place { x: number; y: number }

/** What a flow is shown as as long as nobody named it. */
export const UNTITLED = 'Untitled'

export interface SavedFlow {
  id: string
  /** What others use it by, as in `flows.name`. It doesn't change. Null until the first save, which gives it. */
  name: string | null
  /** What it is shown as. */
  title: string
  /** The id of the one that it is in. */
  workspace: string
  /** 0 until the first save. */
  version: number
  yaml: string
  updatedAt: string
  /** Those that someone moved, by name. */
  layout: Record<string, Place>
}

export interface FlowSummary extends Omit<SavedFlow, 'yaml' | 'layout' | 'workspace'> {
  last: Activation | null
  schedule: Schedule | null
  endpoint: Endpoint | null
}

/** What many flows do, as one that runs, to start one's own from. */
export interface Blueprint {
  /** Also a good one for the flow. */
  name: string
  title: string
  yaml: string
}

/** What any setting can use, and that no one gives: a run knows it. */
export interface Variable {
  name: string
  description: string
  schema: Setting
  example: unknown
}

/** What a setting can name, as in `${day}`: an input of the run, or a variable. */
export interface Offered { key: string; schema: Setting; isVariable?: boolean }

export interface Version {
  version: number
  savedAt: string
}

/** What a step is made of. Its inputs and outputs have the id of what stands for them, or gives them. */
export interface Inside {
  inputs: Record<string, string>
  nodes: Inner[]
  outputs: Record<string, string>
}

export interface Inner {
  id: string
  kind: string
  /** A lambda without a name has none. */
  label: string | null
  /** The line of code that makes it. */
  at: string | null
  /** Those it is in, within the step. */
  slices: string[]
  from: string[]
  /** The inputs that its settings name. */
  settings: string[]
  /** Of a flow that is used as a step: as it is there. */
  step?: Step | null
}

/** Written by hand: anything may be missing. */
export interface Step {
  type?: string | null
  /** The only one of its type if it isn't there. */
  connection?: string | null
  /** `step`, or `step.output` */
  in?: string | string[]
  config?: Record<string, unknown> | null
  maxParallelism?: number | null
  /** The run goes on without the values that it fails for. */
  nonFatal?: boolean | null
  /** What it's called through, such as a retry, with the settings of each. */
  with?: Record<string, Record<string, unknown> | null> | null
  /** Its failures that go on, by the name of their output. The first that takes one does: those of a type, those that match a text, those for which another step gives true, or all. */
  onError?: Record<string, { type?: string | null; matching?: string | null; if?: string | null } | null> | null
  /** For a flow used as a step: what changes in its steps, by name, for this use only. */
  inside?: Record<string, Step | null> | null
}

/** Written by hand too. */
export interface Connection {
  /** That of a module, such as `s3`. */
  type?: string | null
  config?: Record<string, unknown> | null
}

export interface FlowDefinition {
  description?: string | null
  /** Those of this flow only. */
  connections?: Record<string, Connection>
  steps?: Record<string, Step>
}

export interface Problem {
  /** Empty when it's about the whole flow. */
  step: string | null
  /** Its path in the settings of the step, such as `limits.max` or `currencies[0]`. */
  setting: string | null
  message: string
}

export interface JavaText {
  className: string | null
  /** Null if it can't be written. */
  text: string | null
  problems: Problem[]
}

export interface Checked {
  /** Null if the text can't be read. */
  definition: FlowDefinition | null
  problems: Problem[]
  /** What a run has to be given, unless there is a `default`. */
  inputs: RunInput[]
  /** Those of the flow, and those that it shares. */
  connections: Reachable[]
}

export interface RunInput {
  key: string
  schema: Setting
  /** The one that asks for it. */
  step: string
  takenBy: Taker[]
}

/** A setting that names an input of the run, and the input of the step that it gives a value to, if the step is a flow. */
export interface Taker {
  step: string
  setting: string
  input: string | null
}

/** A connection that the steps of a flow can use. */
export interface Reachable {
  name: string
  type: string | null
  config: Record<string, unknown> | null
  /** Whose it is: of the flow, of its workspace, or for all: of the default workspace, or of the application's configuration. */
  scope: 'FLOW' | 'WORKSPACE' | 'EVERYWHERE' | 'PROVISIONED'
  /** Whether or not a step uses it. */
  problems: Problem[]
}

export interface ConnectionType {
  type: string
  description: string
  /** A JSON schema. */
  settings: Setting
}

/** All that is known of a module: the page has nothing of its own about any. */
export interface Module {
  name: string
  description: string
  /** The path of an SVG, in a square of 24 by 24. */
  pictogram: string | null
  /** The one that its steps take, if a flow can describe it. */
  connection: ConnectionType | null
  types: StepType[]
  wrappers: Wrapper[]
}

/** What any step can be called through, whichever module it comes from. */
export interface Wrapper {
  /** Such as `resilience.retry`. */
  wrapper: string
  description: string
  /** A JSON schema. */
  settings: Setting
}

export interface Port {
  name: string
  type: string
}

export interface InputPort extends Port {
  /** The types of the outputs that can go there. */
  accepts: string[]
  /** Whether the setting of the same name gives it a value when nothing is linked to it. It can't have both. */
  isSetting: boolean
}

export interface StepType {
  type: string
  description: string
  kind: string
  inputs: InputPort[]
  outputs: Port[]
  /** A JSON schema. */
  settings: Setting
  /** What else a step can have: `maxParallelism`, `nonFatal`, `with`, `onError`. */
  options: string[]
  /** The type of the connection that it uses, if any. */
  connection: string | null
}

/** What the server tells of a setting, in the words of JSON schema. */
export interface Setting {
  type?: string
  description?: string
  enum?: string[]
  format?: string
  default?: unknown
  examples?: unknown[]
  minimum?: number
  maximum?: number
  /** Of a list. */
  items?: Setting
  /** Of a record. */
  properties?: Record<string, Setting>
  required?: string[]
  /** Of a record that is one of several. A setting that has a `const` in each tells which one it is. */
  oneOf?: Setting[]
  const?: string
}

export interface Choice {
  /** The setting that tells which one it is. */
  by: string
  /** Each with the settings that it has besides that one. */
  options: { name: string; schema: Setting }[]
}

/** Whether a setting is the name of a secret, which is all that its record has. */
export const isSecret = (setting: Setting): boolean => 'secret' in (setting.properties ?? {})

/** The records that a setting is one of, if it is. */
export function choiceOf({ oneOf = [] }: Setting): Choice | null {
  const by = Object.entries(oneOf[0]?.properties ?? {}).find(([, setting]) => setting.const !== undefined)?.[0]
  if (by === undefined)
    return null
  return {
    by,
    options: oneOf.map((schema) => {
      const { [by]: kind, ...properties } = schema.properties ?? {}
      return { name: kind?.const ?? '', schema: { ...schema, properties, required: schema.required?.filter(name => name !== by) } }
    }),
  }
}
