/** What a chart has as a number. Anything else isn't drawn. */
export const numberOf = (value: unknown): number => typeof value === 'number' ? value : NaN

/** A large number is easier to read in groups. A smaller one may be a year. */
const grouped = (value: number) => Math.abs(value) >= 10_000

const isYear = (value: number) => Number.isInteger(value) && value >= 1900 && value <= 2100

/** One alone, without the digits that nobody reads. */
export const written = (value: number): string => value.toLocaleString(undefined, { useGrouping: grouped(value), ...Math.abs(value) < 1 ? { maximumSignificantDigits: 4 } : { maximumFractionDigits: 4 } })

/**
 * Writes those that are measured and read together, with the same decimals: as many as they have, and fewer when they are large.
 * @param finest how many of them are worth reading
 */
export function writerOf(numbers: number[], unit?: string | null, finest = 20): (value: number) => string {
  const largest = numbers.reduce((most, one) => Math.max(most, Math.abs(one)), 0)
  const most = Math.min(finest, largest >= 10 || !largest ? 2 : largest >= 0.1 ? 4 : 3 - Math.floor(Math.log10(largest)))
  const decimals = numbers.reduce((needed, one) => Math.max(needed, one.toFixed(most).replace(/0+$/, '').split('.')[1]!.length), 0)
  return value => value.toLocaleString(undefined, { useGrouping: !!unit || !numbers.every(isYear), minimumFractionDigits: decimals, maximumFractionDigits: decimals }) + (unit ? ` ${unit}` : '')
}

/** For the numbers along an axis, which go together too: all of them are short, as in 5K, once one is large. Plot maps them as an array does. */
export function tickOf(value: number, _ = 0, all: number[] = [value]): string {
  return value.toLocaleString(undefined, { maximumSignificantDigits: 6, ...all.some(grouped) ? { notation: 'compact' } : { useGrouping: !all.every(isYear) } })
}

/** `spent (€)`, or only what there is. */
export const labelOf = (name: string | null, unit?: string | null): string | null => name && unit ? `${name} (${unit})` : name ?? unit ?? null
