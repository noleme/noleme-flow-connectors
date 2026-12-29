import type { Coloring } from '@/components/chart/colors'
import { textOf, type Told } from '@/components/chart/tip'
import type { Links, Row } from '@/domain/chart'

export interface Point { x: number; y: number }
/** Something that has links, and where it is. */
export interface Thing extends Point { id: string; name: string; links: number; image: string | null }
/** The links of one kind between two things. They can go one way, or both. */
export interface Strand { rows: Row[]; isForth: boolean; isBack: boolean }
/** All the links between two things, and where their lines go through. */
export interface Tie { from: Thing; to: Thing; strands: Strand[]; bends: Point[] }
export interface Network { things: Thing[]; ties: Tie[] }
/** What links are, such as `influenced by`. */
export interface Kind { name: string; count: number; color: string }

const LONGEST_NAME = 32
/** A tip that has more rows would hide the network. */
const MOST_TOLD = 8
/** Past that, the kinds are together in the last one. */
const MOST_KINDS = 8
const OTHERS = 'Others'
/** From there, a thing is one that the others are around. */
const MANY_LINKS = 6
/** About the width of a letter, at the size of the names. */
const [LETTER, BOLD_LETTER] = [6.4, 7]

/** The kinds of links, the most frequent first. None when a number colours the links, or when they all are of one kind. */
export function kindsOf({ link, rows }: Links, { of, key }: Coloring): Kind[] {
  if (!link || key?.type !== 'names')
    return []
  const counts = new Map<string, number>()
  for (const row of rows.shown)
    counts.set(textOf(row[link]), (counts.get(textOf(row[link])) ?? 0) + 1)
  if (counts.size < 2)
    return []
  const all = [...counts].sort(([one, some], [other, more]) => more - some || one.localeCompare(other))
  const named = all.filter(([name]) => name).slice(0, MOST_KINDS)
  const others = rows.shown.length - named.reduce((sum, [, count]) => sum + count, 0)
  return [...named.map(([name, count]) => ({ name, count, color: of({ [link]: name }) })), ...others ? [{ name: OTHERS, count: others, color: of({}) }] : []]
}

/** The one of these kinds that a link is of. */
export const kindOf = ({ link }: Links, kinds: Kind[], row: Row): string => {
  const name = link ? textOf(row[link]) : ''
  return kinds.some(kind => kind.name === name) ? name : OTHERS
}

/** The value comes from anywhere: only the address of something on the web is loaded. */
function imageOf(value: unknown): string | null {
  const address = URL.parse(textOf(value))
  return address?.protocol === 'https:' ? address.href : null
}

/**
 * Each thing once, whatever the number of its links. One that is linked to itself has no line for it.
 *
 * @param strandOf what the links that go in one line have in common
 */
export function networkOf({ from, to, fromName, toName, fromImage, toImage, rows }: Links, strandOf: (row: Row) => string = () => '', isShown: (row: Row) => boolean = () => true): Network {
  const things = new Map<string, Thing>()
  const ties = new Map<string, Tie & { by: Map<string, Strand> }>()
  const thingOf = (row: Row, id: string, name: string | null, image: string | null) => {
    const key = textOf(row[id])
    const thing: Thing = things.get(key) ?? { id: key, name: (name && textOf(row[name])) || key, links: 0, image: null, x: NaN, y: NaN }
    things.set(key, thing)
    thing.image ??= image && imageOf(row[image])
    return thing
  }
  for (const row of rows.shown.filter(isShown)) {
    const [one, other] = [thingOf(row, from, fromName, fromImage), thingOf(row, to, toName, toImage)]
    if (one === other)
      continue
    one.links++
    other.links++
    const [there, back] = [JSON.stringify([one.id, other.id]), JSON.stringify([other.id, one.id])]
    const isBack = ties.has(back)
    const tie = ties.get(isBack ? back : there) ?? { from: one, to: other, strands: [], bends: [], by: new Map<string, Strand>() }
    ties.set(isBack ? back : there, tie)
    const strand = tie.by.get(strandOf(row)) ?? { rows: [], isForth: false, isBack: false }
    if (!strand.rows.length) {
      tie.by.set(strandOf(row), strand)
      tie.strands.push(strand)
    }
    strand.rows.push(row)
    strand[isBack ? 'isBack' : 'isForth'] = true
  }
  return { things: [...things.values()], ties: [...ties.values()] }
}

export const isMajor = ({ links }: Pick<Thing, 'links'>): boolean => links >= MANY_LINKS
/** Of the dot: the area tells how many links it has. A picture needs some room to be seen. */
export const radiusOf = ({ links, image }: Pick<Thing, 'links' | 'image'>): number => image ? Math.min(28, 13 + 2.5 * Math.sqrt(links)) : Math.min(16, 3 + 2 * Math.sqrt(links))
export const shortOf = (name: string): string => name.length > LONGEST_NAME ? `${name.slice(0, LONGEST_NAME - 1)}…` : name
export const widthOf = (thing: Thing): number => shortOf(thing.name).length * (isMajor(thing) ? BOLD_LETTER : LETTER)

/** What some links are, one after the other. */
export function toldOf({ from, to, fromName, toName, link }: Links, rows: Row[], colorOf: (row: Row) => string, name?: string): Told {
  const nameIn = (row: Row, id: string, named: string | null) => (named && textOf(row[named])) || textOf(row[id])
  const values = rows.slice(0, MOST_TOLD).map(row => ({ value: `${nameIn(row, from, fromName)} → ${nameIn(row, to, toName)}`, what: link ? textOf(row[link]) : '', color: colorOf(row) }))
  return { rows, name, values: rows.length > MOST_TOLD ? [...values, { value: `${rows.length - MOST_TOLD} more`, what: '', color: '' }] : values }
}
