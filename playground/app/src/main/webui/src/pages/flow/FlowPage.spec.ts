import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import type { StepType } from '@/domain/flow'
import type { ToldEndpoint } from '@/domain/endpoint'
import type { ToldSchedule } from '@/domain/schedule'
import FlowPage from '@/pages/flow/FlowPage.vue'
import type { Graph } from '@/pages/flow/model/graph'
import { callsDone } from '@/services/tools/chat'
import { me } from '@/services/tools/me'
import { workspaces } from '@/services/tools/workspace'

const TEXT = 'java.lang.String'
const type = (name: string, inputs: string[]): StepType => ({
  type: name, description: '', kind: 'pipe', connection: null, options: ['nonFatal', 'with'], inputs: inputs.map(one => ({ name: one, type: TEXT, accepts: [TEXT], isSetting: false })), outputs: [{ name: 'value', type: TEXT }],
  settings: { type: 'object', properties: { first: { type: 'integer' } } },
})
const YAML = 'steps:\n  a: { type: x.start } # first\n  b: { type: x.go, in: a }\n  c: { type: x.go, in: b }\n'

/* Stands for the drawing, which needs a real browser: it tells what someone does with the mouse */
const FlowCanvas = defineComponent({ props: ['graph', 'selected', 'isEditable'], emits: ['select', 'move', 'arrange', 'link', 'remove', 'add', 'undo', 'redo', 'unframe', 'toggle', 'define', 'pick', 'open'], setup: (_, { expose }) => expose({ press, placeAt: (point: unknown) => point, center, recenter: () => {} }), template: '<i />' })
const press = vi.fn()
const center = vi.fn()
/* What needs a place on the screen, where nothing is drawn */
Element.prototype.scrollIntoView = () => {}
/** How many runs the server says can be stopped. */
let going: number
let schedule: ToldSchedule | null
let endpoint: ToldEndpoint | null
let sent: { method: string; url: string; body: unknown }[]
let answers: Record<string, unknown>
/** What the server says instead, by address. */
let refusals: Record<string, string>

beforeEach(() => {
  localStorage.clear()
  sent = []
  going = 0
  schedule = null
  endpoint = null
  refusals = {}
  window.history.replaceState(null, '')
  answers = {
    '/api/flows/f': { id: 'f', name: 'flow', title: 'flow', workspace: 'default', version: 1, yaml: YAML, updatedAt: '', layout: {} },
    '/api/modules': [
      { name: 'x', description: '', pictogram: null, connection: null, types: [type('x.start', []), type('x.go', ['value'])], wrappers: [{ wrapper: 'x.retry', description: 'Again', settings: { properties: { attempts: { type: 'integer' } } } }] },
      { name: 'web', description: '', pictogram: 'M1 1', connection: { type: 'web', description: 'A server', settings: { properties: { base: { type: 'string' } } } }, types: [], wrappers: [] },
    ],
    '/api/check': { definition: {}, problems: [], inputs: [] },
    '/api/inside': { inputs: { value: 'in0' }, nodes: [{ id: 'n0', kind: 'pipe', label: 'go', at: null, slices: [], from: ['in0'], settings: [] }], outputs: { value: 'n0' } },
    '/api/flows/f/versions': [{ version: 2, savedAt: '2026-12-26T10:00:00Z' }, { version: 1, savedAt: '2026-12-26T09:00:00Z' }],
    '/api/flows/f/versions/2': { yaml: YAML },
    '/api/flows/f/versions/1': { yaml: 'steps: {}\n' },
  }
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    if (options.method && options.method !== 'GET')
      sent.push({ method: options.method, url, body: options.body ? JSON.parse(String(options.body)) : undefined })
    if (options.method === 'PUT' && refusals[url])
      return new Response(JSON.stringify({ status: { message: refusals[url] } }), { status: 409, headers: { 'Content-Type': 'application/json' } })
    return new Response(JSON.stringify({ payload: url.endsWith('/going') ? going : url.endsWith('/schedule') ? schedule : url.endsWith('/endpoint') ? endpoint : answers[url.split('?')[0]!] ?? (url.startsWith('/api/activations?') ? { items: [], total: 0 } : []) }), { headers: { 'Content-Type': 'application/json' } })
  }))
})
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

async function open() {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/flows/:id', component: FlowPage, props: true }, { path: '/', component: { template: '<i />' } }] })
  await router.push('/flows/f')
  const page = mount(RouterView, { global: { plugins: [router], stubs: { FlowCanvas } }, attachTo: document.body })
  await flushPromises()
  const canvas = page.findComponent(FlowCanvas)
  const text = () => page.findAll('.cm-line').map(line => line.element.textContent).join('\n')
  const act = async (...event: unknown[]) => {
    canvas.vm.$emit(...event as [never])
    await flushPromises()
  }
  const button = (words: string) => page.findAll('.flow-bar button').find(one => one.text() === words)!
  return { page, canvas, text, act, router, button }
}
const places = () => sent.filter(one => one.url.endsWith('/layout')).map(one => one.body as Record<string, { x: number; y: number }>)

