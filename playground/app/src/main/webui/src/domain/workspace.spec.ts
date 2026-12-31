import { expect, test } from 'vitest'
import { PICTOGRAM_THEMES, PICTOGRAMS } from '@/domain/pictograms'
import { BADGE_COLORS, colorOf, lettersOf, pictogramOf } from '@/domain/workspace'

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

test('a badge has a color, or that of the theme', () => {
  expect(colorOf('truck:teal')).toBe(BADGE_COLORS.teal)
  expect(pictogramOf('truck:teal')).toBe(PICTOGRAMS.truck)
  expect(lettersOf('Default', 'pB:teal')).toBe('pB')
  expect(lettersOf('Default', ':teal')).toBe('DE')
  expect(['', 'truck', 'truck:beige', 'truck:constructor'].map(colorOf)).toEqual([undefined, undefined, undefined, undefined])
})

test('a pictogram is in one theme', () => {
  expect(Object.values(PICTOGRAM_THEMES).flatMap(Object.keys).toSorted()).toEqual(Object.keys(PICTOGRAMS).toSorted())
})

/* The server refuses the others, and one of two letters would be taken for letters */
test('the name of a pictogram is one that the server takes', () => {
  expect(Object.keys(PICTOGRAMS).filter(name => !/^[a-z-]{3,30}$/.test(name))).toEqual([])
  expect(Object.keys(BADGE_COLORS).filter(name => !/^[a-z]{3,20}$/.test(name))).toEqual([])
})
