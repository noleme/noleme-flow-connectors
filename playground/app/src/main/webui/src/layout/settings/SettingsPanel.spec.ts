import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import SettingsPanel from '@/layout/settings/SettingsPanel.vue'

it('picks a theme and its mode from their picture', async () => {
  const panel = mount(SettingsPanel, { attachTo: document.body })
  const [light, dark] = panel.findAll('label.theme-mode').filter(one => one.find('[data-palette="fjord"]').exists())
  await dark!.trigger('click')
  expect({ ...document.documentElement.dataset }).toMatchObject({ palette: 'fjord', theme: 'dark' })
  await light!.trigger('click')
  expect({ ...document.documentElement.dataset }).toMatchObject({ palette: 'fjord', theme: 'light' })
  expect(localStorage.getItem('playground.palette')).toBe('fjord')
  panel.unmount()
})