it('puts a retry around a step, and takes it off', async () => {
  answers['/api/variables'] = [{ name: 'app.tries', description: '', schema: { type: 'number' }, example: 3 }]
  const { page, canvas, text, act } = await open()
  const around = () => (canvas.props('graph') as Graph).steps[1]!.around.map(frame => frame.name)
  await act('add', { x: 0, y: 0, after: 'b', at: null, link: null, isAround: true })
  expect(page.findAll('.menu-type b').map(one => one.text())).toEqual(['non-fatal', 'retry'])
  await page.findAll('.menu-type').at(-1)!.trigger('click')
  await flushPromises()
  expect(text()).toContain('b: { type: x.go, in: a, with: { x.retry: {} } }')
  expect(around()).toEqual(['retry'])
  expect(page.findAll('[data-frame="x.retry"] .setting-inputs option').map(one => one.text())).toEqual(['${ }', 'app.tries'])
  await page.find('[data-frame="x.retry"] input').setValue('5')
  expect(text()).toContain('x.retry: { attempts: 5 }')

  await act('add', { x: 1, y: 0, after: 'b', at: null, link: null, isAround: true })
  await page.find('.menu-type').trigger('click')
  await flushPromises()
  expect(text()).toContain('nonFatal: true')
  expect(around()).toEqual(['non-fatal', 'retry'])

  await act('add', { x: 2, y: 0, after: 'c', at: null, link: null })
  expect(page.findAll('.menu summary').map(one => one.text())).toEqual(['wrap c 2', 'x 2'])
  await page.find('.menu input').setValue('a')
  expect(page.findAll('.menu-type b').map(one => one.text())).toEqual(['x.start', 'non-fatal', 'retry'])
  await page.find('.menu input').trigger('keydown', { key: 'Escape' })

  await act('unframe', 'b', 'x.retry')
  await act('unframe', 'b', 'nonFatal')
  expect(text()).toBe(YAML)
})

it('sends what a step fails for to others', async () => {
  const FAILED = 'com.noleme.flow.connect.module.item.Failed'
  const go = type('x.go', ['value']), over = { ...type('x.is-over', ['value']), outputs: [{ name: 'value', type: 'java.lang.Boolean' }] }
  go.options.push('onError')
  go.inputs[0]!.accepts.push(FAILED)
  answers['/api/modules'] = [{ name: 'x', description: '', pictogram: null, connection: null, types: [type('x.start', []), go, over], wrappers: [] }]
  answers['/api/flows/f'] = { id: 'f', name: 'flow', title: 'flow', workspace: 'default', version: 1, yaml: YAML.replace('in: b }', 'in: b }\n  over: { type: x.is-over, in: a }'), updatedAt: '', layout: {} }
  const { page, canvas, text, act } = await open()
  const wrap = async (index: number) => {
    await act('add', { x: index, y: 0, after: 'b', at: null, link: null, isAround: true })
    await page.findAll('.menu-type')[index]!.trigger('click')
    await flushPromises()
  }
  const card = (name: string) => page.get(`[data-frame="onError.${name}"]`)
  await wrap(1)
  expect(text()).toContain('b: { type: x.go, in: a, onError: { failed: {} } }')
  await act('link', 'b', 'failed', 'c', 'value')
  expect(text()).toContain('c: { type: x.go, in: b.failed }')

  await card('failed').get('input').setValue('value')
  expect(card('failed').get('.setting-wrong').text()).toBe('The step already gives value')
  await card('failed').get('input').setValue('late')
  expect(text()).toContain('c: { type: x.go, in: b.late }')

  await card('late').get('select').setValue('matching')
  await card('late').get('[aria-label="matching"]').setValue('HTTP 404')
  expect(text()).toContain('late: { matching: HTTP 404 }')
  await card('late').get('select').setValue('type')
  await card('late').get('[aria-label="type"]').setValue('IOException')
  expect(text()).toContain('late: { type: IOException }')
  await card('late').get('select').setValue('if')
  expect(card('late').findAll('select')[1]!.findAll('option').map(one => one.text())).toEqual(['Not linked', 'over: Boolean'])
  await act('link', 'over', 'value', 'b', 'if late')
  expect(text()).toContain('late: { if: over }')
  await act('remove', [], (canvas.props('graph') as Graph).links.filter(link => link.input === 'if late'))
  expect(text()).toContain('late: { if: "" }')

  await wrap(1)
  expect(text()).toContain('onError: { late: { if: "" }, failed: {} }')
  await card('failed').get('[aria-label="Try failed sooner"]').trigger('click')
  expect(text()).toContain('onError: { failed: {}, late: { if: "" } }')
  await act('unframe', 'b', 'onError.failed')
  await card('late').get('[aria-label="Remove late"]').trigger('click')
  expect(text()).toContain('b: { type: x.go, in: a }\n  c: { type: x.go }')
})

it('adds a step after another, and takes it back', async () => {
  const { page, canvas, text, act } = await open()
  await act('add', { x: 0, y: 0, after: 'c', at: null, link: null })
  await page.findAll('.menu-type').find(one => one.text().startsWith('x.go'))!.trigger('click')
  await flushPromises()
  expect(text()).toContain('go:\n    type: x.go\n    in: c')
  expect(text()).toContain('# first')
  expect(canvas.props('selected')).toEqual(['go'])
  expect(places()).toEqual([])

  document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', metaKey: true, bubbles: true }))
  await flushPromises()
  expect(text()).toBe(YAML)
  expect(canvas.props('selected')).toEqual([])
})

