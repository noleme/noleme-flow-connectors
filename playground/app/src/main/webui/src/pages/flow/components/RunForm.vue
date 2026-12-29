<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import type { Checked } from '@/domain/flow'
import RunInputs from '@/pages/flow/components/RunInputs.vue'
import { givenAs } from '@/pages/flow/model/settings'

/**
 * Starts a run. Its inputs, the schedule of the flow and its API are in a window, which opens with the cog, or when an input is missing.
 * @property why it can't run, whatever its inputs are
 * @property turns when it runs by itself, in a few words
 * @property api whether programs can call it, in a few words
 */
const props = defineProps<{ inputs: Checked['inputs']; values: Record<string, unknown>; missing: string[]; why: string; turns: string; api: string; isBusy: boolean }>()
const emit = defineEmits<{ set: [key: string, value: unknown]; run: [] }>()

type Section = 'inputs' | 'schedule' | 'api'

/** The section that is unfolded when the window opens. */
const opened = ref<Section | null>(null)
/* Nothing is wrong before someone tries to run */
const isTried = ref(false)
const form = useTemplateRef<HTMLElement>('form')
const problems = computed(() => isTried.value ? props.missing.map(key => ({ step: null, setting: key, message: 'A run needs a value here' })) : [])
const isSet = (key: string) => givenAs(props.values[key]).trim() !== ''
const told = computed(() => [...props.inputs.map(({ key }) => `${key}: ${props.missing.includes(key) ? 'missing' : isSet(key) ? givenAs(props.values[key]) : 'its default'}`), `schedule: ${props.turns}`, `API: ${props.api}`].join('\n'))

async function open(section: Section) {
  opened.value = section
  await nextTick()
  const fields = 'input, textarea, select, button'
  const field = form.value?.querySelector<HTMLElement>(`.wrong :is(${fields})`) ?? form.value?.querySelector<HTMLElement>(fields)
  if (section === 'inputs')
    field?.focus()
}
defineExpose({ open })

function start() {
  isTried.value = props.missing.length > 0
  if (isTried.value)
    return open('inputs')
  opened.value = null
  emit('run')
}

/** Enter runs from a field, but not from the row of a list, which may have others to come. */
function stay(event: KeyboardEvent) {
  const field = event.target as HTMLElement
  if (field.matches('.setting-item input'))
    event.preventDefault()
}
</script>

<template>
  <div class="flow-run">
    <button type="button" class="btn-go joined" :disabled="why !== '' || isBusy" :title="why" @click="start"><AppIcon name="run" />Run</button>
    <button
      type="button" class="btn-go run-cog" :class="{ set: inputs.some(input => isSet(input.key)) }" aria-label="Inputs, scheduling and API" aria-haspopup="dialog" :title="told"
      @click="open(inputs.length ? 'inputs' : 'schedule')"
    ><AppIcon name="cog" /></button>
    <slot />
    <AppDialog v-if="opened" title="Run settings" class="run-settings" @close="opened = null">
      <details v-if="inputs.length" class="run-section" :open="opened === 'inputs'">
        <summary><AppIcon name="edit" />Inputs <small>of the runs you start yourself</small></summary>
        <form ref="form" class="run-inputs" @submit.prevent="start" @keydown.enter="stay">
          <RunInputs :inputs="inputs" :values="values" :problems="problems" @set="(key, value) => emit('set', key, value)" />
          <p class="run-end"><button type="submit" class="btn-go" :disabled="why !== '' || isBusy" :title="why"><AppIcon name="run" />Run</button></p>
        </form>
      </details>
      <details class="run-section" :open="opened === 'schedule'">
        <summary><AppIcon name="clock" />Scheduling <small>{{ turns }}</small></summary>
        <slot name="schedule" />
      </details>
      <details class="run-section" :open="opened === 'api'">
        <summary><AppIcon name="api" />API <small>{{ api }}</small></summary>
        <slot name="api" />
      </details>
    </AppDialog>
  </div>
</template>
