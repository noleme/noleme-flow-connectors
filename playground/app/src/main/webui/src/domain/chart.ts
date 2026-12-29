/** A value for each column that the chart names. One that is empty isn't there. */
export type Row = Record<string, unknown>

interface Drawn {
  /** The tooltip is in Markdown, with columns as in `{name}`. The unit is that of the numbers. */
  about: { title: string | null; tooltip: string | null; unit: string | null }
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

export type Chart = Bars | Lines | Points | Places | Links | Cells | Ranges | Boxes | Figures

/** What the maps are drawn on: the address of its images, and who made them, in HTML. */
export interface Background { tiles: string | null; credit: string | null }
