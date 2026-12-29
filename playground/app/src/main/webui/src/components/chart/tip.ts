import { written } from '@/components/chart/numbers'
import type { Chart, Row } from '@/domain/chart'
import { markdown, markdownWithImages } from '@/services/format/markdown'

const COLUMN = /\{([^{}]+)}/g
/* Characters without a meaning in any language, which Markdown leaves as they are */
const [OPEN, CLOSE] = ['\uE000', '\uE001']
const HELD = new RegExp(`${OPEN}(\\d+)${CLOSE}`, 'g')

/** Several rows can be at one place: past that, they would hide the chart. */
const MOST_ROWS = 12

/** What is pointed at: the rows that are there, for the text of the flow, and what is drawn of them for a chart that has none. */
export interface Told { rows: Row[]; name?: string; values: { value: string; what: string; color?: string }[] }

export function textOf(value: unknown): string {
  if (value === undefined || value === null)
    return ''
  if (typeof value === 'number')
    return written(value)
  return typeof value === 'object' ? JSON.stringify(value) : String(value)
}

/** A text with the values of a row in it. */
export const filled = (text: string, row: Row) => text.replace(COLUMN, (_, name: string) => textOf(row[name]))

/**
 * Writes what shows over a chart, once for each row that is there. The values come from anywhere, so they are only put in what the
 * Markdown has become: as text, or in the address of a link or of an image. Whatever they have in them isn't read as Markdown, nor as HTML.
 */
export function tipOf({ tooltip, tooltipImages }: Partial<Chart['about']> = {}): (told: Told) => HTMLElement {
  if (!tooltip)
    return listed

  const names: string[] = []
  /* In a document of its own, where no image is loaded */
  const model = document.implementation.createHTMLDocument().createElement('div')
  model.innerHTML = (tooltipImages ? markdownWithImages : markdown).render(tooltip.replace(COLUMN, (_, name: string) => `${OPEN}${names.push(name) - 1}${CLOSE}`))
  const writtenOf = (row: Row) => {
    const tip = model.cloneNode(true) as HTMLElement
    const value = (index: string) => textOf(row[names[Number(index)]!])
    const part = (index: string) => String(row[names[Number(index)]!] ?? '')
    const texts = document.createTreeWalker(tip, NodeFilter.SHOW_TEXT)
    while (texts.nextNode())
      (texts.currentNode as Text).data = (texts.currentNode as Text).data.replace(HELD, (_, index: string) => value(index))
    for (const link of tip.querySelectorAll('a'))
      lead(link, addressOf(link.getAttribute('href'), part))
    for (const image of tip.querySelectorAll('img'))
      show(image, addressOf(image.getAttribute('src'), part), image.alt.replace(HELD, (_, index: string) => value(index)), tooltipImages === 'LEFT')
    return tip
  }
  return ({ rows }) => {
    const tip = document.createElement('div')
    tip.append(...rows.slice(0, MOST_ROWS).flatMap(row => [...writtenOf(row).childNodes]))
    if (rows.length > MOST_ROWS)
      tip.append(element('p', `and ${rows.length - MOST_ROWS} more`))
    return tip
  }
}

/** A value is a part of the address, which it can't leave, or the whole of it. */
function addressOf(written: string | null, value: (index: string) => string): URL | null {
  const address = decodeURI(written ?? '')
  const isWhole = new RegExp(`^${HELD.source}$`).test(address)
  return URL.parse(address.replace(HELD, (_, index: string) => isWhole ? value(index) : encodeURIComponent(value(index))))
}

/** The one of the model never loads, so a new one takes its place. It isn't there if the row has none, or if it can't be loaded. */
function show(model: HTMLImageElement, from: URL | null, name: string, isLeft: boolean) {
  if (from?.protocol !== 'https:')
    return model.remove()
  const image = document.createElement('img')
  image.alt = name
  image.referrerPolicy = 'no-referrer'
  image.className = isLeft ? 'is-awaited is-left' : 'is-awaited'
  image.onload = () => image.classList.remove('is-awaited')
  image.onerror = () => image.remove()
  image.src = from.href
  model.replaceWith(image)
}

/** Only the web is led to. */
function lead(link: HTMLAnchorElement, to: URL | null) {
  if (to?.protocol !== 'https:' && to?.protocol !== 'http:')
    return link.removeAttribute('href')
  link.href = to.href
  link.target = '_blank'
  link.rel = 'noopener noreferrer'
}

/** The name first, then each value before what it is. */
function listed({ name, values }: Told): HTMLElement {
  const tip = document.createElement('div')
  if (name)
    tip.append(element('strong', name))
  const list = document.createElement('dl')
  for (const { value, what, color } of values) {
    const number = element('dd', value)
    if (color) {
      const key = document.createElement('i')
      key.style.background = color
      number.prepend(key)
    }
    list.append(number, element('dt', what))
  }
  tip.append(list)
  return tip
}

function element(tag: string, text: string): HTMLElement {
  const made = document.createElement(tag)
  made.textContent = text
  return made
}
