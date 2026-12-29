<script setup lang="ts">
import { computed } from 'vue'
import { numberOf, writerOf } from '@/components/chart/numbers'
import type { Figures } from '@/domain/chart'

/** Some numbers to read. Each has as many decimals as it needs: they aren't of the same thing. */
const props = defineProps<{ chart: Figures }>()
const figures = computed(() => {
  const row = props.chart.rows.shown[0] ?? {}
  return props.chart.y.filter(name => row[name] !== undefined).map(name => ({ name, value: writerOf([numberOf(row[name])])(numberOf(row[name])) }))
})
</script>

<template>
  <dl class="chart-figures">
    <div v-for="{ name, value } in figures" :key="name"><dt>{{ name }}</dt><dd>{{ value }} <small v-if="chart.about.unit">{{ chart.about.unit }}</small></dd></div>
  </dl>
</template>
