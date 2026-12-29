import { expect, it } from 'vitest'
import { coloringOf } from '@/components/chart/colors'
import { kindOf, kindsOf, networkOf, toldOf } from '@/components/chart/network'
import type { Links, Row } from '@/domain/chart'

const chart = (...shown: Row[]): Links => ({ type: 'links', about: { title: null, tooltip: null, unit: null }, from: 'from', to: 'to', fromName: 'from_name', toName: 'to_name', fromImage: 'from_image', toImage: 'to_image', link: 'link', layout: 'FREE', shades: 'BLUE', rows: { shown, total: shown.length } })
const FAMILY = chart(
  { from: 'Q1', from_name: 'Ada', to: 'Q2', to_name: 'Byron', link: 'father' },
  { from: 'Q2', from_name: 'Byron', to: 'Q1', to_name: 'Ada', link: 'child' },
  { from: 'Q1', from_name: 'Ada', to: 'Q3', link: 'mother' },
  { from: 'Q3', to: 'Q3', link: 'itself' },
)
const kinds = (links: Links) => kindsOf(links, coloringOf({ ...links, color: links.link }, false))

it('has each thing once, and all the links between two in one place', () => {
  const { things, ties } = networkOf(FAMILY)
  /* Q3 has no name: it goes by its id */
  expect(things.map(({ id, name, links }) => [id, name, links])).toEqual([['Q1', 'Ada', 3], ['Q2', 'Byron', 2], ['Q3', 'Q3', 1]])
  expect(ties.map(({ from, to, strands }) => [from.name, to.name, strands.map(({ rows, isForth, isBack }) => [rows.length, isForth, isBack])])).toEqual([['Ada', 'Byron', [[2, true, true]]], ['Ada', 'Q3', [[1, true, false]]]])
})

it('has a line for each kind of link between two things, with its own way', () => {
  const [tie] = networkOf(FAMILY, row => String(row.link)).ties
  expect(tie!.strands.map(({ rows, isForth, isBack }) => [rows[0]!.link, isForth, isBack])).toEqual([['father', true, false], ['child', false, true]])
})

it('leaves out what has no link to show', () => {
  const { things, ties } = networkOf(FAMILY, () => '', row => row.link === 'mother')
  expect([things.map(({ name, links }) => [name, links]), ties.length]).toEqual([[['Ada', 1], ['Q3', 1]], 1])
})

it('takes numbers as ids, and ids that would look like others once put together', () => {
  const { things, ties } = networkOf(chart({ from: 1, to: '2,3' }, { from: '1,2', to: 3 }))
  expect(things.map(({ id }) => id)).toEqual(['1', '2,3', '1,2', '3'])
  expect(ties).toHaveLength(2)
})

it('only loads pictures of the web', () => {
  const { things } = networkOf(chart({ from: 'a', to: 'b', from_image: 'https://example.org/a.jpg?width=120', to_image: 'http://example.org/b.jpg' }, { from: 'c', to: 'd', from_image: 'javascript:alert(1)', to_image: 'data:image/svg+xml,x' }, { from: 'e', to: 'a', from_image: 'e.jpg', to_image: null }))
  expect(things.map(({ image }) => image)).toEqual(['https://example.org/a.jpg?width=120', null, null, null, null])
})

it('knows the kinds of links, the most frequent first, and puts the rare ones together', () => {
  const link = (name: string | null, times: number) => Array.from({ length: times }, () => ({ from: 'a', to: 'b', link: name }))
  const few = chart(...link('child', 1), ...link('father', 2), ...link(null, 1))
  expect(kinds(few).map(({ name, count }) => [name, count])).toEqual([['father', 2], ['child', 1], ['Others', 1]])
  expect(few.rows.shown.map(row => kindOf(few, kinds(few), row))).toEqual(['child', 'father', 'father', 'Others'])

  const many = chart(...Array.from({ length: 12 }, (_, index) => link(`kind ${index}`, 20 - index)).flat())
  expect(kinds(many)).toHaveLength(9)
  expect(kinds(many).at(-1)).toMatchObject({ name: 'Others', count: 12 + 11 + 10 + 9 })
  /* There is nothing to choose from, and a number has shades */
  expect([kinds(chart(...link('father', 3))), kinds({ ...few, link: null }), kinds(chart({ from: 'a', to: 'b', link: 1 }, { from: 'a', to: 'c', link: 2 }))]).toEqual([[], [], []])
})

it('tells what the links are', () => {
  expect(toldOf(FAMILY, FAMILY.rows.shown.slice(0, 1), () => 'red', 'Ada')).toMatchObject({ name: 'Ada', values: [{ value: 'Ada → Byron', what: 'father', color: 'red' }] })
  const { values } = toldOf(FAMILY, Array.from({ length: 20 }, () => FAMILY.rows.shown[0]!), () => 'red')
  expect([values.length, values.at(-1)!.value]).toEqual([9, '12 more'])
})
