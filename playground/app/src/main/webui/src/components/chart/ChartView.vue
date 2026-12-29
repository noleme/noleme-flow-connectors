<script setup lang="ts">
import { computed, ref } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import FiguresView from '@/components/chart/FiguresView.vue'
import MapView from '@/components/chart/MapView.vue'
import NetworkView from '@/components/chart/NetworkView.vue'
import PlotView from '@/components/chart/PlotView.vue'
import ShapesView from '@/components/chart/ShapesView.vue'
import ValueView from '@/components/ValueView.vue'
import type { Chart, Lines } from '@/domain/chart'

const props = defineProps<{ chart: Chart }>()
const isTable = ref(false)
/* A row of a histogram, of a box plot or of a density stands for several of the table */
const shown = computed(() => {
  const { type, rows } = props.chart
  return type === 'ranges' || type === 'boxes' || type === 'hexagons' ? rows.shown.reduce((sum, row) => sum + Number(row.rows), 0) : rows.shown.length
})
const why = computed(() => {
  const { chart } = props
  switch (chart.type) {
    case 'places':
    case 'paths': return 'The others have no location, or are beyond the limit'
    case 'hexagons': return 'The others have no location or no number'
    case 'bubbles': return `The others have no location, no ${chart.size} above 0, or are beyond the limit`
    case 'routes': return `The others lack a location${chart.size ? `, have no ${chart.size} above 0,` : ''} or are beyond the limit`
    case 'areas': return `The others have no ${chart.color}, or an unknown ${chart.borders === 'COUNTRIES' ? 'country' : 'French department'}${chart.unknown.length ? `, such as ${chart.unknown.join(', ')}` : ''}`
    case 'links': return 'The others lack one end, or are beyond the limit'
    case 'figures': return 'Only the first ones are used'
    case 'ranges': return 'The others have no number'
    case 'bars':
    case 'lines': return `The others have nothing to draw, or are beyond the limit${chart.color ? ' and left out of the sums' : ''}`
    default: return 'The others have nothing to draw, or are beyond the limit'
  }
})
/* The line goes up and down between them */
const isMixed = computed(() => {
  const { chart } = props
  return chart.type === 'lines' && !chart.color && new Set(chart.rows.shown.map(row => row[chart.x])).size < shown.value
})
</script>

<template>
  <figure class="chart" :aria-label="chart.about.title ?? undefined">
    <figcaption>
      <strong>{{ chart.about.title }}</strong>
      <button type="button" class="btn-small" :aria-pressed="isTable" @click="isTable = !isTable"><AppIcon name="table" />Table</button>
    </figcaption>
    <p v-if="!shown" class="panel-empty">There is nothing to draw: the table has {{ chart.rows.total ? 'no row with the values that this chart needs' : 'no rows' }}.</p>
    <ValueView v-else-if="isTable" :value="chart.rows.shown" />
    <MapView v-else-if="chart.type === 'places'" :chart="chart" />
    <ShapesView v-else-if="chart.type === 'bubbles' || chart.type === 'hexagons' || chart.type === 'areas' || chart.type === 'routes' || chart.type === 'paths'" :chart="chart" />
    <NetworkView v-else-if="chart.type === 'links'" :chart="chart" />
    <FiguresView v-else-if="chart.type === 'figures'" :chart="chart" />
    <PlotView v-else :chart="chart" />
    <p v-if="shown && shown < chart.rows.total" class="chart-note">{{ shown.toLocaleString() }} of {{ chart.rows.total.toLocaleString() }} rows. {{ why }}.</p>
    <p v-if="isMixed && !isTable" class="chart-note">Several rows have the same {{ (chart as Lines).x }}: set <code>color</code> to the column that tells the lines apart.</p>
  </figure>
</template>
