import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import InputsLine from '@/components/InputsLine.vue'

it('shows short inputs as they are', () => {
  const line = mount(InputsLine, { props: { inputs: { day: '2026-12-25', shop: 'lyon' } } })
  expect(line.text()).toBe('day 2026-12-25, shop lyon')
  expect(line.find('button').exists()).toBe(false)
  expect(mount(InputsLine, { props: { inputs: {} } }).text()).toBe('')
})

it('cuts long ones, and shows them whole in a window', async () => {
  const words = 'the first line\nand the second one, which is much longer'
  const line = mount(InputsLine, { props: { inputs: { words, towns: '["Rennes","Dinan"]' } } })
  expect(line.find('.table-inputs').text()).toBe('words the first line\nand the second one,...')
  expect(line.find('dialog').exists()).toBe(false)

  await line.find('button').trigger('click')
  expect(line.findAll('.input-told h3').map(title => title.text())).toEqual(['words', 'towns'])
  expect(line.findAll('.value-text').map(value => value.text())).toEqual([words, '[\n  "Rennes",\n  "Dinan"\n]'])

  await line.find('dialog').trigger('close')
  expect(line.find('dialog').exists()).toBe(false)
})
