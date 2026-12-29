import { expect, it } from 'vitest'
import { durationText } from '@/services/format/time'

it('reads as a duration', () => {
  expect(durationText(12.4)).toBe('12 ms')
  expect(durationText(0.0123)).toBe('0.012 ms')
  expect(durationText(0)).toBe('0 ms')
  expect(durationText(1_250)).toBe('1.3 s')
  expect(durationText(119_800)).toBe('2 min 0 s')
})