it('keeps every place once a step was put somewhere', async () => {
  const { page, act } = await open()
  await act('add', { x: 0, y: 0, after: null, at: { x: 500, y: 300 }, link: null })
  await page.findAll('.menu-type')[0]!.trigger('click')
  await flushPromises()
  expect(Object.keys(places()[0]!)).toEqual(['a', 'b', 'c', 'start'])
  expect(places()[0]!.start).toEqual({ x: 500, y: 300 })

  await act('select', ['start'])
  await page.find('.step-panel input').setValue('begin')
  await flushPromises()
  expect(places().at(-1)!.begin).toEqual({ x: 500, y: 300 })
})

it('links, unlinks and removes', async () => {
  const { page, text, act } = await open()
  await act('link', 'a', 'value', 'c', 'value')
  expect(text()).toContain('c: { type: x.go, in: a }')
  await act('remove', [], [{ id: 'b/0', from: 'a', output: 'value', to: 'b', input: 'value' }])
  expect(text()).toContain('b: { type: x.go }')
  expect(places().at(-1)!.b!.x).toBeGreaterThan(0)
  await act('remove', ['a', 'b'], [])
  expect(text()).toBe('steps:\n  c: { type: x.go }\n')
})

it('takes off the value of an input that is linked, if a setting gives it one', async () => {
  const flow: StepType = { ...type('flows.report', ['day']), settings: { properties: { day: { type: 'string' }, first: { type: 'integer' } }, required: ['day'] } }
  flow.inputs[0]!.isSetting = true
  const others = fetch
  const answers: Record<string, unknown> = {
    '/api/modules': [{ name: 'x', description: '', pictogram: null, connection: null, types: [type('x.start', []), type('x.go', ['first']), flow], wrappers: [] }],
    '/api/flows/f': { id: 'f', name: 'flow', title: 'flow', workspace: 'default', version: 1, yaml: 'steps:\n  a: { type: x.start }\n  b: { type: flows.report, config: { day: today, first: 5 } }\n  c: { type: x.go, config: { first: 5 } }\n', updatedAt: '', layout: {} },
  }
  vi.stubGlobal('fetch', (url: string, options: RequestInit) => {
    const answer = answers[url.split('?')[0]!]
    return answer ? Promise.resolve(new Response(JSON.stringify({ payload: answer }), { headers: { 'Content-Type': 'application/json' } })) : others(url, options)
  })
  const { page, text, act } = await open()
  await act('link', 'a', 'value', 'b', 'day')
  expect(text()).toContain('b: { type: flows.report, in: a, config: { first: 5 } }')
  await act('link', 'a', 'value', 'c', 'first')
  expect(text()).toContain('c: { type: x.go, in: a, config: { first: 5 } }')

  await act('add', { x: 0, y: 0, after: 'a', at: null, link: null })
  await page.findAll('.menu-type').find(one => one.text().includes('flows.report'))!.trigger('click')
  expect(text()).toContain('report:\n    type: flows.report\n    in: a')
  expect(text()).not.toContain('day')
})

it('adds a step at the end of a link that was let go', async () => {
  const { page, text, act } = await open()
  await act('add', { x: 0, y: 0, after: null, at: { x: 500, y: 300 }, link: { step: 'a', port: 'value', isOutput: true } })
  expect(page.findAll('.menu-type b').map(one => one.text())).toEqual(['x.go'])
  await page.find('.menu-type').trigger('click')
  expect(text()).toContain('go:\n    type: x.go\n    in: a')

  await act('add', { x: 0, y: 0, after: null, at: { x: 0, y: 300 }, link: { step: 'b', port: 'value', isOutput: false } })
  await page.find('.menu-type').trigger('click')
  expect(text()).toContain('b: { type: x.go, in: start }')

  await act('add', { x: 0, y: 0, after: null, at: { x: 0, y: 300 }, link: { step: 'b', port: 'value', isOutput: false } })
  const before = text()
  await page.find('.menu input').trigger('keydown', { key: 'Escape' })
  expect(page.find('.menu').exists()).toBe(false)
  expect(text()).toBe(before)
})

it('writes the connections of the flow in its text', async () => {
  const { page, text } = await open()
  const button = (name: string) => page.findAll('button').find(one => one.text() === name)!
  await button('Connections').trigger('click')
  await page.find('.dropdown-item').trigger('click')
  await page.findAll('.connection input')[1]!.setValue('http://x/')
  expect(text()).toContain('connections:\n  my-web:\n    type: web\n    config: { base: http://x/ }\n\nsteps:\n')
  await page.find('.connection input').setValue('partner')
  await page.find('.connection input').trigger('change')
  expect(text()).toContain('  partner:\n    type: web')
  await button('Remove this connection').trigger('click')
  expect(text()).not.toContain('connections')
  expect(text()).toContain('# first')
})

