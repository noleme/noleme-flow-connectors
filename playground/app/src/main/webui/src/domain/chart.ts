/** A value for each column that the chart names. One that is empty isn't there. */
export type Row = Record<string, unknown>

interface Drawn {
  /** The tooltip is in Markdown, with columns as in `{name}`. The runs of before `tooltipImages` don't have it. The unit is that of the numbers. */
  about: { title: string | null; tooltip: string | null; tooltipImages?: 'BLOCK' | 'LEFT' | null; unit: string | null }
  /** `total` is how many the table had. */
  rows: { shown: Row[]; total: number }
}

/** The colour that those of a number are light and dark ones of. */
export type Shades = 'BLUE' | 'ORANGE' | 'GREEN' | 'PINK' | 'VIOLET' | 'RED'

/** A line across the chart. */
export interface Level { at: number; name: string | null }

/** What bars and lines have. `color` is the column that tells what each row is about, when `y` is one column for all. */
interface Compared extends Drawn { x: string; y: string[]; color: string | null; stacked: boolean; apart: boolean; levels: Level[]; shades: Shades }

export interface Bars extends Compared { type: 'bars'; share: boolean }
export interface Lines extends Compared { type: 'lines' }
export interface Points extends Drawn { type: 'points'; x: string; y: string; color: string | null; shades: Shades; size: string | null }
/** The name has columns, as in `{town} {temperature} °C`. The pictogram is the name of one, an emoji, or a column that has either as in `{kind}`. */
export interface Places extends Drawn { type: 'places'; latitude: string; longitude: string; name: string | null; pictogram: string; color: string | null; shades: Shades }
/** A map with a circle for each row, whose surface is what `size` has. */
export interface Bubbles extends Drawn { type: 'bubbles'; latitude: string; longitude: string; size: string; name: string | null; color: string | null; shades: Shades }
/** In `LOG`, 10 is as far from 100 as 100 is from 1,000. */
export type Scale = 'LINEAR' | 'LOG'
/** A map of where the rows are. Each one here is a hexagon: its middle, how many `rows` of the table it has, and what `color` names. The width is in degrees of longitude. */
export interface Hexagons extends Drawn { type: 'hexagons'; color: string; width: number; scale: Scale; shades: Shades }
export type Borders = 'COUNTRIES' | 'FRENCH_DEPARTMENTS'
/** A map of areas. `codes` has the code of the area for each value of the column `area`, and `unknown` some of the values that aren't one. */
export interface Areas extends Drawn { type: 'areas'; borders: Borders; area: string; codes: Record<string, string>; unknown: string[]; color: string; scale: Scale; shades: Shades }
/** A map where each row is a line from a place to another one, as wide as what `size` has. */
export interface Routes extends Drawn { type: 'routes'; fromLatitude: string; fromLongitude: string; toLatitude: string; toLongitude: string; fromName: string | null; toName: string | null; size: string | null; color: string | null; shades: Shades }
/** A map with a line through the rows, or one for each value of `color`. */
export interface Paths extends Drawn { type: 'paths'; latitude: string; longitude: string; color: string | null; shades: Shades }
/** Those that are drawn over a map as shapes. */
export type Mapped = Bubbles | Hexagons | Areas | Routes | Paths
/** Where the things of a network go: those that are linked close to one another, from left to right, or around one of them. */
export type Layout = 'FREE' | 'LEVELS' | 'CIRCLES'
/** A network: each row is a link. The names are the columns that have those of `from` and `to`, and `link` the one that tells what each link is. */
export interface Links extends Drawn { type: 'links'; from: string; to: string; fromName: string | null; toName: string | null; fromImage: string | null; toImage: string | null; link: string | null; layout: Layout; shades: Shades }
/** A heat map: each row is where its two values meet. */
export interface Cells extends Drawn { type: 'cells'; x: string; y: string; color: string; shades: Shades }
/** A histogram. A row is a range: `from`, `to`, which isn't in it, and how many `rows` of the table are. */
export interface Ranges extends Drawn { type: 'ranges'; x: string; shades: Shades }
/** A row is a `name`, with how its numbers are spread: `lowest`, `quarter`, `median`, `three quarters` and `highest`, and how many `rows` of the table it has. */
export interface Boxes extends Drawn { type: 'boxes'; x: string; by: string; shades: Shades }
/** The numbers of one row, to read. */
export interface Figures extends Drawn { type: 'figures'; y: string[] }

export type Chart = Bars | Lines | Points | Places | Mapped | Links | Cells | Ranges | Boxes | Figures

/** What the maps are drawn on: the address of its images, and who made them, in HTML. */
export interface Background { tiles: string | null; credit: string | null }
