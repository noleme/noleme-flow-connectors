import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { ToldEndpoint, WantedEndpoint } from '@/domain/endpoint'
import type { Checked } from '@/domain/flow'
import EndpointView from '@/pages/flow/components/EndpointView.vue'
import { me } from '@/services/tools/me'

const INPUTS: Checked['inputs'] = [
  { key: 'day', schema: { type: 'string', format: 'date' }, step: 'day', takenBy: [] },
  { key: 'codes', schema: { type: 'array', items: { type: 'string' }, default: ["it's"] }, step: 'codes', takenBy: [] },
  { key: 'order', schema: { format: 'json' }, step: 'order', takenBy: [] },
]
const told = (more: Partial<ToldEndpoint['endpoint']> = {}): ToldEndpoint => ({
  endpoint: { flow: 'f', verb: 'POST', result: 'totals', format: 'TEXT', asked: ['day'], inputs: { codes: '["35"]', order: '{}' }, cacheSeconds: null, isOn: true, since: '2027-01-04T10:00:00Z', ...more }, path: '/api/flows/run/f', problems: [],
})
const EVERYONE = me.value
let sent: { method: string; url: string; body: WantedEndpoint }[]
let refusal: string

beforeEach(() => {
  vi.useFakeTimers()
  sent = []
  refusal = ''
  vi.stubGlobal('fetch', vi.fn(async (url: string, { method, body }: RequestInit) => {
    sent.push({ method: method!, url, body: body ? JSON.parse(String(body)) : undefined })
    return refusal ? Response.json({ status: { message: refusal, metadata: {} } }, { status: 400 }) : method === 'DELETE' ? new Response(null, { status: 204 }) : Response.json({ payload: told() })
  }))
})
afterEach(() => {
  me.value = EVERYONE
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

async function view(told: ToldEndpoint | null, results = ['rejected', 'totals']) {
  const one = mount(EndpointView, { props: { flow: 'f', told, inputs: INPUTS, results, isChanged: false }, global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } } })
  vi.advanceTimersByTime(300)
  await flushPromises()
  return one
}
type View = Awaited<ReturnType<typeof view>>
const buttons = (one: View) => one.findAll('.schedule-buttons button').map(button => `${button.text()}${button.attributes('disabled') === undefined ? '' : ' (disabled)'}`)
const added = (one: View) => one.findAll('.endpoint-input > legend').map(legend => legend.text())
const offered = (one: View) => one.findAll('.dropdown-item').map(item => item.text())

it('starts with what a run needs, and adds and removes what a request can send', async () => {
  const one = await view(null)
  expect([buttons(one), added(one), offered(one)]).toEqual([['Enable'], ['day date', 'order any JSON'], ['codeslist']])
  await one.get('.dropdown-item').trigger('click')
  expect([added(one), one.find('.dropdown').exists()]).toEqual([['day date', 'codes list', 'order any JSON'], false])
  expect(one.get('pre').text()).toContain(`-d '{"day":"2026-12-25","codes":["it'\\''s"],"order":{"any":"JSON"}}'`)
  expect(one.get('pre').text()).not.toContain('X-API-Key')
  expect(one.findAll('.endpoint-input .setting').map(field => field.text()).join(' ')).toContain(`Used when a request doesn't send codes. Leave it empty to use the flow's own default: ["it's"]`)

  /* A run needs a value for this one, whoever gives it */
  await one.get('[aria-label="Remove order"]').trigger('click')
  expect([added(one), offered(one), one.text().includes("Inputs that callers can't change")]).toEqual([['day date', 'codes list'], ['orderany JSON'], true])
  await one.get('textarea').setValue('{"id": 1}')
  await one.get('form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)).toEqual({ method: 'PUT', url: '/api/flows/f/endpoint', body: { verb: 'POST', result: 'totals', format: 'JSON', asked: ['day', 'codes'], inputs: { order: '{"id": 1}' }, cacheSeconds: null, isOn: true } })
  expect(one.emitted('changed')).toHaveLength(1)
})

it('shows the one that it has, and tells it from what is changed', async () => {
  me.value = { ...EVERYONE, isLogin: true }
  const one = await view(told())
  expect([buttons(one), added(one), offered(one)]).toEqual([['Save the API (disabled)', 'Disable'], ['day date'], ['codeslist', 'orderany JSON']])
  expect(one.get<HTMLInputElement>('.setting-item input').element.value).toBe('35')
  expect(one.get('pre').text()).toContain('X-API-Key: YOUR_KEY')
  await one.findAll('.endpoint-example .switch button')[1]!.trigger('click')
  expect(one.get('pre').text()).toBe(`http POST ${window.location.origin}/api/flows/run/f \\\n  X-API-Key:YOUR_KEY \\\n  day=2026-12-25`)
  await one.findAll('.switch button')[0]!.trigger('click')
  expect(buttons(one)).toEqual(['Save the API', 'Disable'])
  await one.get('.btn-reset').trigger('click')
  await flushPromises()
  expect(sent.at(-1)!.body.isOn).toBe(false)

  await one.setProps({ told: told({ isOn: false }) })
  await one.get('.btn-danger').trigger('click')
  await flushPromises()
  expect([sent.at(-1)!.method, one.emitted('changed')!.at(-1)]).toEqual(['DELETE', [null]])
})

it('is called with the verb that someone picks', async () => {
  const one = await view(told())
  await one.get('select').setValue('GET')
  expect([buttons(one)[0], one.text().includes('use GET for flows that only read')]).toEqual(['Save the API', true])
  expect(one.get('pre').text()).toContain(`'${window.location.origin}/api/flows/run/f?day=2026-12-25'`)
  await one.get('form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)!.body.verb).toBe('GET')
  await one.setProps({ told: told({ verb: 'PUT', since: '2027-01-05T10:00:00Z' }) })
  expect(one.get<HTMLSelectElement>('select').element.value).toBe('PUT')
})

it('keeps the answers for as long as someone says', async () => {
  const one = await view(told({ cacheSeconds: 7200 }))
  expect([one.get<HTMLInputElement>('#cache-many').element.value, one.get<HTMLSelectElement>('[aria-label="Unit"]').element.value, buttons(one)[0]]).toEqual(['2', 'HOURS', 'Save the API (disabled)'])
  await one.get('[aria-label="Unit"]').setValue('SECONDS')
  await one.get('form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)!.body.cacheSeconds).toBe(2)
  await one.get('.setting-check input').setValue(false)
  expect(one.find('#cache-many').exists()).toBe(false)
  await one.get('form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)!.body.cacheSeconds).toBeNull()
})

it('tells why it can\'t be one, and keeps a result that is gone', async () => {
  refusal = 'it has no result named totals. It has other'
  const one = await view(told(), ['other'])
  expect([one.get('.form-error').text(), one.find('pre').exists()]).toEqual([refusal, false])
  expect(one.findAll('.schedule-when option').map(option => option.text())).toEqual(['totals (not in the flow)', 'other'])
})
