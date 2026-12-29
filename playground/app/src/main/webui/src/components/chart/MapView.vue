<script setup lang="ts">
import * as Leaflet from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { computed, onBeforeUnmount, onMounted, useTemplateRef, watch } from 'vue'
import ChartKey from '@/components/chart/ChartKey.vue'
import { coloringOf, inkOn } from '@/components/chart/colors'
import { filled, textOf, tipOf } from '@/components/chart/tip'
import type { Places, Row } from '@/domain/chart'
import { PICTOGRAMS } from '@/domain/pictograms'
import { useTheme } from '@/layout/theme/useTheme'
import { getBackground } from '@/services/api/map'

const props = defineProps<{ chart: Places }>()

/** Past that, those in view are dots until someone looks closer: pictograms would hide one another, and be slow to move. */
const MOST_PINS = 300
const MOST_NAMES = 25

interface Place { row: Row; at: Leaflet.LatLngTuple }

const { isDark } = useTheme()
const frame = useTemplateRef('frame')
const coloring = computed(() => coloringOf(props.chart, isDark.value))
const write = computed(() => {
  const { about, name, color } = props.chart
  const tip = tipOf(about.tooltip)
  return (row: Row) => tip({ rows: [row], name: filled(name ?? '', row), values: color && row[color] !== undefined ? [{ value: textOf(row[color]), what: color }] : [] })
})
const places = computed((): Place[] => props.chart.rows.shown.map(row => ({ row, at: [Number(row[props.chart.latitude]), Number(row[props.chart.longitude])] })))
const nameOf = (row: Row) => filled(props.chart.pictogram, row)
const isEmoji = (name: string) => /\p{Extended_Pictographic}/u.test(name)
/* A pin stands for them */
const unknown = computed(() => [...new Set(props.chart.rows.shown.map(nameOf))].filter(name => !Object.hasOwn(PICTOGRAMS, name) && !isEmoji(name)))

let map: Leaflet.Map | undefined
let dots = Leaflet.layerGroup()
const pins = new Map<Place, Leaflet.Marker>()

onMounted(async () => {
  map = Leaflet.map(frame.value!, { maxZoom: 19, zoomSnap: 0.5, worldCopyJump: true })
  map.attributionControl.setPrefix(false)
  /* Leaflet gives it the focus when it's clicked, which would move the page under the pointer */
  frame.value!.focus = () => HTMLElement.prototype.focus.call(frame.value, { preventScroll: true })
  map.on('moveend', draw)
  size.observe(frame.value!)
  look()
  const background = await getBackground().catch(() => null)
  if (background?.tiles && map)
    Leaflet.tileLayer(background.tiles, { maxZoom: 19, attribution: background.credit ?? undefined }).addTo(map)
})
const size = new ResizeObserver(() => map?.invalidateSize())
onBeforeUnmount(() => {
  size.disconnect()
  map?.remove()
  map = undefined
})
watch(places, look)
watch([coloring, write], again)

/** All of them are in view at first. */
function look() {
  if (!map)
    return
  if (places.value.length)
    map.fitBounds(Leaflet.latLngBounds(places.value.map(place => place.at)), { padding: [30, 30], maxZoom: 14, animate: false })
  else
    map.setView([20, 0], 1.5)
  again()
}

function again() {
  if (!map)
    return
  pins.forEach(pin => pin.remove())
  pins.clear()
  dots.remove()
  const renderer = Leaflet.canvas({ padding: 0.5 })
  dots = Leaflet.layerGroup(places.value.map(place => told(Leaflet.circleMarker(place.at, { renderer, radius: 4.5, weight: 1, color: isDark.value ? '#101215' : '#ffffff', fillColor: coloring.value.of(place.row), fillOpacity: 0.9 }), place)))
  draw()
}

/** Those that stay in view aren't made again: one may be open. */
function draw() {
  if (!map)
    return
  const bounds = map.getBounds().pad(0.15)
  const inView = new Set(places.value.filter(place => bounds.contains(place.at)))
  const areFew = inView.size <= MOST_PINS
  for (const [place, pin] of pins)
    if (!areFew || !inView.has(place)) {
      pin.remove()
      pins.delete(place)
    }
  if (areFew)
    inView.forEach(place => { if (!pins.has(place)) pins.set(place, told(pinOf(place), place).addTo(map!)) })
  if (areFew)
    dots.remove()
  else
    dots.addTo(map)
  frame.value?.classList.toggle('with-names', inView.size <= MOST_NAMES)
  if (props.chart.name && inView.size <= MOST_NAMES)
    makeRoom(places.value.flatMap(place => pins.get(place)?.getElement() ?? []))
}

/** A name goes to the right of its place, or else to the left. If it would hide a pin or another name there too, it waits for a closer look. */
function makeRoom(shown: HTMLElement[]) {
  const taken = shown.map(pin => pin.querySelector('.place-pin')!.getBoundingClientRect())
  shown.forEach((pin, index) => {
    const name = pin.querySelector('.place-name')!
    const isFree = (side: string) => {
      name.className = `place-name ${side}`
      const box = name.getBoundingClientRect()
      const isFree = taken.every((other, at) => at === index || box.left >= other.right || box.right <= other.left || box.top >= other.bottom || box.bottom <= other.top)
      if (isFree)
        taken.push(box)
      return isFree
    }
    if (!isFree('') && !isFree('is-left'))
      name.classList.add('is-waiting')
  })
}

/** A click keeps it open, for its links: it isn't there twice then. */
const told = <T extends Leaflet.Layer>(layer: T, { row }: Place): T => layer
  .on('popupopen tooltipopen', () => { if (layer.isPopupOpen()) layer.closeTooltip() })
  .bindTooltip(() => write.value(row), { className: 'chart-tip', opacity: 1, offset: [8, 0] })
  .bindPopup(() => write.value(row), { className: 'chart-popup' }) as T

function pinOf({ row, at }: Place): Leaflet.Marker {
  const color = coloring.value.of(row)
  const pictogram = nameOf(row)
  const size = isEmoji(pictogram) ? 32 : 26
  const pin = document.createElement('span')
  pin.className = 'place-pin'
  pin.classList.toggle('is-emoji', isEmoji(pictogram))
  pin.style.setProperty('--place', color)
  pin.style.setProperty('--place-ink', inkOn(color))
  pin.style.setProperty('--place-size', `${size}px`)
  pin.append(isEmoji(pictogram) ? pictogram : iconOf(Object.hasOwn(PICTOGRAMS, pictogram) ? PICTOGRAMS[pictogram]! : PICTOGRAMS.pin!))
  if (props.chart.name) {
    const name = document.createElement('span')
    name.className = 'place-name'
    name.textContent = filled(props.chart.name, row)
    pin.append(name)
  }
  return Leaflet.marker(at, { icon: Leaflet.divIcon({ html: pin, className: 'place', iconSize: [size, size] }) })
}

function iconOf(drawing: string): SVGElement {
  const icon = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  icon.setAttribute('viewBox', '0 0 24 24')
  icon.setAttribute('class', 'icon')
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path')
  path.setAttribute('d', drawing)
  icon.append(path)
  return icon
}
</script>

<template>
  <ChartKey v-if="coloring.key" :of="coloring.key" />
  <div ref="frame" class="chart-frame chart-map" />
  <p v-if="unknown.length" class="chart-note">A pin stands for {{ unknown.slice(0, 3).join(', ') }}{{ unknown.length > 3 ? '…' : '' }}: no pictogram has that name. Some are {{ Object.keys(PICTOGRAMS).slice(0, 12).join(', ') }}.</p>
</template>
