import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Checked } from '@/domain/flow'
import { whenText, type ToldSchedule, type Wanted, type When } from '@/domain/schedule'
import ScheduleView from '@/pages/flow/components/ScheduleView.vue'

const INPUTS: Checked['inputs'] = [{ key: 'day', schema: { type: 'string', format: 'date' }, step: 'day', takenBy: [] }, { key: 'codes', schema: { type: 'array', items: { type: 'string' }, default: ['92'] }, step: 'codes', takenBy: [] }]
const NEXT = ['2027-01-05T10:00:00Z', '2027-01-05T11:00:00Z', '2027-01-05T12:00:00Z']
const told = (more: Partial<ToldSchedule['schedule']> = {}): ToldSchedule => ({ schedule: { flow: 'f', when: { kind: 'every', many: 10, unit: 'MINUTES' }, inputs: { day: '${today}', codes: '["35"]' }, isOn: true, since: '2027-01-04T10:00:00Z', skipped: 0, next: NEXT[0]!, ...more }, next: NEXT })
let sent: { method: string; url: string; body: Wanted }[]
let refusal: string

beforeEach(() => {
  vi.useFakeTimers()
  sent = []
  refusal = ''
  vi.stubGlobal('fetch', vi.fn(async (url: string, { method, body }: RequestInit) => {
    sent.push({ method: method!, url, body: body ? JSON.parse(String(body)) : undefined })
    return refusal ? new Response(JSON.stringify({ status: { message: refusal, metadata: {} } }), { status: 400 }) : method === 'DELETE' ? new Response(null, { status: 204 }) : new Response(JSON.stringify({ payload: { ...told(), next: NEXT } }))
  }))
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

const settle = async () => {
  vi.advanceTimersByTime(300)
  await flushPromises()
}
async function view(told: ToldSchedule | null, inputs = INPUTS) {
  const one = mount(ScheduleView, { props: { flow: 'f', told, inputs, variables: [{ key: 'now.date', schema: { type: 'string', format: 'date' }, isVariable: true }, { key: 'run.uid', schema: { type: 'string' }, isVariable: true }], isChanged: false } })
  await settle()
  return one
}
const buttons = (one: Awaited<ReturnType<typeof view>>) => one.findAll('.schedule-buttons button').map(button => `${button.text()}${button.attributes('disabled') === undefined ? '' : ' (disabled)'}`)

it('offers no variable that is only known once a run starts', async () => {
  const one = await view(null, [{ key: 'name', schema: { type: 'string' }, step: 'name', takenBy: [] }])
  expect(one.get('.setting-inputs').findAll('option').map(option => option.text())).toEqual(['${ }', 'today', 'yesterday', 'now.date'])
})

it('sets one, with the day before for a date', async () => {
  const one = await view(null)
  expect(buttons(one)).toEqual(['Enable'])
  expect(one.findAll('li').length).toBe(3)
  await one.findAll('.switch button')[1]!.trigger('click')
  await one.get('.schedule-cron').setValue('30 1 * * 1')
  expect(one.get('.setting-inputs').findAll('option').map(option => option.text())).toEqual(['${ }', 'today', 'yesterday', 'now.date'])
  await one.get('.setting-inputs').setValue('yesterday')
  expect(one.get('.setting-taken').text()).toContain('${yesterday}')
  await one.get('form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)).toEqual({ method: 'PUT', url: '/api/flows/f/schedule', body: { when: { kind: 'cron', expression: '30 1 * * 1', zone: Intl.DateTimeFormat().resolvedOptions().timeZone }, inputs: { day: '${yesterday}' }, isOn: true } })
  expect(one.emitted('changed')).toHaveLength(1)
})

it('shows the one that it has, and tells it from what is typed', async () => {
  const one = await view(told({ skipped: 2 }), [])
  /* The flow is read after it */
  await one.setProps({ inputs: INPUTS })
  await settle()
  expect([one.get<HTMLInputElement>('.schedule-many').element.value, one.get<HTMLInputElement>('.setting-item input').element.value]).toEqual(['10', '35'])
  expect(one.text()).toContain('2 runs were skipped')
  expect(buttons(one)).toEqual(['Save the schedule (disabled)', 'Disable'])
  await one.get('.schedule-many').setValue('20')
  await settle()
  expect(sent.at(-1)!.body.when).toEqual({ kind: 'every', many: 20, unit: 'MINUTES' })
  expect(buttons(one)).toEqual(['Save the schedule', 'Disable'])

  /* What someone types stays when the server is asked again */
  await one.setProps({ told: told({ skipped: 3 }) })
  expect(one.get<HTMLInputElement>('.schedule-many').element.value).toBe('20')

  await one.setProps({ told: told({ isOn: false }) })
  await one.get('.btn-danger').trigger('click')
  await flushPromises()
  expect([sent.at(-1)!.method, one.emitted('changed')!.at(-1)]).toEqual(['DELETE', [null]])
})

it('tells why it can\'t be', async () => {
  refusal = 'There is no time zone Mars'
  const one = await view(null)
  expect([one.get('.form-error').text(), buttons(one)]).toEqual([refusal, ['Enable (disabled)']])
})

it('is told in a few words', () => {
  const texts = ([{ kind: 'every', many: 1, unit: 'HOURS' }, { kind: 'every', many: 10, unit: 'MINUTES' }, { kind: 'cron', expression: '0 2 * * *', zone: 'UTC' }, { kind: 'always' }] satisfies When[]).map(whenText)
  expect(texts).toEqual(['every hour', 'every 10 minutes', '0 2 * * *', 'always active'])
})
