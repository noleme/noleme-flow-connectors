import { expect, it } from 'vitest'
import { someExamples } from './examples'

it('gives three different ones, which vary, and suit the page', () => {
  const ofFlow = Array.from({ length: 50 }, () => someExamples(true)), ofAll = Array.from({ length: 50 }, () => someExamples(false))
  for (const three of [...ofFlow, ...ofAll])
    expect(new Set(three).size).toBe(3)
  for (const at of [0, 1, 2])
    expect(new Set(ofFlow.map(three => three[at])).size).toBeGreaterThan(4)
  expect(ofAll.some(three => three.some(one => /this flow|its last run/.test(one)))).toBe(false)
})
