import { expect, it } from 'vitest'
import { diffOf } from '@/pages/flow/model/diff'

const told = (before: string, after: string) => diffOf(before, after).map(({ kind, text }) => `${{ same: ' ', added: '+', removed: '-', far: '~' }[kind]}${text}`)

it('tells what changed, with a few lines around', () => {
  const before = ['1', '2', '3', '4', '5', '6', 'old', '8', '9', '10', '11', '12'].join('\n')
  expect(told(before, before.replace('old', 'new\nmore'))).toEqual(['~3 unchanged lines', ' 4', ' 5', ' 6', '-old', '+new', '+more', ' 8', ' 9', ' 10', '~2 unchanged lines'])
})

it('tells what is only added, removed or the same', () => {
  expect(told('a\nb', 'a\nx\nb')).toEqual([' a', '+x', ' b'])
  expect(told('a\nb', 'b')).toEqual(['-a', ' b'])
  expect(told('a', 'a')).toEqual(['~1 unchanged line'])
})
