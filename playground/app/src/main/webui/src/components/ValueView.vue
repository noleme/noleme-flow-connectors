<script setup lang="ts">
import { computed, defineAsyncComponent } from 'vue'
import { tableOf, tablesOf } from '@/components/table'
import TablePages from '@/components/TablePages.vue'
import type { Chart } from '@/domain/chart'
import { usePages } from '@/services/tools/pages'

/** `charts` if it's one, or a list of them, as the server tells. What draws them is large: it comes with the first one. */
const props = defineProps<{ value: unknown; charts?: boolean }>()
const ChartView = defineAsyncComponent(() => import('@/components/chart/ChartView.vue'))
const drawn = computed(() => props.charts ? [props.value].flat() as Chart[] : [])
const table = computed(() => tableOf(props.value))
const several = computed(() => tablesOf(props.value))
const { page, before, shown } = usePages(computed(() => table.value?.rows ?? []))
const text = computed(() => typeof props.value === 'string' ? props.value : JSON.stringify(props.value, null, 2))
</script>

<template>
  <div v-if="charts" class="value-charts"><ChartView v-for="(chart, index) in drawn" :key="index" :chart="chart" /></div>
  <template v-else-if="table">
    <div class="value-table" tabindex="0">
      <table>
        <thead><tr><th v-for="column in table.columns" :key="column" scope="col">{{ column }}</th></tr></thead>
        <tbody>
          <tr v-for="(row, index) in shown" :key="before + index">
            <td v-for="(cell, at) in row" :key="at" :class="{ number: typeof cell === 'number' }">{{ cell }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <TablePages v-model="page" :total="table.rows.length" />
  </template>
  <ol v-else-if="several" class="value-several"><li v-for="(one, index) in several" :key="index"><ValueView :value="one" /></li></ol>
  <pre v-else class="value-text" tabindex="0">{{ text }}</pre>
</template>
