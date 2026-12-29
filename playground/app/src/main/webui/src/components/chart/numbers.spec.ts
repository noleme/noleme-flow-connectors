import { expect, it } from 'vitest'
import { labelOf, tickOf, writerOf } from '@/components/chart/numbers'

const all = (numbers: number[], ...how: [string?, number?]) => numbers.map(writerOf(numbers, ...how))

it('writes numbers that are read together with the same decimals, and no more than they need', () => {
  expect(all([12.5, 3, 7.25], '€')).toEqual(['12.50 €', '3.00 €', '7.25 €'])
  expect(all([12.333333333333334, 0.1 + 0.2])).toEqual(['12.33', '0.30'])
  expect(all([1.1787, 0.86])).toEqual(['1.1787', '0.8600'])
  expect(all([0.000012, 0.00000034])).toEqual(['0.00001200', '0.00000034'])
  expect(all([1526, 230890])).toEqual(['1,526', '230,890'])
  expect(all([41.834, 1.2], '%', 1)).toEqual(['41.8 %', '1.2 %'])
  expect(all([0, -4])).toEqual(['0', '-4'])
  expect([...all([2013, 2026]), ...all([2013, 2026], '€')]).toEqual(['2013', '2026', '2,013 €', '2,026 €'])
})

it('writes all the numbers of an axis the same way', () => {
  expect([0, 5000, 10000].map(tickOf)).toEqual(['0', '5K', '10K'])
  expect([0, 2500, 5000].map(tickOf)).toEqual(['0', '2,500', '5,000'])
  expect([10000, 12500].map(tickOf)).toEqual(['10K', '12.5K'])
  expect([0, 0.0005].map(tickOf)).toEqual(['0', '0.0005'])
  expect([2020, 2025].map(tickOf)).toEqual(['2020', '2025'])
})

it('names what is measured, and its unit', () => {
  expect([labelOf('spent', '€'), labelOf('spent'), labelOf(null, '€'), labelOf(null)]).toEqual(['spent (€)', 'spent', '€', null])
})
