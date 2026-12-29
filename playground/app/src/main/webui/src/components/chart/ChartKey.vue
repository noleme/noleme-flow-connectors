<script setup lang="ts">
import type { Key } from '@/components/chart/colors'
import { labelOf, writerOf } from '@/components/chart/numbers'

/** What the colours of a chart stand for. */
defineProps<{ of: Key; unit?: string | null }>()
</script>

<template>
  <ul v-if="of.type === 'names'" class="chart-key">
    <li v-for="one in of.names" :key="one.name"><i :style="{ background: one.color }" />{{ one.name }}</li>
  </ul>
  <p v-else class="chart-key">{{ labelOf(of.column, unit) }} <span>{{ writerOf([of.from, of.to])(of.from) }}</span><i class="shades"><b v-for="shade in of.shades" :key="shade" :style="{ background: shade }" /></i><span>{{ writerOf([of.from, of.to])(of.to) }}</span><span v-if="of.isLog">(log scale)</span></p>
</template>
