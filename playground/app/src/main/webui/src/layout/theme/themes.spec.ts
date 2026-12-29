import { expect, it } from 'vitest'
import shared from '@/layout/styles/theme.css?raw'
import own from '@/layout/styles/themes.css?raw'
import { THEME_NAMES } from '@/layout/theme/themes'

type Rgb = [number, number, number]

const tokensOf = (selector: string, css: string) => Object.fromEntries([...(css.split(`\n${selector} {`)[1]?.split('\n}')[0] ?? '').matchAll(/--([\w-]+): ([^;]+);/g)].map(([, name, value]) => [name!, value!]))

/** What a browser makes of the colours of a theme. */
function coloursOf(name: string, mode: string) {
  const dark = mode === 'dark'
  const tokens: Record<string, string> = {
    ...tokensOf('[data-theme]', shared), ...tokensOf(`[data-palette="${name}"]`, own),
    ...(dark ? { ...tokensOf('[data-theme="dark"]', shared), ...tokensOf(`[data-palette="${name}"][data-theme="dark"]`, own) } : {}),
  }
  const read = (value: string): Rgb => {
    const [, token] = /^var\(--([\w-]+)\)$/.exec(value) ?? []
    if (token)
      return read(tokens[token] ?? `no --${token}`)
    const [, first, share, second] = /^color-mix\(in srgb, (.+) (\d+)%, (.+)\)$/.exec(value) ?? []
    if (first) {
      const [a, b] = [read(first), read(second!)]
      return a.map((part, i) => part * +share! / 100 + b[i]! * (1 - +share! / 100)) as Rgb
    }
    const [, hex] = /^#([0-9a-f]{6})$/.exec(value) ?? []
    if (!hex)
      throw new Error(`${name}, ${mode}: ${value} isn't a colour`)
    return [0, 2, 4].map(at => parseInt(hex.slice(at, at + 2), 16) / 255) as Rgb
  }
  return (token: string) => read(`var(--${token})`)
}

const light = (colour: Rgb) => colour.map(part => part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4).reduce((sum, part, i) => sum + part * [0.2126, 0.7152, 0.0722][i]!, 0)

function contrast(a: Rgb, b: Rgb) {
  const [less, more] = [light(a), light(b)].sort((x, y) => x - y)
  return (more! + 0.05) / (less! + 0.05)
}

/* What is written on what, then what is only a line or a mark: WCAG asks 4.5 for the first, and 3 for the second */
const TEXTS = [
  ...['text', 'text-muted', 'yaml-key', 'yaml-text', 'yaml-number', 'yaml-comment', 'wrong'].flatMap(text => ['surface', 'surface2', 'bg'].map(on => [text, on])),
  ['good', 'good-soft'], ['yaml-key', 'busy-soft'], ['wrong', 'wrong-soft'], ['text', 'wrong-soft'], ['text-muted', 'wrong-soft'], ['text', 'accent-soft'],
  ['primary-text', 'primary'], ['header-text', 'header'], ['header-muted', 'header'],
]
const MARKS = [['accent', 'surface'], ['accent', 'bg'], ['header-line', 'header'], ['primary', 'surface']]

it.each(THEME_NAMES.flatMap(name => [[name, 'light'], [name, 'dark']]))('%s can be read when it is %s', (name, mode) => {
  const colour = coloursOf(name!, mode!)
  const weak = [...TEXTS.map(pair => [...pair, 4.5] as const), ...MARKS.map(pair => [...pair, 3] as const)]
    .map(([a, b, least]) => ({ pair: `${a} on ${b}`, found: contrast(colour(a as string), colour(b as string)), least: least as number }))
    .filter(({ found, least }) => found < least).map(({ pair, found }) => `${pair}: ${found.toFixed(2)}`)
  expect(weak).toEqual([])
})
