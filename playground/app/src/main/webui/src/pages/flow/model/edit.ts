import { type Document, isMap, isScalar, isSeq, Pair, parseDocument, Scalar, YAMLMap } from 'yaml'
import type { Connection, FlowDefinition, Step } from '@/domain/flow'
import { isRecord } from '@/services/tools/isRecord'

/** Where a setting is: names, and places in lists. */
export type Path = (string | number)[]

/**
 * What a text says, as far as it can be drawn. The server tells what is wrong with it.
 *
 * @return null if it can't be: a graph edit has to wait until it is corrected
 */
export function readFlow(text: string): FlowDefinition | null {
  try {
    const document = parseDocument(text)
    if (document.errors.length)
      return null
    const flow: unknown = document.toJS() ?? {}
    if (!isRecord(flow))
      return null
    const steps = named<Step>(flow.steps), connections = named<Connection>(flow.connections)
    return steps && connections ? { description: flow.description as string, connections, steps } : null
  }
  catch {
    return null
  }
}

/** Null if they can't be read. A name may have nothing after it yet. */
function named<T extends Connection>(section: unknown): Record<string, T> | null {
  if (!isRecord(section ?? {}))
    return null
  const all = Object.fromEntries(Object.entries(section ?? {}).map(([name, one]) => [name, (one ?? {}) as T]))
  return Object.values(all).every(one => isStep(one)) ? all : null
}

const isStep = (one: unknown): boolean => isRecord(one) && [one.config, one.with, one.inside, one.onError, ...Object.values(one.onError ?? {})].every(part => isRecord(part ?? {})) && Object.values(one.inside ?? {}).every(inner => isStep(inner ?? {}))

/** Those that a step takes its values from, in the order of its inputs. */
export const refs = (step: Step): string[] => (step.in === undefined || step.in === null ? [] : [step.in].flat()).map(ref => String(ref ?? ''))

/** Those that decide on its failures, by the name of the output that these go to. */
export const conditions = (step: Step): [branch: string, ref: string][] => Object.entries(step.onError ?? {}).flatMap(([name, takes]) => takes?.if === undefined || takes.if === null ? [] : [[name, String(takes.if)]])

export const stepOf = (ref: string): string => ref.split('.')[0]!

/* Each edit goes from a text to a text, and leaves the comments. What only aligns columns goes. The settings and the options can also be
   those of a step inside a flow that is used as one, such as `few/checked` */

export function addStep(text: string, name: string, step: { type: string; in: string[]; config: Record<string, unknown> }): string {
  return edited(text, document => {
    const added = new YAMLMap(document.schema)
    added.set('type', step.type)
    setRefs(document, added, step.in)
    if (Object.keys(step.config).length)
      added.set('config', document.createNode(step.config, { flow: true }))
    const steps = stepsOf(document), last = steps.items.at(-1)?.key, key = new Scalar(name)
    key.spaceBefore = isScalar(last) && last.spaceBefore
    steps.items.push(new Pair(key, added))
  })
}

/** What followed them isn't linked any more. */
export function removeSteps(text: string, names: string[]): string {
  return edited(text, document => {
    const steps = stepsOf(document)
    steps.items = steps.items.filter(pair => !names.includes(keyOf(pair)))
    eachRefs(document, all => all.map(ref => names.includes(stepOf(ref)) ? '' : ref))
  })
}

export function renameStep(text: string, from: string, to: string): string {
  return edited(text, document => {
    const steps = stepsOf(document)
    const pair = steps.items.find(one => keyOf(one) === from)
    if (!pair)
      return
    if (isScalar(pair.key))
      pair.key.value = to
    eachRefs(document, all => all.map(ref => stepOf(ref) === from ? to + ref.slice(from.length) : ref))
  })
}

/** @param ref the output that goes to that input, or an empty text for none */
export function link(text: string, step: string, input: number, ref: string): string {
  return edited(text, document => {
    const map = mapOf(document, step)
    const all = refs(map.toJS(document) as Step)
    while (all.length <= input)
      all.push('')
    all[input] = ref
    setRefs(document, map, all)
  })
}

/** @param value undefined for the setting to be left out */
export const setSetting = (text: string, step: string, path: Path, value: unknown): string => setIn(text, 'steps', step, path, value)

export const setConnectionSetting = (text: string, connection: string, path: Path, value: unknown): string => setIn(text, 'connections', connection, path, value)

/** @param path starts with what the step is called through. An empty record is enough to add it, and undefined takes it off */
export const setWith = (text: string, step: string, path: Path, value: unknown): string => setIn(text, 'steps', step, path, value, 'with')

