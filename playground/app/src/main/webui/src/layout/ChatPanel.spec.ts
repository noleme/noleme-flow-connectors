import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { Said } from '@/domain/chat'
import ChatPanel from '@/layout/ChatPanel.vue'
import { callsDone, chat, resume, startOver } from '@/services/tools/chat'

/** Writes the answer that the page reads. */
let answer: ReadableStreamDefaultController<Uint8Array>
let sent: { method: string; url: string; body: unknown }[]
let signal: AbortSignal | undefined
let status: number

beforeEach(() => {
  startOver()
  sessionStorage.clear()
  sent = []
  status = 200
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    if (options.method !== 'GET')
      sent.push({ method: options.method!, url, body: options.body ? JSON.parse(String(options.body)) : undefined })
    if (url === '/api/flows/f-1')
      return Response.json({ payload: { id: 'f-1', title: 'Night run' } })
    if (!url.endsWith('/messages'))
      return url.startsWith('/api/flows') ? new Response('{}', { status: 404 }) : Response.json({ payload: { id: 'c' } })
    signal = options.signal!
    if (status !== 200)
      return new Response('{"status":{"message":"It isn\'t there"}}', { status })
    return new Response(new ReadableStream<Uint8Array>({
      start(controller) {
        answer = controller
        signal!.addEventListener('abort', () => controller.error(new DOMException('', 'AbortError')))
      },
    }))
  }))
})
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

async function open() {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/flows/:id', component: { template: '<i />' } }, { path: '/:rest(.*)*', redirect: '/flows/f-1' }] })
  await router.push('/flows/f-1')
  const page = mount(ChatPanel, { global: { plugins: [router] }, attachTo: document.body })
  const settle = async () => {
    /* A stream takes a few turns */
    for (let i = 0; i < 5; i++)
      await flushPromises()
  }
  const say = async (text: string) => {
    await page.get('textarea').setValue(text)
    await page.get('textarea').trigger('keydown', { key: 'Enter' })
    await settle()
  }
  const raw = async (text: string) => {
    answer.enqueue(new TextEncoder().encode(text))
    await settle()
  }
  const comes = (...said: Said[]) => raw(said.map(one => `${JSON.stringify(one)}\n`).join(''))
  const button = (words: string) => page.findAll('button').find(one => one.text() === words)!
  return { page, router, say, raw, comes, settle, button }
}

it('writes the answer as it comes, wherever it is cut', async () => {
  const { page, say, raw, comes, settle, button } = await open()
  await say('What is it?')
  expect(sent).toEqual([{ method: 'POST', url: '/api/chats', body: undefined }, { method: 'POST', url: '/api/chats/c/messages', body: { text: 'What is it?', workspace: 'default', flow: 'f-1' } }])
  expect(page.get('.chat-mine').text()).toBe('What is it?')

  await raw('{"kind":"text","text":"A **fl')
  await raw('ow** in "}\n{"kind":"text",')
  await raw('"text":"YAML"}\n')
  expect(page.get('.chat-text').html()).toContain('<strong>flow</strong> in YAML')
  await comes({ kind: 'call', id: 't', tool: 'checkFlow', arguments: { yaml: 'steps: {}\n# more' } })
  expect(page.get('.chat-call').classes()).toContain('is-going')
  expect(page.get('.chat-call summary').text()).toContain('check flow steps: {}')
  const before = callsDone.value
  await comes({ kind: 'called', id: 't', isRefused: false })
  expect(page.get('.chat-call').classes()).toContain('is-done')
  expect(callsDone.value).toBe(before + 1)

  answer.close()
  await settle()
  expect(button('Send')).toBeDefined()
  await say('And?')
  expect(sent.at(-1)!.url).toBe('/api/chats/c/messages')
  expect(sent).toHaveLength(3)
})

it('asks before a call that changes something, and tells which flow it is about', async () => {
  const { page, say, comes, button } = await open()
  await say('Run it')
  await comes({ kind: 'ask', id: 'a', tool: 'run', arguments: { id: 'f-1', inputs: { day: 'today' } } })
  expect(page.get('.chat-ask h3').text()).toBe('Allow run?')
  expect(page.get('.chat-ask').text()).toContain('Night run')
  expect(page.get('.chat-ask pre').text()).toContain('"day": "today"')
  await button('Allow').trigger('click')
  expect(sent.at(-1)).toEqual({ method: 'PUT', url: '/api/chats/c/asks/a', body: { reply: 'YES' } })
  expect(page.find('.chat-ask').exists()).toBe(false)
})