it('opens a slice, and asks what is in it again only when its step changes', async () => {
  const { page, canvas, act } = await open()
  const asked = () => sent.filter(one => one.url === '/api/inside?workspace=default').map(one => (one.body as { step: string }).step)
  const inside = () => (canvas.props('graph') as Graph).steps.map(step => step.inside?.nodes.map(node => node.label))
  await act('toggle', 'b')
  expect(inside()).toEqual([undefined, ['value', 'go', 'value'], undefined])
  await act('link', 'a', 'value', 'c', 'value')
  expect(asked()).toEqual(['b'])
  await act('select', ['b'])
  await page.get('[aria-label="first"]').setValue('3')
  await flushPromises()
  expect(asked()).toEqual(['b', 'b'])
  await act('toggle', 'b')
  expect(inside()).toEqual([undefined, undefined, undefined])
})

it('changes a step inside a flow for one use of it', async () => {
  const { page, canvas, text, act } = await open()
  const step = { type: 'x.go', in: 'text', config: { first: 1 } }
  /* Its setting takes the input, until it is changed */
  const answer = (yaml: string) => ({ inputs: { value: 'in0' }, nodes: [{ id: 'n0', kind: 'pipe', label: 'go', at: 'x.go', slices: [], from: ['in0'], settings: yaml.includes('first: 5') ? [] : ['in0'], step }], outputs: { value: 'n0' } })
  const others = fetch
  vi.stubGlobal('fetch', (url: string, options: RequestInit) => url.startsWith('/api/inside') ? Promise.resolve(new Response(JSON.stringify({ payload: answer(JSON.parse(String(options.body)).yaml) }), { headers: { 'Content-Type': 'application/json' } })) : others(url, options))
  const inner = () => (canvas.props('graph') as Graph).steps[1]!.inside!.nodes.find(node => node.label === 'go')!.here!
  const dotted = () => (canvas.props('graph') as Graph).steps[1]!.inside!.settings.length
  await act('toggle', 'b')
  await act('select', ['b'])
  await act('pick', 'b', 'go')
  expect(dotted()).toBe(1)
  expect(page.find('.step-panel').text()).toContain('go, a step inside b')
  expect(inner()).toMatchObject({ isChanged: false, around: [] })
  const field = page.find<HTMLInputElement>('.step-panel input')
  expect(field.element.value).toBe('1')

  await field.setValue('5')
  expect(text()).toContain('b: { type: x.go, in: a, inside: { go: { config: { first: 5 } } } }')
  expect(page.find('.setting-source').text()).toContain('In its flow: 1')
  await flushPromises()
  expect(dotted()).toBe(0)
  await act('add', { x: 0, y: 0, after: 'b/go', at: null, link: null, isAround: true })
  await page.findAll('.menu-type').at(-1)!.trigger('click')
  await flushPromises()
  expect(inner()).toMatchObject({ isChanged: true, around: [{ id: 'x.retry' }] })
  expect(page.find('.step-panel').text()).toContain('go, a step inside b')

  /* Not the whole step that it is in */
  press.mockClear()
  document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Delete', bubbles: true }))
  expect(press).not.toHaveBeenCalled()

  await act('pick', 'b', undefined)
  expect(page.find('.step-panel').text()).toContain('Changed inside')
  await page.find('[aria-label="Reset go"]').trigger('click')
  expect(text()).toBe(YAML)
  await flushPromises()
  expect(dotted()).toBe(1)
})

it('gives another title to the flow, and tells what others use it by', async () => {
  const { page } = await open()
  const title = page.find<HTMLInputElement>('h1 input')
  expect(document.title).toBe(`Flow playground · ${title.element.value}`)
  await title.setValue(' Orders ')
  await flushPromises()
  expect(document.title).toBe('Flow playground · Orders')
  expect(sent.at(-1)).toEqual({ method: 'PUT', url: '/api/flows/f/title', body: { title: 'Orders' } })
  expect(title.element.value).toBe('Orders')
  expect(page.find('.flow-version').text()).toBe('flows.flow')
  await title.setValue(' ')
  await flushPromises()
  expect(title.element.value).toBe('Orders')
  expect(sent.filter(one => one.url.endsWith('/title'))).toHaveLength(1)
})

it('keeps the title that is being typed when the page looks at the server again', async () => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
  try {
    const { page } = await open()
    const title = page.find<HTMLInputElement>('h1 input')
    title.element.value = 'Ord'
    await title.trigger('input')
    schedule = { schedule: { flow: 'f', when: { kind: 'every', many: 1, unit: 'DAYS' }, inputs: {}, isOn: true, since: '2027-01-04T10:00:00Z', skipped: 0, next: null }, next: [] }
    vi.advanceTimersByTime(2_000)
    await flushPromises()
    expect(page.find('.flow-schedule').exists()).toBe(true)
    expect(title.element.value).toBe('Ord')
    await title.trigger('blur')
    expect(title.element.value).toBe('flow')
  }
  finally {
    vi.useRealTimers()
  }
})

it('has the tabs of the panel in order', async () => {
  const { page } = await open()
  expect(page.findAll('.flow-panel .flow-tab').map(tab => tab.text())).toEqual(['Debug', 'Versions', 'Runs', 'Results', 'Timeline', 'Log', 'Metrics'])
})

