import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import PaceButtons from '@/pages/flow/components/PaceButtons.vue'

it('pauses a stream, lets it go on and ends it', async () => {
  const buttons = mount(PaceButtons, { props: { step: 'orders', pace: 'GO_ON' } })
  await buttons.find('[aria-label=Pause]').trigger('click')
  await buttons.setProps({ pace: 'WAIT' })
  await buttons.find('[aria-label="Go on"]').trigger('click')
  await buttons.find('[aria-label=End]').trigger('click')
  expect(buttons.emitted('pace')).toEqual([['WAIT'], ['GO_ON'], ['STOP']])
  await buttons.setProps({ pace: 'STOP' })
  expect(buttons.findAll('button')).toHaveLength(0)
  expect(buttons.text()).toBe('ended early')
})