function setIn(text: string, section: Section, name: string, path: Path, value: unknown, place: 'config' | 'with' = 'config'): string {
  return edited(text, document => {
    const map = mapOf(document, name, section)
    if (!isMap(map.get(place, true)))
      map.set(place, document.createNode({}, { flow: true }))
    const config = map.get(place, true) as unknown as YAMLMap
    if (value === undefined) {
      /* With the record that it was the last of: an empty one isn't the same as none. What a step is called through needs no setting */
      let last = path
      while (last.length > (place === 'with' ? 2 : 1) && typeof last.at(-1) === 'string' && isMap(config.getIn(last.slice(0, -1))) && (config.getIn(last.slice(0, -1)) as YAMLMap).items.length <= 1)
        last = last.slice(0, -1)
      config.deleteIn(last)
    }
    else {
      /* A name with nothing after it can't take a setting */
      for (let i = 1; i < path.length; i++) {
        if (config.getIn(path.slice(0, i)) === null)
          config.setIn(path.slice(0, i), document.createNode({}, { flow: true }))
      }
      config.setIn(path, isPlain(value) ? value : document.createNode(value, { flow: true }))
    }
    if (!config.items.length)
      map.delete(place)
    prune(document, name)
  })
}

/** What a step says beside its settings. Undefined to say nothing. */
export type Option = 'connection' | 'maxParallelism' | 'nonFatal' | 'with'

export function setOption(text: string, step: string, option: Option, value: unknown): string {
  return edited(text, document => {
    const map = mapOf(document, step)
    if (value === undefined)
      map.delete(option)
    else if (option === 'connection' && !map.has(option))
      map.items.splice(map.items.findIndex(pair => keyOf(pair) === 'type') + 1, 0, new Pair(new Scalar(option), new Scalar(value)))
    else
      map.set(option, isPlain(value) ? value : document.createNode(value, { flow: true }))
    prune(document, step)
  })
}

/* ── Where the failures of a step go ── */

/** Which ones: those of a type, those with a text, those for which another step gives true, or all. */
export interface Takes { type?: string | null; matching?: string | null; if?: string | null }
export const TAKES = ['type', 'matching', 'if'] as const

/** Before one that takes them all, after which none is left. */
export function addBranch(text: string, step: string, branch: string, takes: Takes): string {
  return edited(text, document => {
    const { items } = branchesOf(document, step), last = items.findIndex(({ value }) => !isMap(value) || !TAKES.some(key => isGiven(value.get(key))))
    items.splice(last < 0 ? items.length : last, 0, new Pair(new Scalar(branch), document.createNode(takes, { flow: true })))
  })
}

export function setBranch(text: string, step: string, branch: string, takes: Takes): string {
  return edited(text, document => {
    const node = childOf(document, branchesOf(document, step), branch)
    for (const key of TAKES) {
      isGiven(takes[key]) ? node?.set(key, takes[key]) : node?.delete(key)
      /* The quotes of an empty text would stay around the next one */
      const value = node?.get(key, true) as unknown
      if (isScalar(value))
        delete value.type
    }
  })
}

/** What followed it follows it under its new name. */
export function renameBranch(text: string, step: string, from: string, to: string): string {
  return edited(text, document => {
    const key = branchesOf(document, step).items.find(one => keyOf(one) === from)?.key
    if (isScalar(key))
      key.value = to
    eachRefs(document, all => all.map(ref => ref === `${step}.${from}` ? `${step}.${to}` : ref))
  })
}

/** What followed it isn't linked any more. */
export function removeBranch(text: string, step: string, branch: string): string {
  return edited(text, document => {
    const branches = branchesOf(document, step)
    branches.items = branches.items.filter(one => keyOf(one) !== branch)
    if (!branches.items.length)
      mapOf(document, step).delete('onError')
    eachRefs(document, all => all.map(ref => ref === `${step}.${branch}` ? '' : ref))
  })
}

/** @param by -1 for it to be tried before the one that comes before it, and 1 for after the next one */
export function moveBranch(text: string, step: string, branch: string, by: -1 | 1): string {
  return edited(text, document => {
    const { items } = branchesOf(document, step), at = items.findIndex(one => keyOf(one) === branch)
    if (items[at + by])
      items.splice(at + by, 0, ...items.splice(at, 1))
  })
}

function branchesOf(document: Document.Parsed, step: string): YAMLMap {
  const map = mapOf(document, step)
  if (!isMap(map.get('onError', true)))
    map.set('onError', document.createNode({}, { flow: true }))
  return map.get('onError', true) as unknown as YAMLMap
}

/** A step inside is as its flow says again. */
export const putBack = (text: string, step: string): string => edited(text, document => {
  mapOf(document, step).items = []
  prune(document, step)
})

