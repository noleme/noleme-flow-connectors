import { expect, test } from 'vitest'
import { PICTOGRAMS } from '@/domain/pictograms'
import { lettersOf, pictogramOf } from '@/domain/workspace'

test('a workspace is told by the letters of its name, or by those it was given', () => {
  expect(lettersOf('Default', '')).toBe('DE')
  expect(lettersOf('data & marketing team', '')).toBe('DM')
  expect(lettersOf('x', '')).toBe('X')
  expect(lettersOf('Default', 'pB')).toBe('pB')
  /* As one that a later page would have */
  expect(lettersOf('Default', 'spaceship')).toBe('DE')
  expect(pictogramOf('spaceship')).toBeUndefined()
  expect(pictogramOf('constructor')).toBeUndefined()
})

/* The server refuses the others, and one of two letters would be taken for letters */
test('the name of a pictogram is one that the server takes', () => {
  expect(Object.keys(PICTOGRAMS).filter(name => !/^[a-z-]{3,30}$/.test(name))).toEqual([])
})
