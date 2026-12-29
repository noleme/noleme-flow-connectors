import { mount } from '@vue/test-utils'
import { beforeEach, expect, it } from 'vitest'
import { nextTick } from 'vue'
import ValueView from '@/components/ValueView.vue'
import { pageSize } from '@/services/tools/pages'

const rows = (count: number) => Array.from({ length: count }, (_, id) => ({ id }))
const view = (count: number) => mount(ValueView, { props: { value: rows(count) } })
const shown = (table: ReturnType<typeof view>) => [table.findAll('tbody tr').length, table.find('tbody td').text()]

beforeEach(() => { pageSize.value = 25 })

it('shows a page of the rows at a time', async () => {
  const table = view(60), [previous, next] = table.findAll('nav button')
  expect(shown(table)).toEqual([25, '0'])
  expect(previous!.attributes('disabled')).toBeDefined()
  await next!.trigger('click')
  await next!.trigger('click')
  expect(shown(table)).toEqual([10, '50'])
  expect(table.find('nav span').text()).toBe('51 to 60 of 60')
  expect(next!.attributes('disabled')).toBeDefined()

  /* The rows that were there still are */
  await table.find('select').setValue(50)
  expect(shown(table)).toEqual([10, '50'])
  expect(localStorage.getItem('playground.page-size')).toBe('50')
  await table.find('select').setValue(250)
  expect(shown(table)).toEqual([60, '0'])
})

it('goes back when the last page is gone', async () => {
  const table = view(60)
  await table.findAll('nav button')[1]!.trigger('click')
  await table.findAll('nav button')[1]!.trigger('click')
  await table.setProps({ value: rows(30) })
  await nextTick()
  expect(shown(table)).toEqual([5, '25'])
})

it('has no pages for a few rows', () => {
  expect(view(25).find('nav').exists()).toBe(false)
})
