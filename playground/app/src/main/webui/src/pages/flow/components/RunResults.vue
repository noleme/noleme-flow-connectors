<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef, watch } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import ValueView from '@/components/ValueView.vue'
import { isOver, type Activation, type Kept, type Outcome } from '@/domain/activation'
import ProblemLine from '@/pages/flow/components/ProblemLine.vue'

/** `steps` are those that are selected in the graph: what they kept is opened and stands out. */
const props = defineProps<{ activation: Activation; outcome: Outcome | null; steps: string[] }>()
defineEmits<{ select: [step: string] }>()
/** Those that are open. They stay so in the next run. */
const open = defineModel<string[]>('open', { required: true })

const listed = (all: Record<string, Kept> | undefined, kind: string) => Object.entries(all ?? {}).map(([name, value]) => ({ id: `${kind}/${name}`, name, value, kind }))
const kept = computed(() => [
  ...listed(props.outcome?.failures, 'failed without stopping the run'),
  ...listed(props.outcome?.results, 'result'),
  ...listed(props.outcome?.samples, 'sample'),
])
/* A step that is a flow stands for those in it */
const chosen = computed(() => kept.value.filter(({ value }) => props.steps.some(step => value.step === step || value.step.startsWith(`${step}/`))).map(one => one.id))
const list = useTemplateRef('list')

const toggle = (id: string) => { open.value = open.value.includes(id) ? open.value.filter(one => one !== id) : [...open.value, id] }

watch(() => chosen.value.join('\n'), async () => {
  if (!chosen.value.length)
    return
  open.value = [...new Set([...open.value, ...chosen.value])]
  await nextTick()
  list.value?.querySelector('.chosen')?.scrollIntoView({ block: 'nearest' })
}, { immediate: true, flush: 'post' })

const largerId = ref<string | null>(null)
const larger = computed(() => kept.value.find(one => one.id === largerId.value))

/** What a sample or a failure keeps are the latest values, and what a list that is too large keeps are the first ones. */
function count({ value: { seen, value, charts, cut }, kind }: { value: Kept; kind: string }): string {
  const what = charts ? 'chart' : 'value'
  const shown = Array.isArray(value) ? value.length : seen
  const all = shown < seen ? `the ${kind === 'result' ? 'first' : 'last'} ${shown} of ${seen}` : seen === 1 ? `1 ${what}` : `${seen} ${what}s`
  return cut ? `${all}, too large to keep whole` : all
}
</script>

<template>
  <div ref="list" class="results">
    <p v-if="activation.state === 'QUEUED'" class="panel-empty">It is waiting for its turn.</p>
    <p v-else-if="!isOver(activation.state)" class="panel-empty">{{ kept.length ? 'It is running: these are the latest values.' : 'It is running. Samples appear here as values arrive, and the collected results once it is over.' }}</p>
    <p v-else-if="activation.state === 'LOST'" class="panel-empty">The server stopped while it was running: how far it went isn't known.</p>
    <p v-else-if="!outcome && !activation.startedAt" class="panel-empty">It was stopped before its turn.</p>
    <ProblemLine v-for="problem in outcome?.problems" :key="problem.message" :problem="problem" @select="$emit('select', $event)" />
    <section v-for="one in kept" :key="one.id" class="result result-fold" :class="{ chosen: chosen.includes(one.id) }">
      <h3><button type="button" :aria-expanded="open.includes(one.id)" @click="toggle(one.id)"><AppIcon :name="open.includes(one.id) ? 'more' : 'after'" />{{ one.name }} <small>{{ one.kind }}, {{ count(one) }}</small></button><button type="button" :aria-label="`Open ${one.name} in a window`" title="Open in a window" @click="largerId = one.id"><AppIcon name="larger" /></button></h3>
      <div v-if="open.includes(one.id)" class="result-body"><ValueView :value="one.value.value" :charts="one.value.charts" /></div>
    </section>
    <p v-if="activation.state === 'SUCCEEDED' && outcome && !kept.length" class="panel-empty">It kept no results. To keep some, add a flow.collect or a flow.sample step.</p>
    <AppDialog v-if="larger" class="result-window" :title="larger.name" :words="`${larger.kind}, ${count(larger)}`" @close="largerId = null"><ValueView :value="larger.value.value" :charts="larger.value.charts" /></AppDialog>
  </div>
</template>
