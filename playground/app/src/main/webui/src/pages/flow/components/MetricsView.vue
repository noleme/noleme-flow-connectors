<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import TablePages from '@/components/TablePages.vue'
import type { Spread } from '@/domain/activation'
import { getMeasures } from '@/services/api/activations'
import { errorText } from '@/services/api/client'
import { getMetrics } from '@/services/api/flows'
import { dateText, durationText } from '@/services/format/time'
import { usePages } from '@/services/tools/pages'
import { useAsync } from '@/services/tools/useAsync'

/** `activation` is the run that is shown, if there is one. */
const props = defineProps<{ flow: string; activation: string | undefined }>()
defineEmits<{ select: [step: string] }>()
const { data, error, run } = useAsync(async () => {
  const [own, all] = await Promise.all([props.activation ? getMeasures(props.activation) : null, getMetrics(props.flow)])
  return { own: own?.metrics, all }
})
onMounted(run)
const isOfAll = ref(!props.activation)
const metrics = computed(() => isOfAll.value ? data.value?.all.metrics : data.value?.own)
const { page, shown } = usePages(computed(() => metrics.value?.steps ?? []))
const empty = computed(() => isOfAll.value ? 'No metrics are kept for the runs of this flow.' : 'No metrics are kept for this run.')

/* Against the step that took the most in total, which is the first */
const share = ({ total }: Spread) => 100 * total / (metrics.value?.steps[0]?.took.total || 1)

const TIMES = ['Times', 'Total', 'Mean', '95% under', 'Longest']
const cells = ({ count, total, mean, p95, max }: Spread) => [count.toLocaleString(), ...[total, mean, p95, max].map(durationText)]
</script>

<template>
  <p v-if="error" class="form-error" role="alert">{{ errorText(error) }}</p>
  <div v-else-if="data" class="metrics-of" role="group" aria-label="Which runs">
    <button v-if="activation" type="button" class="btn-small" :aria-pressed="!isOfAll" @click="isOfAll = false">This run</button>
    <button type="button" class="btn-small" :aria-pressed="isOfAll" @click="isOfAll = true">The latest runs</button>
    <span v-if="isOfAll && data.all.since">{{ data.all.activations }} since {{ dateText(data.all.since) }}, with any version of the flow</span>
  </div>
  <p v-if="data && !metrics?.steps.length && !metrics?.runs.length" class="panel-empty">{{ empty }}</p>
  <div v-else-if="metrics" class="results">
    <section v-if="metrics.runs.length" class="result">
      <h3>Runs</h3>
      <div class="value-table" tabindex="0">
        <table>
          <thead><tr><th scope="col">What</th><th v-for="name in TIMES" :key="name" scope="col">{{ name }}</th></tr></thead>
          <tbody>
            <tr v-for="one in metrics.runs" :key="one.error"><td>{{ one.error === 'none' ? 'run that succeeded' : `run ended by ${one.error}` }}</td><td v-for="(cell, at) in cells(one.took)" :key="at" class="number">{{ cell }}</td></tr>
            <tr v-if="metrics.waits"><td title="How long a step was ready but had to wait for others to finish">wait for a free slot</td><td v-for="(cell, at) in cells(metrics.waits)" :key="at" class="number">{{ cell }}</td></tr>
          </tbody>
        </table>
      </div>
    </section>
    <section class="result">
      <h3>Steps <small>longest total time first</small></h3>
      <div class="value-table" tabindex="0">
        <table>
          <thead><tr><th scope="col">Step</th><th scope="col">Node</th><th scope="col">Outcome</th><th v-for="name in TIMES" :key="name" scope="col" :colspan="name === 'Total' ? 2 : 1">{{ name }}</th></tr></thead>
          <tbody>
            <tr v-for="one in shown" :key="`${one.step}/${one.node}/${one.outcome}`">
              <td><button type="button" class="btn-link-inline" @click="$emit('select', one.step)">{{ one.step }}</button></td>
              <td>{{ one.node }}</td><td>{{ one.outcome }}</td>
              <template v-for="(cell, at) in cells(one.took)" :key="at">
                <td v-if="TIMES[at] === 'Total'" class="metric-bar"><i :style="{ width: `${share(one.took)}%` }" /></td>
                <td class="number">{{ cell }}</td>
              </template>
            </tr>
          </tbody>
        </table>
      </div>
      <TablePages v-model="page" :total="metrics.steps.length" />
    </section>
    <section v-if="metrics.missed.length" class="result">
      <h3>Missed <small>values that were left out of a result</small></h3>
      <div class="value-table" tabindex="0">
        <table>
          <thead><tr><th scope="col">Step</th><th scope="col">Node</th><th scope="col">Why</th><th scope="col">Values</th></tr></thead>
          <tbody><tr v-for="one in metrics.missed" :key="`${one.step}/${one.node}/${one.reason}`"><td>{{ one.step }}</td><td>{{ one.node }}</td><td>{{ one.reason }}</td><td class="number">{{ one.count.toLocaleString() }}</td></tr></tbody>
        </table>
      </div>
    </section>
  </div>
</template>
