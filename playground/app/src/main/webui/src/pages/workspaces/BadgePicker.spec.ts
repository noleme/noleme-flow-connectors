import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import BadgePicker from '@/pages/workspaces/BadgePicker.vue'

it('keeps the color when the letters or the pictogram change, and the other way round', async () => {
  const page = mount(BadgePicker, { props: { name: 'Field notes', modelValue: 'truck', 'onUpdate:modelValue': (badge: string | undefined) => page.setProps({ modelValue: badge }) } })
  const told = () => page.props('modelValue')
  await page.get('[aria-label="teal"]').setValue()
  expect(told()).toBe('truck:teal')
  await page.get('[aria-label="black-hole"]').setValue()
  expect(told()).toBe('black-hole:teal')
  expect(page.get<HTMLInputElement>('[type="text"]').element.value).toBe('')
  await page.get('[type="text"]').setValue('p-b')
  expect(told()).toBe('pb:teal')
  await page.get('[aria-label="tree"]').setValue()
  await page.get('[aria-label="None, only letters"]').setValue()
  expect(told()).toBe(':teal')
  expect(page.get('.workspace-badge').text()).toBe('FN')
  await page.get('[aria-label="that of the theme"]').setValue()
  expect(told()).toBe('')
})
