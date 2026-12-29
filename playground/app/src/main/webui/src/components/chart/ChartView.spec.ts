import { mount } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import ChartView from '@/components/chart/ChartView.vue'
import type { Chart, Lines, Row } from '@/domain/chart'

vi.stubGlobal('ResizeObserver', class {
  constructor(private readonly told: (entries: unknown[]) => void) {}
  observe() { this.told([{ contentRect: { width: 600, height: 300 } }]) }
  disconnect() {}
})

const about = { title: 'Sales', tooltip: null, unit: '€' }
const line: Omit<Lines, 'rows'> = { type: 'lines', about, x: 'month', y: ['n'], color: null, stacked: false, apart: false, levels: [], shades: 'BLUE' }
const rows = (...shown: Row[]) => ({ shown, total: shown.length })
const SALES = rows({ month: '2026-01', shop: '<img src=x>', n: 5 }, { month: '2026-01', shop: '<b>Brest</b>', n: 3 }, { month: '2026-02', shop: '<b>Brest</b>', n: 6 })

async function draw(chart: Chart) {
  const page = mount(ChartView, { props: { chart }, attachTo: document.body })
  await nextTick()
  await nextTick()
  return page
}

it('has a small chart for each name, and names of the web are only text', async () => {
  const page = await draw({ ...line, color: 'shop', apart: true, rows: SALES })
  expect(page.findAll('.chart-apart h4').map(name => name.text())).toEqual(['<b>Brest</b>', '<img src=x>'])
  expect(page.findAll('.chart-apart svg')).toHaveLength(2)
  expect(page.findAll('h4 b, img')).toHaveLength(0)

  /* The next run may have one chart for all */
  await page.setProps({ chart: { ...line, color: 'shop', rows: SALES } })
  await nextTick()
  expect([page.findAll('.chart-apart').length, page.findAll('.chart-frame svg').length]).toEqual([0, 1])
  expect(page.findAll('.chart-key li').map(name => name.text())).toEqual(['<b>Brest</b>', '<img src=x>'])
  expect(page.findAll('.chart-key img, .chart-key li b')).toHaveLength(0)
})

it('tells when a line is of several things, and when there are rows that no sum has', async () => {
  const lines: Lines = { ...line, rows: { ...SALES, total: 9 } }
  expect((await draw(lines)).text()).toContain('Several rows have the same month')
  const told = (await draw({ ...lines, color: 'shop' })).text()
  expect(told).toContain('3 of 9 rows. The others have nothing to draw, or are beyond the limit and left out of the sums.')
  expect(told).not.toContain('Several rows')
})

it('counts the rows of the table that a distribution is of', async () => {
  const page = await draw({ type: 'ranges', about, x: 'n', shades: 'BLUE', rows: { shown: [{ from: 0, to: 5, rows: 1 }, { from: 5, to: 10, rows: 2 }], total: 4 } })
  expect(page.find('.chart-note').text()).toBe('3 of 4 rows. The others have no number.')
})

it('has large numbers, each with its own decimals', async () => {
  const page = await draw({ type: 'figures', about, y: ['stations', 'share', 'missing'], rows: rows({ stations: 1526, share: 0.25 }) })
  expect(page.findAll('.chart-figures dd').map(number => number.text())).toEqual(['1,526 €', '0.25 €'])
})

it('says so when there is nothing to draw', async () => {
  expect((await draw({ type: 'cells', about, x: 'a', y: 'b', color: 'c', shades: 'BLUE', rows: rows() })).find('.panel-empty').text()).toContain('the table has no rows')
})

it('draws a network, whose names are only text, and tells the links of what has the focus', async () => {
  const page = await draw({ type: 'links', about: { title: 'Family', tooltip: null, unit: null }, from: 'from', to: 'to', fromName: null, toName: null, fromImage: null, toImage: null, link: 'link', layout: 'FREE', shades: 'BLUE', rows: rows({ from: '<img src=x>', to: 'Byron', link: 'father' }, { from: 'Byron', to: 'Annabella', link: 'spouse' }) })
  await nextTick()
  expect(page.findAll('.thing').map(thing => thing.attributes('aria-label'))).toEqual(['<img src=x>, 1 link', 'Byron, 2 links', 'Annabella, 1 link'])
  expect(page.findAll('.tie')).toHaveLength(2)
  expect(page.findAll('.network-kinds button').map(kind => kind.text())).toEqual(['father1', 'spouse1'])

  await page.findAll('.thing')[0]!.trigger('focus')
  expect(page.find('.chart-tip').text()).toContain('<img src=x> → Byron')
  expect(page.findAll('.chart-frame img')).toHaveLength(0)
  expect(page.findAll('.thing[aria-label]').map(thing => thing.classes('is-far'))).toEqual([false, false, true])
  /* It is over the others, and hidden from who listens to the page: it's there twice */
  expect([page.find('.is-pointed').text(), page.find('.is-pointed').attributes('aria-hidden')]).toEqual(['<img src=x>', 'true'])
  await page.findAll('.thing')[0]!.trigger('blur')
  expect(page.findAll('.is-far')).toHaveLength(0)
})