/* What it writes can come from a page of the web */
it('shows no HTML nor image of an answer, and opens what is elsewhere apart', async () => {
  const { page, router, say, comes } = await open()
  const opened = vi.spyOn(window, 'open').mockReturnValue(null)
  await say('Hello')
  await comes({ kind: 'text', text: '<img src=x onerror=alert(1)> ![x](https://evil.example/?q=1) [bad](javascript:alert(1)) [run](/flows/f-2?run=r) [data](https://data.example/a) [file](/partner/rates.csv)' })
  expect(page.find('.chat-text img').exists()).toBe(false)
  const links = page.findAll('.chat-text a')
  expect(links.map(link => link.attributes('href'))).toEqual(['https://evil.example/?q=1', '/flows/f-2?run=r', 'https://data.example/a', '/partner/rates.csv'])
  expect(links.map(link => link.attributes('target'))).toEqual(['_blank', undefined, '_blank', undefined])
  await links[1]!.trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe('/flows/f-2?run=r')
  await links[2]!.trigger('click')
  expect(opened).toHaveBeenLastCalledWith('https://data.example/a', '_blank', 'noopener,noreferrer')
  /* Not one of the pages */
  await links[3]!.trigger('click')
  await flushPromises()
  expect(opened).toHaveBeenLastCalledWith(`${location.origin}/partner/rates.csv`, '_blank', 'noopener,noreferrer')
  expect(router.currentRoute.value.fullPath).toBe('/flows/f-2?run=r')
})

it('stops an answer, and starts over', async () => {
  const { page, say, comes, settle, button } = await open()
  await say('Go')
  await comes({ kind: 'call', id: 't', tool: 'run', arguments: {} }, { kind: 'ask', id: 'a', tool: 'run', arguments: {} })
  await button('Stop').trigger('click')
  await settle()
  expect(signal!.aborted).toBe(true)
  expect(sent.at(-1)).toEqual({ method: 'DELETE', url: '/api/chats/c/answer', body: undefined })
  expect(page.find('.chat-ask').exists()).toBe(false)
  expect(page.get('.chat-call').classes()).toContain('is-refused')
  expect(page.find('.form-error').exists()).toBe(false)

  await say('Again')
  await button('New chat').trigger('click')
  await settle()
  expect(signal!.aborted).toBe(true)
  expect(page.find('.chat-mine').exists()).toBe(false)
  await say('Other')
  expect(sent.filter(one => one.url === '/api/chats')).toHaveLength(2)
})

it('tells when the server forgot the chat, and goes on in another', async () => {
  const { page, say, button } = await open()
  status = 404
  await say('Hello')
  expect(page.get('.form-error').text()).toContain('The assistant forgot this chat')
  expect(button('Send')).toBeDefined()
  status = 200
  await say('Hello')
  expect(sent.filter(one => one.url === '/api/chats')).toHaveLength(2)
})

it('takes the chat up again when the page is loaded again, with what was said meanwhile', async () => {
  const first = await open()
  chat.isOpen = true
  await first.say('Go')
  await first.settle()
  const kept = sessionStorage.getItem('chat')!
  expect(JSON.parse(kept)).toEqual({ id: 'c', isOpen: true })
  /* As a page that is loaded */
  first.page.unmount()
  startOver()
  chat.isOpen = false
  await first.settle()
  sessionStorage.setItem('chat', kept)
  sent = []

  resume()
  const { page, comes, settle, button } = await open()
  expect(chat.isOpen).toBe(true)
  await comes({ kind: 'mine', text: 'Go' }, { kind: 'text', text: 'It ' }, { kind: 'call', id: 't', tool: 'run', arguments: {} }, { kind: 'called', id: 't', isRefused: false }, { kind: 'ask', id: 'a', tool: 'run', arguments: {} })
  expect(page.get('.chat-mine').text()).toBe('Go')
  expect(page.get('.chat-call').classes()).toContain('is-done')
  await button('Allow').trigger('click')
  expect(sent).toEqual([{ method: 'PUT', url: '/api/chats/c/asks/a', body: { reply: 'YES' } }])
  await comes({ kind: 'text', text: 'works' })
  answer.close()
  await settle()
  expect(page.findAll('.chat-text').map(one => one.text())).toEqual(['It', 'works'])
  expect(button('Send')).toBeDefined()
})
