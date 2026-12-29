import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import CopyBlock from '@/components/CopyBlock.vue'

afterEach(() => vi.unstubAllGlobals())

it('copies its text, and says so until it has another one', async () => {
  const writeText = vi.fn(async () => {})
  vi.stubGlobal('navigator', { clipboard: { writeText } })
  const block = mount(CopyBlock, { props: { text: 'one' } })
  const told = () => block.get('[role="status"]').text()
  await block.get('button').trigger('click')
  await flushPromises()
  expect([writeText.mock.calls, told()]).toEqual([[['one']], 'Copied'])
  await block.setProps({ text: 'two' })
  expect([block.get('pre').text(), told()]).toEqual(['two', ''])
})
