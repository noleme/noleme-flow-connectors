import { reactive, ref, watch } from 'vue'
import type { Line, Reply, Said, Seen } from '@/domain/chat'
import { follow, openChat, replyTo, sayIn, stopIn } from '@/services/api/chats'
import { ApiError, errorText } from '@/services/api/client'

/** The chat with the assistant: it stays when the page changes. The server has it too, for a page that is loaded again. */
export const chat = reactive({ isOpen: false, lines: [] as Line[], isAnswering: false })

/** How many calls are over: each one may have changed what a page shows. */
export const callsDone = ref(0)

/** What the server calls it, once something was said. */
const id = ref<string | null>(null)
let answer: AbortController | null = null
/* The server takes no question while it stops an answer */
let stopping: Promise<unknown> = Promise.resolve()

/** Where this tab keeps which chat it has. */
const KEPT = 'chat'
watch([id, () => chat.isOpen], () => sessionStorage.setItem(KEPT, JSON.stringify({ id: id.value, isOpen: chat.isOpen })))

/** Takes the chat of this tab up again, with the answer that goes on meanwhile. */
export async function resume() {
  const kept = JSON.parse(sessionStorage.getItem(KEPT) ?? '{}') as { id?: string | null; isOpen?: boolean }
  chat.isOpen = kept.isOpen ?? false
  if (!kept.id)
    return
  id.value = kept.id
  await hear(signal => follow(kept.id!, signal))
}

export async function say(text: string, seen: Seen) {
  chat.lines.push({ kind: 'mine', text })
  await hear(async function* (signal) {
    await stopping
    id.value ??= (await openChat()).id
    yield* sayIn(id.value, text, seen, signal)
  })
}

async function hear(what: (signal: AbortSignal) => AsyncIterable<Said>) {
  const mine = answer = new AbortController()
  chat.isAnswering = true
  try {
    for await (const said of what(mine.signal))
      if (!mine.signal.aborted)
        take(said)
  }
  catch (error) {
    if (!mine.signal.aborted)
      chat.lines.push({ kind: 'failed', message: whyOf(error) })
  }
  /* Another chat can have begun */
  if (answer === mine)
    end()
}

function take(said: Said) {
  const last = chat.lines.at(-1)
  if (said.kind === 'text' && last?.kind === 'text')
    last.text += said.text
  else if (said.kind === 'call')
    chat.lines.push({ ...said, state: 'going' })
  else if (said.kind === 'called') {
    const call = chat.lines.find(line => line.kind === 'call' && line.id === said.id)
    if (call?.kind === 'call')
      call.state = said.isRefused ? 'refused' : 'done'
    callsDone.value++
  }
  else
    chat.lines.push(said)
}

function whyOf(error: unknown): string {
  if (!(error instanceof ApiError))
    return 'The answer was cut short: the server may have stopped.'
  if (error.status !== 404)
    return errorText(error)
  id.value = null
  return 'The assistant forgot this chat: it was idle for too long, or the playground was restarted. Your next message starts a new one.'
}

/** Nothing waits any more, whatever ended the answer. */
function end() {
  answer = null
  chat.isAnswering = false
  chat.lines = chat.lines.filter(line => line.kind !== 'ask')
  for (const line of chat.lines)
    if (line.kind === 'call' && line.state === 'going')
      line.state = 'refused'
}

export function stopAnswer() {
  if (answer && id.value)
    stopping = stopIn(id.value).catch(() => {})
  answer?.abort()
}

export function startOver() {
  stopAnswer()
  end()
  chat.lines = []
  id.value = null
}

export async function reply(ask: string, wanted: Reply) {
  chat.lines = chat.lines.filter(line => line.kind !== 'ask' || line.id !== ask)
  try {
    await replyTo(id.value!, ask, wanted)
  }
  catch (error) {
    chat.lines.push({ kind: 'failed', message: errorText(error) })
  }
}