it('lets one choose the links to show, the layout, the middle and the pictures', async () => {
  const page = await draw({ type: 'links', about: { title: 'Family', tooltip: null, unit: null }, from: 'from', to: 'to', fromName: null, toName: null, fromImage: 'photo', toImage: null, link: 'link', layout: 'FREE', shades: 'BLUE', rows: rows({ from: 'Ada', to: 'Byron', link: 'father', photo: 'https://example.org/ada.jpg' }, { from: 'Ada', to: 'Byron', link: 'admires' }, { from: 'Byron', to: 'Annabella', link: 'spouse' }) })
  await nextTick()
  const [things, press] = [() => page.findAll('.thing').map(thing => thing.attributes('aria-label')!.split(',')[0]), (words: string) => page.findAll('.network-tools button').find(button => button.text().startsWith(words))!.trigger('click')]
  /* One for each kind, though two are between the same things */
  expect([page.findAll('.tie').length, page.findAll('.line:not(.reach)').length]).toEqual([2, 3])
  await press('spouse')
  expect([things(), page.findAll('.line:not(.reach)').length]).toEqual([['Ada', 'Byron'], 2])
  await press('father')
  await press('admires')
  expect([things(), page.find('.network-none').exists()]).toEqual([[], true])
  await press('spouse')
  expect(things()).toEqual(['Byron', 'Annabella'])
  await press('father')

  await press('Circles')
  expect([page.findAll('ellipse').length, page.find('.thing').attributes('role')]).toEqual([1, 'button'])
  await page.findAll('.thing').find(thing => thing.attributes('aria-label')!.startsWith('Annabella'))!.trigger('keydown', { key: 'Enter' })
  expect(page.findAll('ellipse')).toHaveLength(2)

  expect(page.findAll('image').map(image => image.attributes('href'))).toEqual(['https://example.org/ada.jpg'])
  await page.find('image').trigger('error')
  expect(page.findAll('image')).toHaveLength(0)
  await press('Pictures')
  expect(page.findAll('.network-tools [aria-pressed="false"]').map(button => button.text())).toEqual(['Free', 'Levels', 'Pictures', 'admires1'])
})

it('moves what is dragged only where it has no place of its own', async () => {
  const page = await draw({ type: 'links', about: { title: 'Family', tooltip: null, unit: null }, from: 'from', to: 'to', fromName: null, toName: null, fromImage: null, toImage: null, link: null, layout: 'FREE', shades: 'BLUE', rows: rows({ from: 'Ada', to: 'Byron' }) })
  const place = () => page.find('.thing').attributes('transform')
  const drag = async () => {
    const [before, thing] = [place(), page.find('.thing')]
    Object.assign(thing.element, { setPointerCapture: () => {} })
    await thing.trigger('pointerdown', { pointerId: 1 })
    await page.find('.chart-network').trigger('pointermove', { clientX: 321, clientY: 123 })
    await page.find('.chart-network').trigger('pointerup')
    return place() !== before
  }
  expect(await drag()).toBe(true)
  for (const layout of ['Levels', 'Circles']) {
    await page.findAll('.network-tools button').find(button => button.text() === layout)!.trigger('click')
    expect(await drag()).toBe(false)
  }
})

it('tells which rows are about no area, and draws the others', async () => {
  vi.stubGlobal('fetch', async () => ({ ok: true, json: async () => ({ grid: 1, areas: [{ code: 'FR', name: 'France', shape: [[[0, 45, 5, 0, 0, 5, -5, -5]]] }] }) }))
  const page = await draw({ type: 'areas', about: { title: null, tooltip: null, unit: null }, borders: 'COUNTRIES', area: 'c', codes: { FR: 'FR' }, unknown: ['Utopia'], color: 'n', scale: 'LINEAR', shades: 'BLUE', rows: { shown: [{ c: 'FR', n: 5 }], total: 2 } })
  expect(page.findAll('.chart-note').map(note => note.text())).toContain('1 of 2 rows. The others have no n, or an unknown country, such as Utopia.')
  expect(page.find('.leaflet-container').exists()).toBe(true)
  page.unmount()
})
