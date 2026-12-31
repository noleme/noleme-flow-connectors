<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import ChoiceSwitch from '@/components/ChoiceSwitch.vue'
import CopyBlock from '@/components/CopyBlock.vue'
import DropdownMenu from '@/components/DropdownMenu.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import type { Format, ToldEndpoint, Verb, WantedEndpoint } from '@/domain/endpoint'
import type { Checked, Setting } from '@/domain/flow'
import RunInputs from '@/pages/flow/components/RunInputs.vue'
import { exampleOf, givenAs, kindOf, toldOf } from '@/pages/flow/model/settings'
import { checkEndpoint, removeEndpoint, setEndpoint } from '@/services/api/endpoints'
import { commandOf, isInAddress, tool, TOOLS } from '@/services/tools/commands'
import { mayRun, me, WHY_NOT_RUN } from '@/services/tools/me'
import { useAttempt } from '@/services/tools/useAttempt'
import { useCheck } from '@/services/tools/useCheck'

/**
 * How programs call a flow: what a request can send, and which result answers it.
 * @property told the API that it has
 * @property results the names of what it keeps
 * @property isChanged whether its text has changes that aren't saved
 */
const props = defineProps<{ flow: string; told: ToldEndpoint | null; inputs: Checked['inputs']; results: string[]; isChanged: boolean }>()
const emit = defineEmits<{ changed: [told: ToldEndpoint | null] }>()

const VERBS: Verb[] = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE']
const FORMATS: Record<Format, string> = { JSON: 'JSON', TEXT: 'Plain text' }
/** In seconds. */
const UNITS = { SECONDS: 1, MINUTES: 60, HOURS: 3600, DAYS: 86_400 }
type Input = Checked['inputs'][number]

const verb = ref<Verb>('POST')
const picked = ref('')
const format = ref<Format>('JSON')
/** The keys that a request can send, once someone changed them here. */
const chosen = ref<string[] | null>(null)
const values = ref<Record<string, unknown>>({})
const isCached = ref(false)
const many = ref(1)
const unit = ref<keyof typeof UNITS>('MINUTES')
const { refused, isBusy, attempt } = useAttempt()

const isOn = computed(() => props.told?.endpoint.isOn ?? false)
/* The last one is often what the flow is for */
const result = computed({ get: () => picked.value || (props.results.at(-1) ?? ''), set: name => picked.value = name })
/** At first, those that a run can't start without. */
const asked = computed(() => chosen.value ?? props.told?.endpoint.asked ?? props.inputs.filter(input => input.schema.default === undefined).map(input => input.key))
const sent = computed(() => props.inputs.filter(input => asked.value.includes(input.key)))
const others = computed(() => props.inputs.filter(input => !asked.value.includes(input.key)))
/** The others that have a value here, or need one. The flow has a value for the rest. */
const fixed = computed(() => others.value.filter(input => input.schema.default === undefined || input.key in values.value))
const wanted = computed<WantedEndpoint>(() => ({
  verb: verb.value,
  result: result.value,
  format: format.value,
  asked: sent.value.map(input => input.key),
  inputs: Object.fromEntries(props.inputs.map(({ key }) => [key, givenAs(values.value[key])]).filter(([, value]) => value !== '' && value !== '[]')),
  cacheSeconds: isCached.value ? (Math.floor(Number(many.value)) || 0) * UNITS[unit.value] : null,
  isOn: true,
}))
const textOf = ({ verb, result, format, asked, inputs, cacheSeconds }: WantedEndpoint) => JSON.stringify([verb, result, format, cacheSeconds, [...asked].sort(), Object.entries(inputs).sort()])
const isEdited = computed(() => !props.told || textOf(wanted.value) !== textOf(props.told.endpoint))

const example = computed(() => commandOf(
  tool.value,
  verb.value,
  `${window.location.origin}/api/flows/run/${props.flow}`,
  me.value.isLogin ? { 'X-API-Key': 'YOUR_KEY' } : {},
  Object.fromEntries(sent.value.map(input => [input.key, exampleOf(input.schema)]))
))

watch(() => props.told?.endpoint.since, () => {
  chosen.value = null
  if (!props.told)
    return
  verb.value = props.told.endpoint.verb
  picked.value = props.told.endpoint.result
  format.value = props.told.endpoint.format
  values.value = { ...props.told.endpoint.inputs }
  const seconds = props.told.endpoint.cacheSeconds
  isCached.value = seconds !== null
  if (seconds === null)
    return
  /* The largest one that it's a whole number of */
  unit.value = (Object.keys(UNITS) as (keyof typeof UNITS)[]).findLast(one => seconds % UNITS[one] === 0)!
  many.value = seconds / UNITS[unit.value]
}, { immediate: true })

const add = (key: string) => chosen.value = [...asked.value, key]
/** What was typed was for the requests that don't send it. */
function takeOff(key: string) {
  chosen.value = asked.value.filter(one => one !== key)
  delete values.value[key]
}

/** The field of the value that stands in for one that isn't sent. */
function standIn({ schema, ...input }: Input): Input {
  const { default: usual, ...rest }: Setting = schema
  const without = usual === undefined ? 'Leave it empty to refuse such requests.' : `Leave it empty to use the flow's own default: ${toldOf(usual)}`
  return { ...input, schema: { ...rest, description: `Used when a request doesn't send \`${input.key}\`. ${without}` } }
}

useCheck(() => textOf(wanted.value), () => checkEndpoint(props.flow, wanted.value), (_, why) => refused.value = why)

