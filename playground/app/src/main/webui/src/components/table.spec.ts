import { expect, it } from 'vitest'
import { tableOf, tablesOf } from '@/components/table'

it('has a column for each field, those inside included', () => {
  expect(tableOf([{ order: { id: 'a', amount: 0 }, tags: [1] }, { order: { id: 'b' }, reason: null, ok: false }])).toEqual({
    columns: ['order.id', 'order.amount', 'tags', 'reason', 'ok'],
    rows: [['a', 0, '[1]', '', ''], ['b', '', '', '', 'false']],
  })
})

it('is only for a list of objects', () => {
  for (const value of [[], [1], [{}, 'a'], {}, 'text', null])
    expect(tableOf(value)).toBeNull()
})

it('tells several tables from a list of rows', () => {
  expect(tablesOf([[{ site: 'en' }], [], [{ site: 'fr' }]])).toHaveLength(3)
  for (const other of [[{ site: 'en' }], [[]], [[1, 2]], [[{ site: 'en' }], 3], [], 'text', null])
    expect(tablesOf(other)).toBeNull()
})