it('tells what the last save changed, and takes a version back as an edit', async () => {
  const { page, text, act } = await open()
  await page.findAll('.flow-tab').find(tab => tab.text() === 'Versions')!.trigger('click')
  await flushPromises()
  expect(page.findAll('.diff .is-removed').map(line => line.text())).toEqual(['- steps: {}'])
  expect(page.findAll('.diff .is-added')).toHaveLength(4)
  await page.get('.versions-bar button').trigger('click')
  await flushPromises()
  expect(text()).toBe('steps: {}\n')
  await act('undo')
  expect(text()).toBe(YAML)
})

it('tells that what was typed hides a newer version, and gives that one', async () => {
  localStorage.setItem('playground.draft.f', JSON.stringify({ version: 0, yaml: 'steps:\n  mine: { type: x.start }\n' }))
  const { page, text } = await open()
  expect(text()).toContain('mine')
  expect(page.get('.flow-message').text()).toContain('This is version 0 with your unsaved changes. The latest version is 1.')
  await page.findAll('.flow-message button').at(-1)!.trigger('click')
  await flushPromises()
  expect(text()).toContain('a: { type: x.start }')
  expect([page.find('.flow-message').exists(), localStorage.getItem('playground.draft.f')]).toEqual([false, null])
})

it('saves over the version of someone else once that is chosen', async () => {
  localStorage.setItem('playground.draft.f', JSON.stringify({ version: 1, yaml: 'steps:\n  mine: { type: x.start }\n' }))
  const { page, text, button } = await open()
  refusals['/api/flows/f'] = 'This flow was changed since you opened it'
  await button('Save').trigger('click')
  await flushPromises()
  expect(page.get('.flow-message span').text()).toBe(refusals['/api/flows/f'])
  expect(page.findAll('.flow-message button').map(one => one.text())).toEqual(['Save mine as the next version', 'Discard mine and load the latest version'])

  refusals = {}
  answers['/api/flows/f'] = { id: 'f', name: 'flow', title: 'flow', workspace: 'default', version: 3, yaml: 'steps:\n  theirs: { type: x.start }\n', updatedAt: '', layout: {} }
  await page.get('.flow-message button').trigger('click')
  await flushPromises()
  expect(sent.filter(one => one.url === '/api/flows/f').map(one => one.body)).toEqual([1, 3].map(version => ({ version, yaml: 'steps:\n  mine: { type: x.start }\n' })))
  expect(text()).toContain('mine')
})

it('keeps what was typed for whoever typed it, when others sign in on the same browser', async () => {
  const everyone = me.value
  const openAs = async (id: string) => {
    me.value = { ...everyone, isLogin: true, id }
    return open()
  }
  localStorage.setItem('playground.draft.ann.f', JSON.stringify({ version: 1, yaml: 'steps:\n  mine: { type: x.start }\n' }))
  expect((await openAs('bob')).text()).toBe(YAML)
  expect((await openAs('ann')).text()).toContain('mine')
  me.value = everyone
})

it('has no such message for changes to the last version', async () => {
  localStorage.setItem('playground.draft.f', JSON.stringify({ version: 1, yaml: 'steps:\n  mine: { type: x.start }\n' }))
  const { page } = await open()
  expect(page.find('.flow-message').exists()).toBe(false)
})

it('gives keys to the graph, unless someone types', async () => {
  const { page, canvas, act } = await open()
  await act('select', ['a'])
  page.find('.step-panel input').element.dispatchEvent(new KeyboardEvent('keydown', { key: 'Backspace', bubbles: true }))
  expect(press).not.toHaveBeenCalled()
  document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Backspace', bubbles: true }))
  expect(press).toHaveBeenCalledOnce()
  expect(canvas.props('isEditable')).toBe(true)
})

it('copies steps to the clipboard, and pastes them where the mouse is', async () => {
  const { page, canvas, text, act } = await open()
  const clipboard: Record<string, string> = {}
  const fire = async (type: string, target: Element = document.body) => {
    const clipboardData = { setData: (kind: string, value: string) => { clipboard[kind] = value }, getData: (kind: string) => clipboard[kind] ?? '' }
    target.dispatchEvent(Object.assign(new Event(type, { bubbles: true, cancelable: true }), { clipboardData }))
    await flushPromises()
  }
  await fire('copy')
  expect(clipboard).toEqual({})
  await act('move', { b: { x: 300, y: 0 }, c: { x: 600, y: 50 } })
  await act('select', ['b', 'c'])
  window.getSelection()!.selectAllChildren(page.find('.step-panel h2').element)
  await fire('copy')
  expect(clipboard).toEqual({})
  await page.find('.flow-canvas i').trigger('pointerdown')
  await fire('copy')
  expect(clipboard['text/plain']).toBe('steps:\n  b: { type: x.go }\n  c: { type: x.go, in: b }\n')

  await page.find('.flow-canvas').trigger('pointermove', { clientX: 1000, clientY: 1000 })
  await fire('paste')
  expect(text()).toBe(YAML + '  b-2: { type: x.go }\n  c-2: { type: x.go, in: b-2 }\n')
  expect(canvas.props('selected')).toEqual(['b-2', 'c-2'])
  const { b, c, 'b-2': first, 'c-2': second } = places().at(-1)!
  expect([b, c]).toEqual([{ x: 300, y: 0 }, { x: 600, y: 50 }])
  expect([second!.x - first!.x, second!.y - first!.y]).toEqual([300, 50])
  expect([first!.x < 1000 && second!.x + 200 > 1000, first!.y < 1000 && second!.y + 76 > 1000]).toEqual([true, true])

  await fire('cut')
  expect(text()).toBe(YAML)
  expect(clipboard['text/plain']).toContain('c-2: { type: x.go, in: b-2 }')

  clipboard['text/plain'] = 'steps:\n  far: { type: x.start }\n'
  await fire('paste', page.find('.flow-bar input').element)
  expect(text()).toBe(YAML)
  clipboard['text/plain'] = 'hello'
  await fire('paste')
  expect(text()).toBe(YAML)
  expect(page.find('.flow-message').text()).toContain('There is no step')
})