const set = (isOn: boolean) => attempt(async () => emit('changed', await setEndpoint(props.flow, { ...wanted.value, isOn })))
const remove = () => attempt(async () => {
  await removeEndpoint(props.flow)
  emit('changed', null)
})
</script>

<template>
  <form @submit.prevent="set(true)">
    <fieldset class="schedule" :disabled="!mayRun">
      <p v-if="!mayRun" class="setting-words">{{ WHY_NOT_RUN }}.</p>
      <p class="setting-words">Let another program run this flow with an HTTP request. The request waits for the run to end, and gets one of its results as the answer.</p>

      <section class="endpoint-part">
        <h3>Request</h3>
        <label class="form-field">HTTP verb
          <select v-model="verb"><option v-for="one in VERBS" :key="one">{{ one }}</option></select>
        </label>
        <p class="setting-words">{{ isInAddress(verb) ? 'Inputs are sent in the address, after a question mark.' : 'Inputs are sent in the body, as a JSON object.' }}<template v-if="verb === 'GET'"> Opening the address runs the flow, so use GET for flows that only read.</template></p>
      </section>

      <section class="endpoint-part">
        <h3>Answer</h3>
        <div class="schedule-when">
          <label class="form-field">Result
            <select v-model="result" :disabled="!results.length">
              <option v-if="result && !results.includes(result)" :value="result">{{ result }} (not in the flow)</option>
              <option v-for="name in results" :key="name" :value="name">{{ name }}</option>
            </select>
          </label>
          <div class="form-field">Format <ChoiceSwitch v-model="format" label="Format of the answer" :choices="FORMATS" /></div>
        </div>
        <p class="setting-words">{{ format === 'JSON' ? 'The result is sent as JSON.' : 'A text is sent as it is, without quotes. Any other result is still written as JSON.' }}</p>
      </section>

      <section v-if="inputs.length" class="endpoint-part">
        <h3>Inputs that callers can send</h3>
        <p class="setting-words">Add each input of the flow that a request can set. The others keep the flow's own default value.</p>
        <fieldset v-for="input in sent" :key="input.key" class="endpoint-input">
          <legend>{{ input.key }} <small>{{ kindOf(input.schema) }}</small></legend>
          <p v-if="input.schema.description" class="setting-words"><MarkdownText :text="input.schema.description" is-line /></p>
          <RunInputs :inputs="[standIn(input)]" :values="values" :problems="[]" title="defaultValue" @set="(key, value) => values[key] = value" />
          <button type="button" class="btn-small" :aria-label="`Remove ${input.key}`" @click="takeOff(input.key)"><AppIcon name="remove" />Remove</button>
        </fieldset>
        <DropdownMenu v-if="others.length && mayRun">
          <template #label><AppIcon name="add" />Add input</template>
          <button v-for="input in others" :key="input.key" type="button" class="dropdown-item" @click="add(input.key)"><AppIcon name="add" /><b>{{ input.key }}</b><small>{{ kindOf(input.schema) }}</small></button>
        </DropdownMenu>
      </section>

      <section v-if="fixed.length" class="endpoint-part">
        <h3>Inputs that callers can't change</h3>
        <p class="setting-words">Every run that a request starts uses these values.</p>
        <RunInputs :inputs="fixed" :values="values" :problems="[]" @set="(key, value) => values[key] = value" />
      </section>

      <section class="endpoint-part">
        <h3>Cache</h3>
        <label class="setting-check"><input v-model="isCached" type="checkbox" /> Reuse answers</label>
        <div v-if="isCached" class="schedule-when">
          <label for="cache-many">For</label>
          <input id="cache-many" v-model="many" type="text" inputmode="numeric" class="schedule-many" autocomplete="off" />
          <select v-model="unit" aria-label="Unit"><option v-for="(_, one) in UNITS" :key="one" :value="one">{{ one.toLowerCase() }}</option></select>
        </div>
        <p class="setting-words">{{ isCached ? "During this time, requests with the same inputs get the same answer, and the flow doesn't run again. It can be up to a day." : 'Every request runs the flow.' }}</p>
      </section>

      <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
      <div v-else class="endpoint-example">
        <h3>{{ isOn && !isEdited ? 'Example request' : 'Example request, once it is enabled' }}</h3>
        <CopyBlock :text="example"><ChoiceSwitch v-model="tool" label="Tool that sends the request" :choices="TOOLS" /></CopyBlock>
        <p v-if="me.isLogin" class="setting-words">Replace YOUR_KEY with an <RouterLink to="/keys" class="table-link">API key</RouterLink>. One that can only call APIs is enough.</p>
        <p v-else class="setting-words">This playground has no login, so any program that reaches this server can run this flow.</p>
      </div>
      <p v-if="isChanged" class="setting-words">Requests run the last saved version, without your unsaved changes.</p>

      <p class="schedule-buttons">
        <button type="submit" class="btn-apply" :disabled="isBusy || refused !== '' || (isOn && !isEdited)"><AppIcon :name="isOn ? 'save' : 'api'" />{{ isOn ? 'Save the API' : 'Enable' }}</button>
        <button v-if="isOn" type="button" class="btn-reset" :disabled="isBusy" @click="set(false)"><AppIcon name="pause" />Disable</button>
        <button v-if="told && !isOn" type="button" class="btn-danger" :disabled="isBusy" @click="remove"><AppIcon name="remove" />Remove</button>
      </p>
    </fieldset>
  </form>
</template>
