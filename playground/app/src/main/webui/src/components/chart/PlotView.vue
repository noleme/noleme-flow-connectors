<script setup lang="ts">
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import ChartKey from '@/components/chart/ChartKey.vue'
import { isTall, keyOf, plotOf, pointedAt, type Plotted } from '@/components/chart/plot'
import { comparedOf } from '@/components/chart/series'
import { tipOf, type Told } from '@/components/chart/tip'
import { useFrame } from '@/components/chart/useFrame'
import { useTheme } from '@/layout/theme/useTheme'

/** @property part of a chart that is drawn as several small ones: which of them it is */
const props = defineProps<{ chart: Plotted; part?: number }>()

const { isDark } = useTheme()
/* It has a height of its own, except for names that go down: they are as many as there are */
const frame = useTemplateRef('frame')
const drawing = useTemplateRef('drawing')
const tip = useTemplateRef('tip')
const told = shallowRef<Told | null>(null)
const { width, height, side, follow } = useFrame(frame)

const apart = computed(() => {
  const { chart, part } = props
  return part === undefined && (chart.type === 'bars' || chart.type === 'lines') && chart.apart ? comparedOf(chart, isDark.value) : null
})
const key = computed(() => props.part === undefined ? keyOf(props.chart, isDark.value) : null)
const write = computed(() => tipOf(props.chart.about.tooltip))

watch(() => [props.chart, width.value, isTall(props.chart) ? 0 : height.value, isDark.value], () => {
  if (!width.value || !drawing.value)
    return
  told.value = null
  const plot = plotOf(props.chart, { width: width.value, height: height.value, isDark: isDark.value }, props.part)
  plot.addEventListener('input', () => { told.value = pointedAt(plot) })
  drawing.value.replaceChildren(plot)
})
watch(told, now => { if (now) tip.value?.replaceChildren(write.value(now)) }, { flush: 'post' })
</script>

<template>
  <template v-if="apart">
    <div class="chart-apart">
      <section v-for="({ name }, index) in apart.series" :key="name"><h4>{{ name }}</h4><PlotView :chart="chart" :part="index" /></section>
    </div>
    <p v-if="apart.left" class="chart-note">{{ apart.left.toLocaleString() }} others aren't drawn: these are the largest ones.</p>
  </template>
  <template v-else>
    <ChartKey v-if="key" :of="key" :unit="chart.about.unit" />
    <div ref="frame" class="chart-frame" :class="{ 'as-tall-as-needed': isTall(chart) }" @pointermove.capture="follow">
      <div ref="drawing" />
      <div v-show="told" ref="tip" class="chart-tip" :style="side" />
    </div>
  </template>
</template>
