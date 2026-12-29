<script setup lang="ts">
import * as Leaflet from 'leaflet'
import { computed, useTemplateRef, watch } from 'vue'
import ChartKey from '@/components/chart/ChartKey.vue'
import { coloringOf, inkOn } from '@/components/chart/colors'
import type { Position } from '@/components/chart/maps'
import { filled, textOf, tipOf } from '@/components/chart/tip'
import { makeRoom, pinOf, told, useMap } from '@/components/chart/useMap'
import type { Places, Row } from '@/domain/chart'
import { PICTOGRAMS } from '@/domain/pictograms'
import { useTheme } from '@/layout/theme/useTheme'

const props = defineProps<{ chart: Places }>()

/** Past that, those in view are dots until someone looks closer: pictograms would hide one another, and be slow to move. */
const MOST_PINS = 300
const MOST_NAMES = 25

interface Place { row: Row; at: Position }

const { isDark } = useTheme()
const frame = useTemplateRef('frame')
const coloring = computed(() => coloringOf(props.chart, isDark.value))
const write = computed(() => {
  const { about, name, color } = props.chart
  const tip = tipOf(about)
  return (row: Row) => tip({ rows: [row], name: filled(name ?? '', row), values: color && row[color] !== undefined ? [{ value: textOf(row[color]), what: color }] : [] })
})
const places = computed((): Place[] => props.chart.rows.shown.map(row => ({ row, at: [Number(row[props.chart.latitude]), Number(row[props.chart.longitude])] })))
const nameOf = (row: Row) => filled(props.chart.pictogram, row)
const isEmoji = (name: string) => /\p{Extended_Pictographic}/u.test(name)
/* A pin stands for them */
const unknown = computed(() => [...new Set(props.chart.rows.shown.map(nameOf))].filter(name => !Object.hasOwn(PICTOGRAMS, name) && !isEmoji(name)))

let dots = Leaflet.layerGroup()
const pins = new Map<Place, Leaflet.Marker>()
const { look, again } = useMap(frame, { reach: () => places.value.map(place => place.at), draw: drawAll, move: draw })
watch(places, look)
watch([coloring, write], again)

function drawAll(map: Leaflet.Map) {
  pins.forEach(pin => pin.remove())
  pins.clear()
  dots.remove()
  const renderer = Leaflet.canvas({ padding: 0.5 })
  dots = Leaflet.layerGroup(places.value.map(place => told(Leaflet.circleMarker(place.at, { renderer, radius: 4.5, weight: 1, color: isDark.value ? '#101215' : '#ffffff', fillColor: coloring.value.of(place.row), fillOpacity: 0.9 }), () => write.value(place.row))))
  draw(map)
}

/** Those that stay in view aren't made again: one may be open. */
function draw(map: Leaflet.Map) {
  const bounds = map.getBounds().pad(0.15)
  const inView = new Set(places.value.filter(place => bounds.contains(place.at)))
  const areFew = inView.size <= MOST_PINS
  for (const [place, pin] of pins)
    if (!areFew || !inView.has(place)) {
      pin.remove()
      pins.delete(place)
    }
  if (areFew)
    inView.forEach(place => { if (!pins.has(place)) pins.set(place, told(markerOf(place), () => write.value(place.row)).addTo(map)) })
  if (areFew)
    dots.remove()
  else
    dots.addTo(map)
  frame.value?.classList.toggle('with-names', inView.size <= MOST_NAMES)
  if (props.chart.name && inView.size <= MOST_NAMES)
    makeRoom(places.value.flatMap(place => pins.get(place)?.getElement() ?? []))
}

function markerOf({ row, at }: Place): Leaflet.Marker {
  const color = coloring.value.of(row)
  const pictogram = nameOf(row)
  const { pin, marker } = pinOf(at, isEmoji(pictogram) ? 32 : 26, props.chart.name && filled(props.chart.name, row))
  pin.classList.toggle('is-emoji', isEmoji(pictogram))
  pin.style.setProperty('--place', color)
  pin.style.setProperty('--place-ink', inkOn(color))
  pin.prepend(isEmoji(pictogram) ? pictogram : iconOf(Object.hasOwn(PICTOGRAMS, pictogram) ? PICTOGRAMS[pictogram]! : PICTOGRAMS.pin!))
  return marker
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
