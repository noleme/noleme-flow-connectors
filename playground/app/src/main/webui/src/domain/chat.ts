/** What a chat is made of, as it comes. */
export type Said =
  /** What the person said. */
  | { kind: 'mine'; text: string }
  /** More of the answer, in Markdown. */
  | { kind: 'text'; text: string }
  | { kind: 'call'; id: string; tool: string; arguments: Record<string, unknown> }
  /** What a call gave is for the assistant only. */
  | { kind: 'called'; id: string; isRefused: boolean }
  /** A call that waits for whoever has the page open. */
  | { kind: 'ask'; id: string; tool: string; arguments: Record<string, unknown> }
  | { kind: 'failed'; message: string }

/** `ALWAYS` is for the rest of the chat. */
export type Reply = 'YES' | 'ALWAYS' | 'NO'

/** What the person has in front of them. */
export interface Seen { workspace: string; flow?: string }

export interface Call { kind: 'call'; id: string; tool: string; arguments: Record<string, unknown>; state: 'going' | 'done' | 'refused' }
export type Ask = Extract<Said, { kind: 'ask' }>

/** A line of the chat. */
export type Line = Extract<Said, { kind: 'mine' | 'text' | 'failed' }> | Call | Ask
