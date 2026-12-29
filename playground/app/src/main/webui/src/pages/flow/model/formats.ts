import { parse, stringify } from 'yaml'

/** The same flow in JSON, which has no comments. Null if the text can't be read. */
export function toJson(yaml: string): string | null {
  try {
    return `${JSON.stringify(parse(yaml), null, 2)}\n`
  }
  catch {
    return null
  }
}

/** Quoted where a former YAML would read something else, as the server's may. */
export function ofJson(json: string): string {
  try {
    return stringify(JSON.parse(json), { compat: 'yaml-1.1', lineWidth: 0 })
  }
  catch (e) {
    throw new Error(`This isn't JSON: ${(e as Error).message}`)
  }
}