it('stops all the runs of the flow, and counts those that others started', async () => {
  const { page } = await open()
  const buttons = () => page.findAll('.flow-run button:not(.run-cog)').map(one => one.text())
  expect(buttons()).toEqual(['Run'])

  going = 2
  await vi.waitFor(() => expect(buttons()).toEqual(['Run', 'Stop all 2']), 3_000)

  const asked = page.find('.btn-stop').trigger('click')
  going = 0
  await asked
  await flushPromises()
  expect(sent.at(-1)).toMatchObject({ method: 'POST', url: '/api/flows/f/stop' })
  expect(buttons()).toEqual(['Run'])
})

it('goes to the flow that a step is', async () => {
  answers['/api/flows/named/other'] = { id: 'g' }
  const { page, act } = await open()
  await act('define', 'other')
  expect(page.vm.$router.currentRoute.value.path).toBe('/flows/g')
})

it('tells that a flow is an API, and what answers a call', async () => {
  answers['/api/flows/f'] = { ...answers['/api/flows/f'] as object, yaml: 'steps:\n  a: { type: x.keep, config: { name: first } }\n  b: { type: x.keep }\n  c: { type: x.start, config: { name: other } }\n  d: { type: x.keep, config: { name: last } }\n' }
  const [x] = answers['/api/modules'] as { types: StepType[] }[]
  x!.types.push({ ...type('x.keep', ['value']), kind: 'collect' })
  endpoint = { endpoint: { flow: 'f', verb: 'POST', result: 'last', format: 'JSON', asked: [], inputs: {}, cacheSeconds: null, isOn: true, since: '2027-01-04T10:00:00Z' }, path: '/api/flows/run/f', problems: [] }
  const { page } = await open()
  expect([page.get('.flow-schedule').text(), page.get('.flow-schedule').classes('wrong')]).toEqual(['API', false])
  await page.get('.flow-schedule').trigger('click')
  await flushPromises()
  expect(page.findAll('.run-section[open] .schedule-when option').map(one => one.text())).toEqual(['first', 'last'])

  /* What is saved can take away what it needs */
  endpoint = { ...endpoint, problems: [{ step: null, setting: null, message: 'it has no result named last' }] }
  callsDone.value++
  await flushPromises()
  expect([page.get('.flow-schedule').classes('wrong'), page.get('.flow-schedule').attributes('title')]).toEqual([true, "It can't be called: it has no result named last"])
})

it('leaves a flow that is always active to its schedule', async () => {
  schedule = { schedule: { flow: 'f', when: { kind: 'always' }, inputs: {}, isOn: true, since: '2027-01-04T10:00:00Z', skipped: 0, next: null }, next: [] }
  const { page } = await open()
  expect(page.get('.btn-go').attributes()).toMatchObject({ disabled: '', title: expect.stringContaining('always active') })
  expect(page.get('.flow-schedule').text()).toBe('always active')
  await page.get('.flow-schedule').trigger('click')
  expect(page.get('.run-section[open] .switch [aria-pressed="true"]').text()).toBe('Always active')
})

it('shows the run that starts with what was just saved, if the flow is always active', async () => {
  vi.stubGlobal('EventSource', class { addEventListener() {} close() {} })
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
  try {
    schedule = { schedule: { flow: 'f', when: { kind: 'always' }, inputs: {}, isOn: true, since: '2027-01-04T10:00:00Z', skipped: 0, next: null }, next: [] }
    const { act, button, router } = await open()
    answers['/api/activations'] = { items: [{ id: 'new' }], total: 1 }
    answers['/api/activations/new'] = { activation: { id: 'new', state: 'RUNNING' }, yaml: YAML, outcome: null }
    const look = async () => {
      vi.advanceTimersByTime(2_000)
      await flushPromises()
      return router.currentRoute.value.query
    }
    going = 1
    expect(await look(), 'nothing was saved').toEqual({})

    going = 0
    await act('remove', ['c'])
    answers['/api/flows/f'] = { ...answers['/api/flows/f'] as object, version: 2 }
    await button('Save').trigger('click')
    await flushPromises()
    expect(await look(), 'the former one is stopping').toEqual({})
    going = 1
    expect(await look()).toEqual({ run: 'new' })
  }
  finally {
    vi.useRealTimers()
  }
})

/** As a blueprint that was just taken. */
function unnamed() {
  answers['/api/flows/f'] = { ...answers['/api/flows/f'] as object, name: null, title: 'files-to-database', version: 0 }
}

