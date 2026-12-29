import { mount } from '@vue/test-utils'
import { beforeEach, expect, it, vi } from 'vitest'
import { defineComponent, ref } from 'vue'
import type { Activation, Outcome } from '@/domain/activation'
import RunResults from '@/pages/flow/components/RunResults.vue'

const OVER: Activation = { id: 'a', flow: 'f', flowTitle: 'f', inputs: {}, origin: 'MANUAL', state: 'SUCCEEDED', askedAt: '', startedAt: '', stopAskedAt: null, endedAt: '' }
const outcome: Outcome = {
  problems: [],
  results: { total: { step: 'overall', seen: 1, value: 3 }, sites: { step: 'by-site', seen: 1, value: 'fr' } },
  samples: { 'few/look': { step: 'few/sampled', seen: 1, value: [1] } },
  failures: { asked: { step: 'asked', seen: 1, value: 'no answer' } },
}
const scroll = vi.fn()
Element.prototype.scrollIntoView = scroll

function results(steps: string[] = [], given: Outcome | null = outcome, activation = OVER) {
  const Page = defineComponent({ components: { RunResults }, props: ['steps'], setup: () => ({ activation, given, open: ref<string[]>([]) }), template: '<RunResults v-model:open="open" :activation="activation" :outcome="given" :steps="steps" />' })
  const page = mount(Page, { props: { steps } })
  const names = (which: string) => page.findAll(which).map(one => one.find('h3').text().split(' ')[0])
  return { page, open: () => names('.result:has(.result-body)'), chosen: () => names('.result.chosen') }
}

beforeEach(() => scroll.mockClear())

it('starts folded, and opens with a click', async () => {
  const { page, open, chosen } = results()
  expect(open()).toEqual([])
  await page.findAll('h3 button[aria-expanded]')[1]!.trigger('click')
  expect(open()).toEqual(['total'])
  expect(chosen()).toEqual([])
  await page.findAll('h3 button[aria-expanded]')[1]!.trigger('click')
  expect(open()).toEqual([])
})

it('tells what lacks its end', () => {
  const { page } = results([], { ...outcome, results: { text: { step: 'read', seen: 1, value: 'a…', cut: true }, list: { step: 'read', seen: 9, value: [1, 2], cut: true } } })
  expect(page.findAll('h3 small').map(one => one.text())).toEqual(expect.arrayContaining(['result, 1 value, too large to keep whole', 'result, the first 2 of 9, too large to keep whole']))
})

it('shows the latest values while the run goes on', () => {
  const running: Activation = { ...OVER, state: 'RUNNING', endedAt: null }
  expect(results([], null, running).page.find('.panel-empty').text()).toBe('It is running. Samples appear here as values arrive, and the collected results once it is over.')
  const { page } = results([], { problems: [], results: {}, samples: { seen: { step: 'look', seen: 1_200, value: [1, 2] } }, failures: {} }, running)
  expect(page.find('.panel-empty').text()).toBe('It is running: these are the latest values.')
  expect(page.find('h3 small').text()).toBe('sample, the last 2 of 1200')
})

it('opens and marks what the selected step kept', async () => {
  const { page, open, chosen } = results(['by-site'])
  await vi.waitFor(() => expect(open()).toEqual(['sites']))
  expect(scroll).toHaveBeenCalledOnce()

  /* A flow that is a step, for the samples in it. The former one stays open */
  await page.setProps({ steps: ['few'] })
  await vi.waitFor(() => expect(open()).toEqual(['sites', 'few/look']))
  expect(chosen()).toEqual(['few/look'])

  await page.setProps({ steps: ['asked'] })
  await vi.waitFor(() => expect(chosen()).toEqual(['asked']))
  await page.setProps({ steps: ['another'] })
  expect(chosen()).toEqual([])
})

it('opens one in a window, which goes with the result', async () => {
  const { page } = results()
  expect(page.find('dialog').exists()).toBe(false)
  await page.find('[aria-label="Open total in a window"]').trigger('click')
  await vi.waitFor(() => expect(HTMLDialogElement.prototype.showModal).toHaveBeenCalledOnce())
  expect(page.find('dialog h2').text()).toBe('total result, 1 value')
  expect(page.find('dialog .value-text').text()).toBe('3')
  await page.find('dialog').trigger('close')
  expect(page.find('dialog').exists()).toBe(false)
})

it('draws what the server says is a chart, and nothing else', async () => {
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
  const value = { type: 'bars', about: { title: 'Bikes', tooltip: null, unit: null }, x: 'x', y: ['n'], color: null, stacked: false, share: false, apart: false, levels: [], shades: 'BLUE', rows: { shown: [{ x: 'a', n: 1 }], total: 4 } }
  const { page } = results(['draw'], { problems: [], results: { drawn: { step: 'draw', seen: 1, value, charts: true }, alike: { step: 'draw', seen: 1, value } }, samples: {}, failures: {} })
  await vi.waitFor(() => expect(page.findAll('figure.chart')).toHaveLength(1))
  expect(page.find('figcaption').text()).toContain('Bikes')
  expect(page.find('.chart-note').text()).toContain('1 of 4 rows')
  await page.find('figcaption button').trigger('click')
  expect(page.findAll('figure td').map(cell => cell.text())).toEqual(['a', '1'])
})
