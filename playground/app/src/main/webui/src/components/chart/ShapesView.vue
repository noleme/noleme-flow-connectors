<script setup lang="ts">
import * as Leaflet from 'leaflet'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import ChartKey from '@/components/chart/ChartKey.vue'
import SizeKey from '@/components/chart/SizeKey.vue'
import { drawnOf, type Area, type Mark, type Position } from '@/components/chart/maps'
import { tipOf } from '@/components/chart/tip'
import { makeRoom, pinOf, told, useMap } from '@/components/chart/useMap'
import type { Mapped } from '@/domain/chart'
import { useTheme } from '@/layout/theme/useTheme'
import { getAreas } from '@/services/api/map'

/** A map with circles, areas or lines over it. */
const props = defineProps<{ chart: Mapped }>()

const MOST_NAMES = 25

const { isDark } = useTheme()
const frame = useTemplateRef('frame')
const areas = shallowRef<Area[]>([])
const isMissing = shallowRef(false)
const drawn = computed(() => drawnOf(props.chart, isDark.value, areas.value))
const write = computed(() => tipOf(props.chart.about))
/* One without a row has nothing for the text of the flow */
const writePlain = tipOf()

let shapes = Leaflet.layerGroup()
let names = Leaflet.layerGroup()
const { look, again } = useMap(frame, { reach: () => drawn.value.reach, draw, move: name })
watch(() => props.chart.type === 'areas' ? props.chart.borders : null, async borders => {
  areas.value = borders ? await getAreas(borders).catch(() => { isMissing.value = true; return [] }) : []
}, { immediate: true })
watch([() => props.chart, areas], look)
watch([isDark, write], again)

function draw(map: Leaflet.Map) {
  shapes.remove()
  /* A line is hard to point at */
  const renderer = Leaflet.canvas({ padding: 0.5, tolerance: 4 })
  shapes = Leaflet.layerGroup(drawn.value.marks.flatMap(mark => layersOf(mark, renderer))).addTo(map)
  name(map)
}

function layersOf(mark: Mark, renderer: Leaflet.Canvas): Leaflet.Layer[] {
  const [surface, text] = isDark.value ? ['#101215', '#ffffff'] : ['#ffffff', '#14171b']
  let at: Position = [0, 0]
  const tell = () => {
    const now = mark.told(at)
    return now.rows.length ? write.value(now) : writePlain(now)
  }
  const { color } = mark
  switch (mark.type) {
    case 'circle':
      return [told(Leaflet.circleMarker(mark.at, { renderer, radius: mark.radius, weight: 1, color: surface, fillColor: color, fillOpacity: 0.75 }), tell)]
    case 'area': {
      const style = { weight: mark.isEmpty ? 0.5 : 1, color: mark.isEmpty ? '#80858d' : surface }
      const area = Leaflet.polygon(mark.shape, { renderer, ...style, fillColor: color, fillOpacity: mark.isEmpty ? 0.12 : 0.8, smoothFactor: 0.6 })
      return [told(area, tell, { sticky: true })
        .on('mouseover', () => area.setStyle({ weight: 2, color: text }).bringToFront())
        .on('mouseout', () => area.setStyle(style))]
    }
    case 'line': {
      const line = Leaflet.polyline(mark.positions, { renderer, weight: mark.width, color, opacity: 0.8, smoothFactor: 0.6, lineCap: mark.arrow ? 'butt' : 'round' })
      const point = ({ latlng }: Leaflet.LeafletMouseEvent) => { at = [latlng.lat, latlng.lng] }
      /* Before the tooltip looks at what it tells */
      line.on('mouseover', point).on('click', point).on('mousemove', event => { point(event); line.getTooltip()?.update() })
      return [told(line, tell, { sticky: true }), ...endsOf(mark, renderer, surface)]
    }
  }
}

/** An arrow where a link leads. A path starts at a ring, and ends at a dot. A link that leads where it starts is a dot too. */
function endsOf({ positions, color, width, arrow }: Mark & { type: 'line' }, renderer: Leaflet.Canvas, surface: string): Leaflet.Layer[] {
  const plain = { renderer, interactive: false, fillOpacity: 1 }
  if (!arrow)
    return [
      Leaflet.circleMarker(positions[0]!, { ...plain, radius: 3.5, weight: 2, color, fillColor: surface }),
      Leaflet.circleMarker(positions.at(-1)!, { ...plain, radius: 5, weight: 1.5, color: surface, fillColor: color }),
    ]
  const size = 6 + 2.9 * width
  const head = document.createElement('i')
  head.className = 'map-arrow'
  head.style.setProperty('--place', color)
  head.style.transform = `rotate(${arrow.angle}deg)`
  return [Leaflet.marker(arrow.at, { interactive: false, keyboard: false, icon: Leaflet.divIcon({ html: head, className: 'place', iconSize: [size, size] }) })]
}

/** The largest circles in view have their name. */
function name(map: Leaflet.Map) {
  names.remove()
  const bounds = map.getBounds()
  const circles = drawn.value.marks.flatMap(mark => mark.type === 'circle' && mark.name && bounds.contains(mark.at) ? [{ ...mark, name: mark.name }] : [])
  const pins = circles.slice(0, MOST_NAMES).map(circle => {
    const { pin, marker } = pinOf(circle.at, 2 * circle.radius, circle.name, { interactive: false, keyboard: false })
    pin.classList.add('is-only-a-name')
    return marker
  })
  names = Leaflet.layerGroup(pins).addTo(map)
  const { left, top } = map.getContainer().getBoundingClientRect()
  makeRoom(pins.flatMap(pin => pin.getElement() ?? []), circles.slice(MOST_NAMES).map(({ at, radius }) => {
    const { x, y } = map.latLngToContainerPoint(at)
    return new DOMRect(left + x - radius, top + y - radius, 2 * radius, 2 * radius)
  }))
}
</script>

<template>
  <ChartKey v-if="drawn.key" :of="drawn.key" />
  <SizeKey v-if="drawn.sizes" :of="drawn.sizes" />
  <div ref="frame" class="chart-frame chart-map is-pale with-names" />
  <p v-if="isMissing" class="chart-note">The borders couldn't be loaded. Reload the page to try again.</p>
</template>
