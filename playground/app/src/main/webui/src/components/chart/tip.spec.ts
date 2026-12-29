import { expect, it } from 'vitest'
import { filled, textOf, tipOf } from '@/components/chart/tip'
import type { Row } from '@/domain/chart'

const over = (tooltip: string, ...rows: Row[]) => tipOf({ tooltip })({ rows, values: [] })
const html = (tooltip: string, row: Row) => over(tooltip, row).innerHTML.trim()

it('writes the values in what the Markdown makes', () => {
  expect(html('**{name}**\n{num_bikes_available} bikes, {place.x}', { name: 'Bastille', num_bikes_available: 3, 'place.x': 2.37 })).toBe('<p><strong>Bastille</strong><br>\n3 bikes, 2.37</p>')
  expect(html('{name} has {bikes}', { name: 'Bastille' })).toBe('<p>Bastille has </p>')
})

it('reads neither HTML nor Markdown in a value', () => {
  const tip = over('{name}', { name: '<img src=x onerror=alert(1)> [here](https://example.org) ![](https://example.org/seen.png)' })
  expect(tip.querySelector('img, a')).toBeNull()
  expect(tip.textContent).toContain('<img src=x onerror=alert(1)> [here](https://example.org)')
})

it('reads no HTML in the text of the flow, and loads no image', () => {
  const tip = over('<script>alert(1)</script> ![seen](https://example.org/seen.png)', {})
  expect(tip.querySelector('script, img')).toBeNull()
})

it('leads to the web only, with a value as a part of the address or the whole of it', () => {
  const link = (tooltip: string, row: Row) => over(tooltip, row).querySelector('a')!.getAttribute('href')
  expect(link('[more](https://example.org/wiki/{name}?in={lang})', { name: 'Île/../a&b', lang: 'fr' })).toBe('https://example.org/wiki/%C3%8Ele%2F..%2Fa%26b?in=fr')
  expect(link('[site]({url})', { url: 'https://example.org/a?b=c&d=1' })).toBe('https://example.org/a?b=c&d=1')
  expect(link('[site]({url})', { url: 'javascript:alert(1)' })).toBeNull()
  expect(link('[site]({scheme}:alert(1))', { scheme: 'javascript' })).toBeNull()
})

it('shows an image if the flow says so, from an address in https only', () => {
  const imageIn = (tooltip: string, row: Row) => tipOf({ tooltip, tooltipImages: 'BLOCK' })({ rows: [row], values: [] }).querySelector('img')
  const image = imageIn('![{name}]({photo})', { name: '"Bastille"', photo: 'https://example.org/a b.jpg?width=250' })!
  expect([image.alt, image.getAttribute('src'), image.referrerPolicy]).toEqual(['"Bastille"', 'https://example.org/a%20b.jpg?width=250', 'no-referrer'])
  expect(imageIn('![](https://example.org/{name}.png)', { name: '../a' })!.getAttribute('src')).toBe('https://example.org/..%2Fa.png')
  for (const photo of ['http://example.org/a.jpg', 'data:image/png;base64,AA', '/logout', undefined])
    expect(imageIn('![{name}]({photo})', { photo })).toBeNull()
  expect(imageIn('{name}', { name: '![](https://example.org/seen.png)' })).toBeNull()
})

it('has the images where the flow says', () => {
  const classesOf = (tooltipImages: 'BLOCK' | 'LEFT') => tipOf({ tooltip: '![a](https://example.org/a.jpg)', tooltipImages })({ rows: [{}], values: [] }).querySelector('img')!.className
  expect([classesOf('BLOCK'), classesOf('LEFT')]).toEqual(['is-awaited', 'is-awaited is-left'])
})

it('leaves out an image that can not be loaded', () => {
  const tip = tipOf({ tooltip: '![a]({photo})\n\n**{name}**', tooltipImages: 'BLOCK' })({ rows: [{ name: 'Bastille', photo: 'https://example.org/none.jpg' }], values: [] })
  tip.querySelector('img')!.dispatchEvent(new Event('error'))
  expect(tip.innerHTML.trim()).toBe('<p></p>\n<p><strong>Bastille</strong></p>')
})

it('has what is drawn without a text', () => {
  const tip = tipOf()({ rows: [], name: '<b>Bastille</b>', values: [{ value: '<i>3</i>', what: '<img src=x>', color: '#257de0' }] })
  expect(tip.querySelector('strong')!.textContent).toBe('<b>Bastille</b>')
  expect(tip.querySelector('dl')!.textContent).toBe('<i>3</i><img src=x>')
  expect(tip.querySelectorAll('b, img')).toHaveLength(0)
  expect(tip.querySelectorAll('dd > i')).toHaveLength(1)
})

it('writes the text once for each row that is there, up to a point', () => {
  expect(over('{shop}: {sales}', { shop: 'Rennes', sales: 3 }, { shop: '<b>Brest</b>', sales: 4 }).textContent).toBe('Rennes: 3\n<b>Brest</b>: 4\n')
  const many = over('{n}', ...Array.from({ length: 5000 }, (_, n) => ({ n })))
  expect(many.children).toHaveLength(13)
  expect(many.lastChild!.textContent).toBe('and 4988 more')
})

it('fills a name', () => {
  expect(filled('{town} {temperature} °C', { town: 'Rennes', temperature: 8.4 })).toBe('Rennes 8.4 °C')
  expect(filled('{sky}', {})).toBe('')
})

it('groups the digits of a large number, and leaves a year', () => {
  expect([textOf(2026), textOf(230890), textOf(1.1787), textOf(undefined), textOf([1])]).toEqual(['2026', (230890).toLocaleString(), '1.1787', '', '[1]'])
})
