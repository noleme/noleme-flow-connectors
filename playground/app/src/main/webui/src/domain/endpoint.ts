import type { Problem } from '@/domain/flow'

/** `TEXT` sends a text as it is, and anything else as JSON. */
export type Format = 'JSON' | 'TEXT'

/** What a request is sent with. The inputs of `GET` and `DELETE` are in the address, and those of the others in a JSON object. */
export type Verb = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

export interface WantedEndpoint {
  verb: Verb
  /** The name that the flow gives to what is sent back. */
  result: string
  format: Format
  /** The keys of the inputs that a call can give. */
  asked: string[]
  /** As someone types them: for the other inputs, and for a call that leaves one out. */
  inputs: Record<string, string>
  /** How long an answer is sent again to the calls that give the same inputs, up to a day. Null: each call runs the flow. */
  cacheSeconds: number | null
  isOn: boolean
}

export interface Endpoint extends WantedEndpoint {
  flow: string
  /** When it was set as it is. */
  since: string
}

export interface ToldEndpoint {
  endpoint: Endpoint
  /** Where to call it, on the server. */
  path: string
  /** Why calls are refused, although it's on. */
  problems: Problem[]
}
