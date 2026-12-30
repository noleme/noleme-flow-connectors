import { choiceOf, type Setting, type StepType } from '@/domain/flow'
import type { Path } from '@/pages/flow/model/edit'
import { isRecord } from '@/services/tools/isRecord'

/** As the server names a setting in its problems. */
export const pathOf = (path: Path): string => path.reduce<string>((text, key) => typeof key === 'number' ? `${text}[${key}]` : text ? `${text}.${key}` : key, '')

/** `min amount` for `minAmount`. */
export const titleOf = (name: string): string => name.replace(/([A-Z])/g, ' $1').toLowerCase()

/** What someone gave an input, as the text that a run takes: a list in JSON, without the rows that are still empty. */
export function givenAs(value: unknown): string {
  if (!Array.isArray(value))
    return String(value ?? '')
  return JSON.stringify(value.filter(item => item !== undefined && item !== ''))
}

/** What a setting is before someone fills it: only what a form can't tell from nothing is there. */
export function blank(schema: Setting): unknown {
  const choice = choiceOf(schema)
  if (choice)
    return { [choice.by]: choice.options[0]!.name, ...blank(choice.options[0]!.schema) as object }
  switch (schema.type) {
    case 'boolean': return false
    case 'array': return []
    case 'object': return Object.fromEntries(Object.entries(schema.properties ?? {})
      .filter(([name, one]) => schema.required?.includes(name) && ['boolean', 'array', 'object'].includes(one.type ?? ''))
      .map(([name, one]) => [name, blank(one)]))
    default: return schema.enum?.[0] ?? ''
  }
}

/** Whether what a step keeps has to be named in its settings. The name of anything else is up to its module. */
export const isNamed = (type: StepType | undefined): boolean => type?.kind === 'collect' || type?.kind === 'sample'

/** Those of a new step. One that has to be named is named after the step. */
export function settingsOf(type: StepType, step: string): Record<string, unknown> {
  const settings = blank({ type: 'object', ...type.settings }) as Record<string, unknown>
  return isNamed(type) ? { name: step, ...settings } : settings
}

/** What was typed, as the text of the flow has it. What can't be right is kept, for the problems to tell. Undefined to leave it out. */
export function typed(schema: Setting, text: string, isRequired: boolean): unknown {
  /* It can be anything: as YAML would read it */
  if (schema.type === undefined && !schema.enum)
    return text === '' ? undefined : parsed(text)
  if (schema.format === 'duration' && text !== '')
    return isoOf(text)
  const isNumber = schema.type === 'integer' || schema.type === 'number'
  if (text === '' && (isNumber || !isRequired))
    return undefined
  return isNumber && text.trim() !== '' && Number.isFinite(Number(text)) ? Number(text) : text
}

/** A text, unless it is a number, `true`, `false`, or a list or an object in JSON. */
function parsed(text: string): unknown {
  try {
    return JSON.parse(text) ?? text
  }
  catch {
    return text
  }
}

/** Whether an input of the run can be a setting, or be in it for a text. The server checks its value. */
export function takes(setting: Setting, input: Setting): boolean {
  if (setting.type === undefined)
    return true
  if (setting.type === 'string')
    return input.type !== undefined && input.type !== 'array' && (!setting.enum || input.type === 'string')
  return setting.type === input.type || setting.type === 'integer' && input.type === 'number'
}

/** Whether a setting is only what an input of the run is, as in `${day}`. */
export const isInput = (value: unknown): value is string => typeof value === 'string' && /^\$\{[^{}]*\}$/.test(value)

/** What an input of a run takes, in a word or two. */
export function kindOf({ type, format, enum: names }: Setting): string {
  if (names)
    return `one of ${names.join(', ')}`
  switch (type) {
    case 'integer':
    case 'number': return 'number'
    case 'boolean': return 'yes or no'
    case 'array': return 'list'
    case 'string': return format === 'date' ? 'date' : 'text'
    default: return 'any JSON'
  }
}

/** A value that an input of a run can take, to show how one is given. */
export function exampleOf({ type, format, default: usual, examples, enum: names, minimum }: Setting): unknown {
  const known = usual ?? examples?.[0] ?? names?.[0]
  if (known !== undefined)
    return known
  switch (type) {
    case 'integer':
    case 'number': return minimum ?? 1
    case 'boolean': return true
    case 'array': return ['one', 'two']
    case 'string': return format === 'date' ? '2026-12-25' : 'some text'
    default: return { any: 'JSON' }
  }
}

/** A setting in a few words, to read. */
export const toldOf = (value: unknown): string => typeof value === 'object' ? JSON.stringify(value) : String(value)

/** `1m30s` for `PT1M30S`. What isn't a duration stays as it is. */
export const shortOf = (value: unknown): string => String(value)
  .replace(/^P(?=\d|T\d)(?:\d+D)?(?:T(?:\d+H)?(?:\d+M)?(?:[\d.]+S)?)?$/, iso => iso.replace(/[PT]/g, '').toLowerCase())

/** `PT1M30S` for `1m30s` or `1m 30s`. What isn't a duration stays as it is. */
export function isoOf(text: string): string {
  const [, days = '', time = ''] = /^(\d+d)?((?:\d+h)?(?:\d+m)?(?:\d+(?:\.\d+)?s)?)$/i.exec(text.replace(/\s/g, '')) ?? []
  return days || time ? `P${days}${time && `T${time}`}`.toUpperCase() : text
}

/** What a record or a list has, on a line: `user: bob, password: SHOP_PASSWORD`. Empty if there is nothing in it. */
export function gistOf(value: unknown): string {
  if (Array.isArray(value))
    return value.some(isRecord) ? String(value.length) : value.join(', ')
  if (!isRecord(value))
    return String(value ?? '')
  if ('secret' in value)
    return gistOf(value.secret)
  return Object.entries(value).map(([name, one]) => [titleOf(name), gistOf(one)]).filter(([, gist]) => gist).map(told => told.join(': ')).join(', ')
}
