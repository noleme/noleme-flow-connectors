import { ref, watch } from 'vue'
import type { Verb } from '@/domain/endpoint'
import { keep, readKept } from '@/services/tools/kept'

/** What someone can send a request with, from a terminal. */
export const TOOLS = { curl: 'curl', httpie: 'HTTPie' }
export type Tool = keyof typeof TOOLS
export const TOOL_NAMES = Object.keys(TOOLS) as Tool[]
const KEY = 'playground.tool'

/** The one that the examples are for. It's kept for the next visit. */
export const tool = ref<Tool>(TOOL_NAMES.find(name => name === readKept(KEY)) ?? 'curl')
watch(tool, name => keep(KEY, name))

/** For a shell, whose quotes would end at one of the text. */
const quoted = (text: string) => `'${text.replaceAll("'", String.raw`'\''`)}'`
const plainOr = (text: string) => /^[\w.,/-]*$/.test(text) ? text : quoted(text)

export const isInAddress = (verb: Verb) => verb === 'GET' || verb === 'DELETE'

/** The command that sends the inputs of a flow. */
export function commandOf(tool: Tool, verb: Verb, address: string, headers: Record<string, string>, inputs: Record<string, unknown>): string {
  if (isInAddress(verb)) {
    const query = queryOf(inputs)
    const whole = query ? quoted(`${address}?${query}`) : address
    const lines = {
      curl: () => [`curl ${verb === 'GET' ? '' : `-X ${verb} `}${whole}`, ...Object.entries(headers).map(([name, value]) => `-H "${name}: ${value}"`)],
      httpie: () => [`http ${verb} ${whole}`, ...Object.entries(headers).map(([name, value]) => `${name}:${value}`)],
    }
    return lines[tool]().join(' \\\n  ')
  }
  const lines = {
    curl: () => [
      `curl ${verb === 'POST' ? '' : `-X ${verb} `}${address}`,
      ...Object.entries({ ...headers, 'Content-Type': 'application/json' }).map(([name, value]) => `-H "${name}: ${value}"`),
      `-d ${quoted(JSON.stringify(inputs))}`,
    ],
    httpie: () => [`http ${verb} ${address}`, ...Object.entries(headers).map(([name, value]) => `${name}:${value}`), ...itemsOf(inputs)],
  }
  return lines[tool]().join(' \\\n  ')
}

/** A list has its key once per item. */
function queryOf(inputs: Record<string, unknown>): string {
  const textOf = (value: unknown) => typeof value === 'string' ? value : JSON.stringify(value)
  return new URLSearchParams(Object.entries(inputs).flatMap(([key, value]) => [value].flat().map(one => [key, textOf(one)]))).toString()
}

/** `key=text`, and `key:=JSON` for the rest. Other signs in a key would mean something to HTTPie, as would the first one of a text. */
function itemsOf(body: Record<string, unknown>): string[] {
  if (!Object.keys(body).every(key => /^[\w-]+$/.test(key)))
    return [`--raw ${quoted(JSON.stringify(body))}`]
  return Object.entries(body).map(([key, value]) => typeof value === 'string' && !/^[=@]/.test(value) ? `${key}=${plainOr(value)}` : `${key}:=${plainOr(JSON.stringify(value))}`)
}