/* ── Steps that go to another place of the flow, or to another flow ── */

/** Those steps as a flow of their own, with the connections that they name. What links them to the others stays behind. */
export function copySteps(text: string, names: string[]): string {
  return edited(text, document => {
    const steps = stepsOf(document), root = document.contents as unknown as YAMLMap
    steps.items = steps.items.filter(pair => names.includes(keyOf(pair)))
    eachRefs(document, all => all.map(ref => names.includes(stepOf(ref)) ? ref : ''))
    root.items = root.items.filter(pair => ['connections', 'steps'].includes(keyOf(pair)))
    if (!root.has('connections'))
      return
    const used = Object.values(steps.toJS(document) as Record<string, Step | null>).flatMap(step => [step, ...Object.values(step?.inside ?? {})]).map(step => step?.connection)
    const connections = sectionOf(document, 'connections')
    connections.items = connections.items.filter(pair => used.includes(keyOf(pair)))
    if (!connections.items.length)
      root.delete('connections')
  })
}

/**
 * Adds the steps of a flow to another. A connection comes along, unless there is one of that name.
 *
 * @param isNamed whether the steps of a type have to be named in their settings: that has to be free too
 * @return with the name that each step has there: another one if its own is taken
 */
export function pasteSteps(text: string, copied: string, isNamed: (type: string) => boolean): { text: string; names: Map<string, string> } {
  const from = parseDocument(copied), added = stepsOf(from).items, names = new Map<string, string>()
  const next = edited(text, document => {
    const steps = stepsOf(document), there = new Set(steps.items.map(keyOf)), last = steps.items.at(-1)?.key
    for (const pair of added) {
      const name = freeName(keyOf(pair), one => there.has(one))
      there.add(name)
      names.set(keyOf(pair), name)
    }
    const nameOf = ({ value }: Pair) => isMap(value) && isNamed(String(value.get('type'))) ? value.getIn(['config', 'name']) : undefined
    const named = new Set(steps.items.map(nameOf))
    for (const pair of added) {
      const own = nameOf(pair)
      if (own === undefined)
        continue
      const name = freeName(String(own), one => named.has(one))
      named.add(name)
      if (name !== own)
        (pair.value as YAMLMap).setIn(['config', 'name'], name)
    }
    eachRefs(from, all => all.map(ref => (names.get(stepOf(ref)) ?? stepOf(ref)) + ref.slice(stepOf(ref).length)))
    for (const [index, { key }] of added.entries()) {
      if (!isScalar(key))
        continue
      key.value = names.get(String(key.value))
      if (index === 0)
        key.spaceBefore = isScalar(last) && last.spaceBefore
    }
    steps.items.push(...added)

    const own = from.get('connections', true) as unknown
    for (const pair of isMap(own) ? own.items : []) {
      const connections = sectionOf(document, 'connections')
      if (!connections.items.some(one => keyOf(one) === keyOf(pair)))
        connections.items.push(pair)
    }
  })
  return { text: next, names }
}

/** Why a step or a connection can't have that name. Empty if it can. */
export const whyNotNamed = (name: string, others: object, taken: string): string =>
  !/^[\w-]+$/.test(name) ? 'A name is made of letters, digits, - and _' : Object.hasOwn(others, name) ? taken : ''

/** That one, or the first with a number after it that isn't taken. */
export function freeName(name: string, isTaken: (name: string) => boolean): string {
  let free = name
  for (let i = 2; isTaken(free); i++)
    free = `${name.replace(/-\d+$/, '')}-${i}`
  return free
}

/* ── The connections that only this flow uses ── */

export function addConnection(text: string, name: string, type: string, config: Record<string, unknown>): string {
  return edited(text, document => {
    const added = new YAMLMap(document.schema)
    added.set('type', type)
    if (Object.keys(config).length)
      added.set('config', document.createNode(config, { flow: true }))
    sectionOf(document, 'connections').items.push(new Pair(new Scalar(name), added))
  })
}

/** The steps still name it: a shared one may have that name, and otherwise their problems tell. */
export function removeConnection(text: string, name: string): string {
  return edited(text, document => {
    const connections = sectionOf(document, 'connections')
    connections.items = connections.items.filter(pair => keyOf(pair) !== name)
    if (!connections.items.length)
      document.delete('connections')
  })
}

export function renameConnection(text: string, from: string, to: string): string {
  return edited(text, document => {
    const key = sectionOf(document, 'connections').items.find(one => keyOf(one) === from)?.key
    if (isScalar(key))
      key.value = to
    renameIn(sectionOf(document, 'steps'))
  })

  function renameIn(steps: unknown) {
    for (const { value } of isMap(steps) ? steps.items : []) {
      if (!isMap(value))
        continue
      if (String(value.get('connection')) === from)
        value.set('connection', to)
      renameIn(value.get('inside', true))
    }
  }
}