it('asks for the name of a new flow when it is saved', async () => {
  unnamed()
  const { page, button } = await open()
  expect(page.findAll('.flow-version').map(one => one.text())).toEqual(['not saved yet'])
  await button('Save').trigger('click')
  const field = page.get<HTMLInputElement>('dialog input')
  expect(field.element.value).toBe('files-to-database')
  refusals['/api/flows/f'] = 'There is already a flow named files-to-database'
  await page.get('dialog form').trigger('submit')
  await flushPromises()
  expect(page.get('dialog .form-error').text()).toBe(refusals['/api/flows/f'])

  refusals = {}
  answers['/api/flows/f'] = { ...answers['/api/flows/f'] as object, name: 'mine', title: 'mine', version: 1 }
  await field.setValue(' mine ')
  await page.get('dialog form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)).toEqual({ method: 'PUT', url: '/api/flows/f', body: { version: 0, name: 'mine', yaml: YAML } })
  expect([page.find('dialog').exists(), page.get('.flow-version').text(), button('Save').attributes('disabled')]).toEqual([false, 'version 1', ''])
})

it('leaves nothing of a blueprint that was only looked at', async () => {
  const deleted = () => sent.filter(one => one.method === 'DELETE').map(one => one.url)
  unnamed()
  window.history.replaceState({ isOffered: true }, '')
  const { router } = await open()
  await router.push('/')
  expect(deleted()).toEqual(['/api/flows/f'])

  sent = []
  const { router: again, act } = await open()
  await act('remove', ['c'])
  await again.push('/')
  expect(deleted()).toEqual([])
  localStorage.clear()

  /* As one that comes from a text of someone's */
  window.history.replaceState({ isOffered: false }, '')
  await (await open()).router.push('/')
  expect(deleted()).toEqual([])
})

it('goes to another workspace, with what it can use there', async () => {
  workspaces.value = ['default', 'team'].map(id => ({ id, name: id, description: '', badge: '', version: 1, yaml: '', flows: 1, connections: 0, isDemo: false }))
  answers['/api/workspaces'] = workspaces.value
  const { page } = await open()
  const asked = vi.mocked(fetch).mock.calls.length
  await page.get('[aria-label="Workspace"]').setValue('team')
  await flushPromises()
  expect(sent.find(one => one.url.endsWith('/workspace'))).toEqual({ method: 'PUT', url: '/api/flows/f/workspace', body: { workspace: 'team' } })
  expect(vi.mocked(fetch).mock.calls.slice(asked).map(([url]) => url)).toEqual(expect.arrayContaining(['/api/modules?workspace=team', '/api/check?workspace=team', '/api/workspaces']))
  expect(page.get<HTMLSelectElement>('[aria-label="Workspace"]').element.value).toBe('team')
  workspaces.value = []
})

it('is shared as YAML or as JSON', async () => {
  const writeText = vi.fn(async () => {})
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  const { page, button } = await open()
  await button('Share').trigger('click')
  await page.findAll('dialog button').find(one => one.text() === 'Copy')!.trigger('click')
  expect(writeText).toHaveBeenLastCalledWith(YAML)
  await page.findAll('.switch button').find(one => one.text() === 'JSON')!.trigger('click')
  await page.findAll('dialog button').find(one => one.text() === 'Copy')!.trigger('click')
  await flushPromises()
  expect(JSON.parse(String((writeText.mock.calls.at(-1) as unknown[])[0])).steps.b).toEqual({ type: 'x.go', in: 'a' })
  expect(page.get('dialog [role="status"]').text()).toBe('Copied')
  expect(page.get('dialog a').attributes('download')).toBe('flow.json')
})

it('shows the version that the assistant saved, unless something was typed', async () => {
  const { page, text, act } = await open()
  const saved = (version: number, yaml: string) => { answers['/api/flows/f'] = { ...answers['/api/flows/f'] as object, version, yaml } }
  saved(2, 'steps:\n  a: { type: x.start }\n')
  callsDone.value++
  await flushPromises()
  expect(text()).toBe('steps:\n  a: { type: x.start }\n')
  expect(page.get('.flow-bar').text()).toContain('version 2')

  await act('remove', ['a'], [])
  const typed = text()
  saved(3, 'steps: {}\n')
  callsDone.value++
  await flushPromises()
  expect(text()).toBe(typed)
  expect(page.get('.flow-message').text()).toContain('The latest version is 3.')
})

it('runs what is saved for an operator', async () => {
  const everyone = me.value
  me.value = { isLogin: true, id: 'fay', name: 'Fay', email: null, isAdmin: false, mayChat: true, roles: { default: 'OPERATOR' }, home: 'default', preferences: null }
  try {
    going = 2
    const { act, button } = await open()
    expect(button('Run').attributes('disabled')).toBeUndefined()
    expect(button('Stop all 2')).toBeDefined()
    await act('remove', ['c'], [])
    expect(['Save', 'Run'].map(name => button(name).attributes('disabled'))).toEqual(['', ''])
    expect(button('Run').attributes('title')).toContain('Only an admin of this workspace can run changes')
  }
  finally {
    me.value = everyone
  }
})

it('changes, runs and keeps nothing for someone who only looks', async () => {
  const everyone = me.value
  me.value = { isLogin: true, id: 'dan', name: 'Dan', email: null, isAdmin: false, mayChat: true, roles: { default: 'VIEWER' }, home: 'default', preferences: null }
  try {
    going = 2
    const { page, text, act, button } = await open()
    sent = []
    await act('remove', ['c'], [])
    expect(text()).not.toContain('c:')
    await act('move', { a: { x: 300, y: 10 } })
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 's', metaKey: true }))
    await flushPromises()
    expect(sent.filter(one => !one.url.startsWith('/api/check')), 'the graph can still be tried').toEqual([])
    expect(['Save', 'Run'].map(name => button(name).attributes('disabled'))).toEqual(['', ''])
    expect(button('Stop all 2')).toBeUndefined()
    expect(page.get('[aria-label="Title of the flow"]').attributes('disabled')).toBe('')
  }
  finally {
    me.value = everyone
  }
})

