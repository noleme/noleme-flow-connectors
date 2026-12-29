<script setup lang="ts">
import { computed } from 'vue'
import { isOver, type Activation, type Timing } from '@/domain/activation'
import { timelineOf } from '@/pages/flow/model/timeline'
import { durationText } from '@/services/format/time'

/** `failed` are the steps that stopped the run. */
const props = defineProps<{ activation: Activation; timings: Record<string, Timing>; failed: string[] }>()
defineEmits<{ select: [step: string] }>()
const timeline = computed(() => timelineOf(props.timings))
const every = computed(() => `${timeline.value.ticks[1]?.left ?? 100}%`)
</script>

<template>
  <p v-if="!timeline.rows.length" class="panel-empty">{{ isOver(activation.state) ? 'No step ran.' : 'A step appears here once it has finished with a value.' }}</p>
  <table v-else class="timeline" :style="{ '--every': every }">
    <thead>
      <tr>
        <th scope="col">Step</th>
        <th scope="col" class="timeline-axis"><span class="sr-only">When it ran</span><span v-for="tick in timeline.ticks" :key="tick.at" :style="{ left: `${tick.left}%` }" aria-hidden="true">{{ durationText(tick.at) }}</span></th>
        <th scope="col" title="Since the start of the run">Started at</th>
        <th scope="col" title="From its first value to its last one">Lasted</th>
        <th scope="col" title="Total working time for all values. It can exceed the elapsed time when values are processed in parallel">Busy</th>
        <th scope="col" title="Longest time for a single value">Slowest</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="row in timeline.rows" :key="row.step" :class="{ failed: failed.includes(row.step) }">
        <th scope="row"><button type="button" class="btn-link-inline" @click="$emit('select', row.step)">{{ row.step }}</button><template v-if="failed.includes(row.step)"> failed</template></th>
        <td class="timeline-track"><i :style="{ left: `${row.left}%`, width: `${row.width}%` }" :title="`${row.step}: ${durationText(row.from)} to ${durationText(row.to)}`" /></td>
        <td>{{ durationText(row.from) }}</td>
        <td>{{ durationText(row.to - row.from) }}</td>
        <td>{{ durationText(row.busy) }}</td>
        <td>{{ durationText(row.slowest) }}</td>
      </tr>
    </tbody>
  </table>
</template>
