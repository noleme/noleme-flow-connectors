<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import ChoiceSwitch from '@/components/ChoiceSwitch.vue'
import type { Checked, Offered } from '@/domain/flow'
import { UNITS, type ToldSchedule, type Unit, type Wanted, type When } from '@/domain/schedule'
import RunInputs from '@/pages/flow/components/RunInputs.vue'
import { givenAs } from '@/pages/flow/model/settings'
import { checkSchedule, removeSchedule, setSchedule } from '@/services/api/schedules'
import { dateText } from '@/services/format/time'
import { mayRun, WHY_NOT_RUN } from '@/services/tools/me'
import { useAttempt } from '@/services/tools/useAttempt'
import { useCheck } from '@/services/tools/useCheck'

/**
 * When a flow runs by itself, and with what.
 * @property told the schedule that it has
 * @property isChanged whether its text has changes that aren't saved
 */
const props = defineProps<{ flow: string; told: ToldSchedule | null; inputs: Checked['inputs']; variables: Offered[]; isChanged: boolean }>()
const emit = defineEmits<{ changed: [told: ToldSchedule | null] }>()

/** What the day of a turn gives. */
const DAYS: Offered[] = ['today', 'yesterday'].map(key => ({ key, schema: { type: 'string', format: 'date' }, isVariable: true }))
/* A run has its inputs before it starts, and those of run come after */
const offered = computed(() => [...DAYS, ...props.variables.filter(({ key }) => !key.startsWith('run.'))])
const KINDS: Record<When['kind'], string> = { every: 'At intervals', cron: 'Cron', always: 'Always active' }
const ZONES = Intl.supportedValuesOf('timeZone')

const kind = ref<When['kind']>('every')
const many = ref(1)
const unit = ref<Unit>('HOURS')
const expression = ref('0 2 * * *')
const zone = ref(Intl.DateTimeFormat().resolvedOptions().timeZone)
const values = ref<Record<string, unknown>>({})
const next = shallowRef<string[]>([])
const { refused, isBusy, attempt } = useAttempt()

const isOn = computed(() => props.told?.schedule.isOn ?? false)
const wanted = computed<Wanted>(() => ({
  when: kind.value === 'every' ? { kind: 'every', many: Math.floor(Number(many.value)) || 0, unit: unit.value } : kind.value === 'cron' ? { kind: 'cron', expression: expression.value.trim(), zone: zone.value.trim() } : { kind: 'always' },
  inputs: Object.fromEntries(props.inputs.map(({ key }) => [key, givenAs(values.value[key])]).filter(([, value]) => value !== '' && value !== '[]')),
  isOn: true,
}))
const textOf = ({ when, inputs }: Wanted) => JSON.stringify([Object.entries(when).sort(), Object.entries(inputs).sort()])
const isEdited = computed(() => !props.told || textOf(wanted.value) !== textOf(props.told.schedule))

watch(() => props.told?.schedule.since, () => {
  if (!props.told)
    return
  const { when, inputs } = props.told.schedule
  kind.value = when.kind
  if (when.kind === 'every')
    [many.value, unit.value] = [when.many, when.unit]
  if (when.kind === 'cron')
    [expression.value, zone.value] = [when.expression, when.zone]
  values.value = { ...inputs }
}, { immediate: true })

useCheck(() => textOf(wanted.value), () => checkSchedule(props.flow, wanted.value), (told, why) => [next.value, refused.value] = [told?.next ?? [], why])

const set = (isOn: boolean) => attempt(async () => emit('changed', await setSchedule(props.flow, { ...wanted.value, isOn })))
const remove = () => attempt(async () => {
  await removeSchedule(props.flow)
  emit('changed', null)
})
</script>

<template>
  <form @submit.prevent="set(true)">
    <fieldset class="schedule" :disabled="!mayRun">
      <p v-if="!mayRun" class="setting-words">{{ WHY_NOT_RUN }}.</p>
      <ChoiceSwitch v-model="kind" label="How it runs by itself" :choices="KINDS" />

      <div v-if="kind === 'every'" class="schedule-when">
        <label for="schedule-many">Every</label>
        <input id="schedule-many" v-model="many" type="text" inputmode="numeric" class="schedule-many" autocomplete="off" />
        <select v-model="unit" aria-label="Unit"><option v-for="one in UNITS" :key="one" :value="one">{{ one.toLowerCase() }}</option></select>
      </div>
      <div v-else-if="kind === 'cron'" class="schedule-when">
        <label class="form-field">Cron expression <input v-model="expression" type="text" class="schedule-cron" spellcheck="false" autocomplete="off" /></label>
        <label class="form-field">Time zone <input v-model="zone" type="text" list="time-zones" class="schedule-zone" spellcheck="false" autocomplete="off" /></label>
        <datalist id="time-zones"><option v-for="one in ZONES" :key="one" :value="one" /></datalist>
        <p class="setting-words">Minute, hour, day of the month, month, and day of the week. For example, <code>0 2 * * *</code> is every day at 2:00.</p>
      </div>
      <p v-else class="setting-words">The flow restarts each time it ends. While this is enabled, it can't be run by hand, and stopping its run disables the schedule.</p>

      <div v-if="inputs.length" class="run-inputs">
        <h3>Inputs of the scheduled runs</h3>
        <RunInputs :inputs="inputs" :values="values" :problems="[]" :offered="offered" @set="(key, value) => values[key] = value" />
      </div>

      <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
      <div v-else-if="kind !== 'always'" class="schedule-next">
        <h3>{{ isOn && !isEdited ? 'Next runs' : 'Next runs, once it is enabled' }}</h3>
        <ol><li v-for="time in isOn && !isEdited ? told!.next : next" :key="time">{{ dateText(time) }}</li></ol>
      </div>
      <p v-else-if="isOn && !isEdited && told!.next[0]" class="setting-words">Next run on {{ dateText(told!.next[0]) }}.</p>
      <p v-if="told?.schedule.skipped" class="setting-words">{{ told.schedule.skipped }} {{ told.schedule.skipped === 1 ? 'run was' : 'runs were' }} skipped since {{ dateText(told.schedule.since) }}, because the flow was still running.</p>
      <p v-if="isChanged" class="setting-words">Scheduled runs use the last saved version, without your unsaved changes.</p>

      <p class="schedule-buttons">
        <button type="submit" class="btn-apply" :disabled="isBusy || refused !== '' || (isOn && !isEdited)"><AppIcon :name="isOn ? 'save' : 'clock'" />{{ isOn ? 'Save the schedule' : 'Enable' }}</button>
        <button v-if="isOn" type="button" class="btn-reset" :disabled="isBusy" @click="set(false)"><AppIcon name="pause" />Disable</button>
        <button v-if="told && !isOn" type="button" class="btn-danger" :disabled="isBusy" @click="remove"><AppIcon name="remove" />Remove</button>
      </p>
    </fieldset>
  </form>
</template>
