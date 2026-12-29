import { flushPromises, mount } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import MetricsView from '@/pages/flow/components/MetricsView.vue'

const took = (total: number) => ({ count: 1, total, mean: total, p95: total, max: total, buckets: {} })
const ran = (step: string, total: number) => ({ step, node: 'value', outcome: 'completed', took: took(total) })
const metrics = { runs: [], waits: null, steps: [ran('download', 200), ran('table', 50), ran('look', 0)], missed: [] }
vi.mock('@/services/api/flows', () => ({ getMetrics: async () => ({ activations: 1, since: null, metrics }) }))

it('has a bar for each step, against the longest', async () => {
  const view = mount(MetricsView, { props: { flow: 'one', activation: undefined } })
  await flushPromises()
  expect(view.findAll('.metric-bar i').map(bar => bar.attributes('style'))).toEqual(['width: 100%;', 'width: 25%;', 'width: 0%;'])
})