it('closes the panels around the graph, and opens them again with a tab or for what they show', async () => {
  const { page, act } = await open()
  const isOpen = () => ['.flow-side', '.flow-panel'].map(panel => !page.find(panel).classes('closed'))
  expect(isOpen()).toEqual([true, true])
  for (const fold of page.findAll('.flow-fold'))
    await fold.trigger('click')
  expect(isOpen()).toEqual([false, false])
  expect(page.findAll('.flow-tab[aria-pressed="true"]')).toHaveLength(0)

  /* There is room for the panel, so someone who closed it wants it closed */
  await act('pick', 'b', undefined)
  expect(isOpen()).toEqual([false, false])
  const pressed = () => page.findAll('.flow-side .flow-tab[aria-pressed="true"]').map(tab => tab.text())
  await act('open')
  expect(isOpen()).toEqual([true, false])
  expect(pressed()).toEqual(['Step'])
  await page.findAll('.flow-tab').find(tab => tab.text() === 'YAML')!.trigger('click')
  await act('open')
  expect(pressed(), 'one that is open stays on what it shows').toEqual(['YAML'])
  await page.findAll('.flow-tab').find(tab => tab.text() === 'Runs')!.trigger('click')
  expect(isOpen()).toEqual([true, true])
})

it('has the graph alone in a small window, with one panel at a time', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener: () => {}, removeEventListener: () => {} }))
  const { page, act } = await open()
  const isOpen = () => ['.flow-side', '.flow-panel'].map(panel => !page.find(panel).classes('closed'))
  expect(isOpen()).toEqual([false, false])

  await act('select', ['b'])
  await act('pick', 'b', undefined)
  expect(isOpen()).toEqual([true, false])
  expect(page.find('.step-panel').text()).toContain('x.go')
  expect(center).toHaveBeenCalledWith('b', expect.anything())
  await page.findAll('.flow-tab').find(tab => tab.text() === 'Runs')!.trigger('click')
  expect(isOpen()).toEqual([false, true])

  await act('pick', 'b', undefined)
  await act('select', [])
  expect(isOpen()).toEqual([false, false])
})

it('has a dot on the tabs with something new, until they are looked at', async () => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
  let told: Record<string, (event: { data: string }) => void> = {}
  vi.stubGlobal('EventSource', class {
    constructor() { told = {} }
    addEventListener(name: string, listener: (event: { data: string }) => void) { told[name] = listener }
    close() {}
  })
  const one = (id: string, state: string) => ({ id, flow: 'f', flowTitle: 'flow', state, origin: 'MANUAL', askedAt: '2026-12-29T10:00:00Z', startedAt: null, endedAt: null, stopAskedAt: null, inputs: {} })
  try {
    answers['/api/activations'] = { items: [one('old', 'SUCCEEDED')], total: 1 }
    answers['/api/activations/old'] = { activation: one('old', 'SUCCEEDED'), yaml: YAML, outcome: null }
    const { page, router } = await open()
    const dotted = () => page.findAll('.flow-tab').filter(tab => tab.find('.flow-tab-new').exists()).map(tab => tab.text())
    const look = async () => {
      vi.advanceTimersByTime(2_000)
      await flushPromises()
      return dotted()
    }
    const go = (name: string) => page.findAll('.flow-tab').find(tab => tab.text() === name)!.trigger('click')
    expect(await look(), 'what was there before').toEqual([])

    answers['/api/activations'] = { items: [one('new', 'RUNNING')], total: 2 }
    expect(await look()).toEqual(['Runs'])
    await go('Runs')
    expect(await look()).toEqual([])

    answers['/api/activations/new'] = { activation: one('new', 'RUNNING'), yaml: YAML, outcome: null }
    await router.replace({ query: { run: 'new' } })
    await flushPromises()
    await page.find('.flow-panel .flow-fold').trigger('click')
    expect(dotted(), 'it runs').toEqual([])
    told.state!({ data: JSON.stringify(one('new', 'SUCCEEDED')) })
    await flushPromises()
    expect(dotted(), 'the tab is chosen, but the panel is closed').toEqual(['Results'])
    await go('Results')
    expect(dotted()).toEqual([])
  }
  finally {
    vi.useRealTimers()
  }
})