type Section = 'connections' | 'steps'

function edited(text: string, change: (document: Document.Parsed) => void): string {
  const document = parseDocument(text)
  change(document)
  return document.toString({ lineWidth: 0 })
}

const stepsOf = (document: Document.Parsed): YAMLMap => sectionOf(document, 'steps')

function sectionOf(document: Document.Parsed, section: Section): YAMLMap {
  if (!isMap(document.contents))
    document.contents = new YAMLMap(document.schema) as never
  const root = document.contents as unknown as YAMLMap
  if (section === 'connections' && !root.has(section)) {
    /* Before the steps, which use them, and apart from what is around */
    const at = root.items.findIndex(pair => keyOf(pair) === 'steps'), key = new Scalar<string>(section), next = root.items[at]?.key
    key.spaceBefore = at > 0
    if (isScalar(next))
      next.spaceBefore = true
    root.items.splice(at < 0 ? root.items.length : at, 0, new Pair(key, new YAMLMap(document.schema)))
  }
  if (!isMap(root.get(section, true)))
    root.set(section, new YAMLMap(document.schema))
  const all = root.get(section, true) as unknown as YAMLMap
  /* One that starts as {} would put them all on a line */
  if (!all.items.length)
    all.flow = false
  return all
}

function mapOf(document: Document.Parsed, at: string, section: Section = 'steps'): YAMLMap {
  const [name, inner] = section === 'steps' ? at.split('/') as [string, string?] : [at], map = childOf(document, sectionOf(document, section), name)
  if (!map)
    throw new Error(`There is no ${name} in the ${section}`)
  if (inner === undefined)
    return map
  const made = (parent: YAMLMap, key: string) => {
    if (!parent.items.some(pair => keyOf(pair) === key))
      parent.items.push(new Pair(new Scalar(key), new YAMLMap(document.schema)))
    return childOf(document, parent, key)!
  }
  return made(made(map, 'inside'), inner)
}

/** Undefined if it isn't there. A name with nothing after it is a map with nothing in it. */
function childOf(document: Document.Parsed, map: YAMLMap, name: string): YAMLMap | undefined {
  const pair = map.items.find(one => keyOf(one) === name)
  if (pair && !isMap(pair.value))
    pair.value = new YAMLMap(document.schema)
  return pair?.value as YAMLMap | undefined
}

/** A step inside that changes nothing isn't told. */
function prune(document: Document.Parsed, at: string) {
  const [name, inner] = at.split('/') as [string, string?]
  if (inner === undefined)
    return
  const step = childOf(document, stepsOf(document), name)!, inside = childOf(document, step, 'inside')!
  inside.items = inside.items.filter(pair => keyOf(pair) !== inner || isMap(pair.value) && pair.value.items.length)
  if (!inside.items.length)
    step.delete('inside')
}

function eachRefs(document: Document.Parsed, change: (all: string[]) => string[]) {
  for (const { value } of stepsOf(document).items) {
    if (!isMap(value))
      continue
    const step = value.toJS(document) as Step, all = refs(step), next = change(all)
    if (next.some((ref, index) => ref !== all[index]))
      setRefs(document, value, next)
    for (const [branch, ref] of conditions(step)) {
      const [changed] = change([ref])
      if (changed !== ref)
        childOf(document, value.get('onError', true) as unknown as YAMLMap, branch)!.set('if', changed)
    }
  }
}

/** In the node that is there, which may have a comment. */
function setRefs(document: Document.Parsed, step: YAMLMap, all: string[]) {
  const kept = all.slice(0, all.findLastIndex(ref => ref !== '') + 1)
  const node = step.get('in', true) as unknown
  if (!kept.length)
    step.delete('in')
  else if (isSeq(node))
    node.items = kept.map(ref => new Scalar(ref))
  else if (kept.length === 1 && isScalar(node))
    node.value = kept[0]
  else {
    step.delete('in')
    step.items.splice(step.items.findIndex(pair => keyOf(pair) === 'type') + 1, 0, new Pair(new Scalar('in'), document.createNode(kept.length === 1 ? kept[0] : kept, { flow: true })))
  }
}

const keyOf = (pair: Pair<unknown, unknown>): string => String(isScalar(pair.key) ? pair.key.value : pair.key)
const isGiven = (value: unknown) => value !== undefined && value !== null
const isPlain = (value: unknown) => value === null || typeof value !== 'object'
