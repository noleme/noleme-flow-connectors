import type { Reply, Said, Seen } from '@/domain/chat'
import { request, requestLines } from '@/services/api/client'

export const openChat = () => request<{ id: string }>('/api/chats', { method: 'POST' })

/** All that was said in it, then what comes until the answer is over. */
export const follow = (chat: string, signal: AbortSignal) => requestLines<Said>(`/api/chats/${chat}/messages`, { signal })

/** The answer. It goes on when nobody listens any more. */
export const sayIn = (chat: string, text: string, seen: Seen, signal: AbortSignal) => requestLines<Said>(`/api/chats/${chat}/messages`, { method: 'POST', body: { text, ...seen }, signal })

export const stopIn = (chat: string) => request<void>(`/api/chats/${chat}/answer`, { method: 'DELETE' })

export const replyTo = (chat: string, ask: string, reply: Reply) => request<void>(`/api/chats/${chat}/asks/${ask}`, { method: 'PUT', body: { reply } })
