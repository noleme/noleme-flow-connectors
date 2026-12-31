import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import ProblemLine from '@/pages/flow/components/ProblemLine.vue'

const line = (message: string) => mount(ProblemLine, { props: { problem: { step: 'a', setting: null, message } } })

it('tells an exception in short, and keeps the whole of it in the details', () => {
  const raw = 'java.lang.IllegalArgumentException: there is no field owner in {}'
  const shown = line(raw)
  expect(shown.text().split('Details')[0]).toMatch(/^a\s+there is no field owner in {}\s*$/)
  expect(shown.get('details:not([open]) pre').text()).toBe(raw)
})

it('has no details for what is shown as it is', () => {
  const shown = line('is missing')
  expect(shown.text()).toMatch(/^a\s+is missing$/)
  expect(shown.find('details').exists()).toBe(false)
})
