import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import ActivationTable from '@/components/ActivationTable.vue'
import type { Activation } from '@/domain/activation'

const running: Activation = { id: 'a', flow: 'f', flowTitle: 'Orders', inputs: {}, origin: 'MANUAL', state: 'RUNNING', askedAt: '2026-12-28T04:00:00Z', startedAt: '2026-12-28T04:00:00Z', stopAskedAt: null, endedAt: null }

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

it('still tells why a run can\'t be stopped after it has looked again', async () => {
  vi.useFakeTimers()
  vi.stubGlobal('fetch', vi.fn(async (_: string, { method }: RequestInit) => method === 'GET'
    ? Response.json({ payload: { items: [running], total: 1 } })
    : Response.json({ status: { message: 'It is over already', metadata: {} } }, { status: 409 })))
  const table = mount(ActivationTable, { props: { of: { flow: 'f' } }, global: { stubs: { RouterLink: true } } })
  await flushPromises()
  await table.find('.btn-danger').trigger('click')
  await flushPromises()
  expect(table.find('[role="alert"]').text()).toBe('It is over already')

  const looks = vi.mocked(fetch).mock.calls.length
  await vi.advanceTimersByTimeAsync(1_000)
  expect(vi.mocked(fetch).mock.calls.length).toBeGreaterThan(looks)
  expect(table.find('[role="alert"]').text()).toBe('It is over already')
  table.unmount()
})
