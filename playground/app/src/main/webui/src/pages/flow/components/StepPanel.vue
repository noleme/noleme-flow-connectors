<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import KindIcon from '@/components/KindIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import NameField from '@/components/NameField.vue'
import type { Pace } from '@/domain/activation'
import type { FlowDefinition, InputPort, Offered, Problem, Reachable, Step, StepType } from '@/domain/flow'
import BranchFields from '@/pages/flow/components/BranchFields.vue'
import PaceButtons from '@/pages/flow/components/PaceButtons.vue'
import SettingField from '@/pages/flow/components/SettingField.vue'
import { around, offered, type Frame, type FrameSet } from '@/pages/flow/model/around'
import { changed, problemsOf, writtenAt } from '@/pages/flow/model/changes'
import { refs, stepOf, whyNotNamed, type Option, type Path, type Takes } from '@/pages/flow/model/edit'
import { FAMILY_NAMES, familyOf, shortType } from '@/domain/families'
import { comesAfter, fits, inputsOf, referencesOf } from '@/pages/flow/model/fits'
import type { Graph } from '@/pages/flow/model/graph'
import { pathOf, titleOf, toldOf } from '@/pages/flow/model/settings'

/**
 * @property runInputs what its settings can take: what a run is given, and the variables
 * @property name of a step, or of one inside a flow that is used as a step, such as `few/checked`
 * @property source for one inside: as it is in its flow
 */
const props = defineProps<{ name: string; source?: Step; pace?: Pace; definition: FlowDefinition; graph: Graph; types: Map<string, StepType>; frames: Frame[]; shown?: { id: string; isNew: boolean }; connections: Reachable[]; runInputs: Offered[]; problems: Problem[]; isEditable: boolean }>()
const emit = defineEmits<{
  rename: [to: string]
  link: [input: number, ref: string]
  set: [path: Path, value: unknown]
  setOption: [option: Option, value: unknown]
  setWith: [path: Path, value: unknown]
  frame: [event: MouseEvent]
  unframe: [id: string]
  setBranch: [branch: string, takes: Takes]
  renameBranch: [from: string, to: string]
  moveBranch: [branch: string, by: -1 | 1]
  remove: []
  pick: [inner: string]
  putBack: [inner: string]
  pace: [pace: Pace]
}>()

const written = computed(() => writtenAt(props.definition, props.name))
const step = computed(() => props.source ? changed(props.source, written.value) : written.value)
const path = computed(() => props.name.split('/'))
const user = computed(() => props.definition.steps?.[path.value[0]!]?.type)
/* What differs here is told with what it is in its flow */
const sourceOf = (value: unknown) => value === undefined || value === null ? 'nothing' : toldOf(value)
const isOwn = (key: string) => props.source !== undefined && Object.hasOwn(written.value.config ?? {}, key)
const isOption = (option: Option) => props.source !== undefined && Object.hasOwn(written.value, option)
const inside = computed(() => Object.keys(step.value.inside ?? {}))
const type = computed(() => props.types.get(step.value.type ?? ''))
const mine = computed(() => problemsOf(props.problems, props.name))
const own = computed(() => around(step.value, props.frames))
/* Where the failures of a step inside go is up to its flow */
const isMine = ({ output }: FrameSet) => props.isEditable && !(props.source && output)
/* In the order in which they are tried */
const branches = computed(() => own.value.flatMap(one => one.output ?? []).toReversed())
const taken = computed(() => Object.fromEntries([...branches.value, ...type.value?.outputs.map(output => output.name) ?? []].map(name => [name, true])))
const hasRoom = computed(() => offered(step.value, type.value, props.frames, props.source !== undefined).length > 0)
const isIn = (setting: string | null, frame: string) => setting === frame || setting?.startsWith(`${frame}.`) === true
/* Those of a setting are next to it, if there is one of that name */
const others = computed(() => mine.value.filter(({ setting }) => !setting
  || !(own.value.some(({ id, output }) => output && isIn(setting, id)) || Object.hasOwn(type.value?.settings.properties ?? {}, setting.split(/[.[]/)[0]!) || own.value.some(one => Object.keys(one.settings.properties ?? {}).some(name => setting.startsWith(pathOf(['with', one.id, name])))))))

const offeredTo = (input: InputPort) => referencesOf(props.definition, props.types).filter(output => fits(output, input) && !comesAfter(props.graph, stepOf(output.ref), props.name))
const inputs = computed(() => type.value?.inputs.map((input, index) => ({ ...input, ref: refs(step.value)[index] ?? '', offered: offeredTo(input) })) ?? [])

/* An input can't take another, nor a variable */
const offeredInputs = computed(() => type.value?.kind === 'input' ? [] : props.runInputs)

const connections = computed(() => props.connections.filter(connection => connection.type === type.value?.connection))
/* One inside has the connections of its flow, until it is given one from here */
const named = computed(() => written.value.connection ? String(written.value.connection) : '')
const ownConnection = computed(() => {
  if (props.source)
    return `as in its flow${props.source.connection ? `: ${props.source.connection}` : ''}`
  return connections.value.length === 1 ? `default: ${connections.value[0]!.name}` : connections.value.length ? 'Choose' : 'None available'
})

/* The one that was clicked in the graph, or that was just put there and has to be filled */
const cards = useTemplateRef<HTMLElement[]>('cards')
watch(() => props.shown, async shown => {
  await nextTick()
  const card = shown && cards.value?.find(one => one.dataset.frame === shown.id)
  card?.scrollIntoView({ block: 'nearest' })
  if (shown?.isNew)
    card?.querySelector<HTMLElement>('input, select')?.focus()
}, { immediate: true })

const refusal = ref('')
function rename(to: string) {
  refusal.value = to === props.name ? '' : whyNotNamed(to, props.definition.steps ?? {}, `There is already a step named ${to}`)
  if (!refusal.value && to !== props.name)
    emit('rename', to)
}
</script>

<template>
  <div class="step-panel" :class="`of-${familyOf(type?.kind)}`">
    <div class="step-panel-head">
      <h2>{{ step.type ?? 'No type' }}</h2>
      <span v-if="type"><KindIcon :kind="type.kind" />{{ FAMILY_NAMES[familyOf(type.kind)] }}</span>
      <PaceButtons v-if="pace" :step="name" :pace="pace" @pace="emit('pace', $event)" />
      <p v-if="type"><MarkdownText :text="type.description" is-line /></p>
      <p v-else>{{ step.type ? 'The application has no such type.' : 'Give it a type in the YAML.' }}</p>
    </div>

    <p v-if="source"><b>{{ path[1] }}</b>, a step inside <button type="button" class="btn-link-inline" @click="emit('pick', '')">{{ path[0] }}</button>. What you change is for this use only: {{ user }} stays as it is.</p>
    <div v-else class="setting" :class="{ wrong: refusal }">
      <label><span class="setting-title">name</span><NameField :disabled="!isEditable" :value="name" @change="rename" /></label>
      <p v-if="refusal" class="setting-wrong" role="alert">{{ refusal }}</p>
    </div>
    <p v-for="problem in others" :key="`${problem.setting} ${problem.message}`" class="setting-wrong">{{ problem.setting }} {{ problem.message }}</p>

    <div v-if="type?.connection" class="setting">
      <label>
        <span class="setting-title">connection <small>{{ type.connection }}</small></span>
        <select :value="named" :disabled="!isEditable" @change="emit('setOption', 'connection', ($event.target as HTMLSelectElement).value || undefined)">
          <option value="" :disabled="!source && connections.length !== 1">{{ ownConnection }}</option>
          <option v-if="named && !connections.some(one => one.name === named)" :value="named">{{ named }} (unknown)</option>
          <option v-for="one in connections" :key="one.name" :value="one.name">{{ one.name }}{{ { FLOW: ', of this flow', WORKSPACE: ', of this workspace', EVERYWHERE: '', PROVISIONED: '' }[one.scope] }}</option>
        </select>
      </label>
    </div>

    <template v-if="inputs.length && !source">
      <h3>Inputs</h3>
      <div v-for="(input, index) in inputs" :key="input.name" class="setting">
        <label>
          <span class="setting-title">{{ input.name }} <small>{{ shortType(input.type) }}</small></span>
          <select :value="input.ref" :disabled="!isEditable" @change="emit('link', index, ($event.target as HTMLSelectElement).value)">
            <option value="">Not linked</option>
            <option v-if="input.ref && !input.offered.some(output => output.ref === input.ref)" :value="input.ref">{{ input.ref }} (doesn't fit)</option>
            <option v-for="output in input.offered" :key="output.ref" :value="output.ref">{{ output.ref }}: {{ shortType(output.type) }}</option>
          </select>
        </label>
      </div>
    </template>

    <template v-if="type && (Object.keys(type.settings.properties ?? {}).length || type.options.includes('maxParallelism'))">
      <h3>Settings</h3>
      <template v-for="(setting, key) in type.settings.properties" :key="key">
        <SettingField
          :path="[String(key)]" :schema="setting" :value="step.config?.[key]" :is-required="!source && (type.settings.required?.includes(String(key)) ?? false)" :problems="mine" :is-editable="isEditable" :inputs="offeredInputs"
          @set="(path, value) => emit('set', path, value)"
        />
        <p v-if="isOwn(String(key))" class="setting-source">In its flow: {{ sourceOf(source!.config?.[key]) }} <button type="button" class="btn-link-inline" :disabled="!isEditable" :aria-label="`Reset ${titleOf(String(key))}`" @click="emit('set', [String(key)], undefined)">Reset</button></p>
      </template>
      <SettingField
        v-if="type.options.includes('maxParallelism')" :path="['maxParallelism']" :schema="{ type: 'integer', minimum: 1, default: 1, description: 'How many items at once' }" :value="step.maxParallelism"
        :is-required="false" :problems="[]" :is-editable="isEditable" @set="(_, value) => emit('setOption', 'maxParallelism', value)"
      />
      <p v-if="isOption('maxParallelism')" class="setting-source">In its flow: {{ source!.maxParallelism ?? 1 }} <button type="button" class="btn-link-inline" :disabled="!isEditable" aria-label="Reset max parallelism" @click="emit('setOption', 'maxParallelism', undefined)">Reset</button></p>
    </template>

    <template v-if="own.length || hasRoom">
      <h3 v-if="own.length">Wrapped in</h3>
      <div v-for="one in own" :key="one.output ? `branch ${branches.indexOf(one.output)}` : one.id" ref="cards" class="setting" :data-frame="one.id">
        <fieldset :class="{ shown: shown?.id === one.id }">
          <legend><ModuleIcon :path="one.pictogram" />{{ one.name }}</legend>
          <p class="setting-words"><MarkdownText :text="one.description" is-line /></p>
          <SettingField
            v-for="(setting, key) in one.settings.properties" :key="key" :path="['with', one.id, String(key)]" :schema="setting" :value="one.set[key]"
            :is-required="one.settings.required?.includes(String(key)) ?? false" :problems="mine" :is-editable="isEditable" :inputs="offeredInputs" @set="(path, value) => emit('setWith', path.slice(1), value)"
          />
          <BranchFields
            v-if="one.output" :name="one.output" :takes="one.set" :all="branches" :taken="taken" :offered="one.input ? offeredTo(inputsOf(undefined, [one])[0]!) : []" :problems="mine" :is-editable="isMine(one)"
            @rename="emit('renameBranch', one.output, $event)" @set="emit('setBranch', one.output, $event)" @move="emit('moveBranch', one.output, $event)"
          />
          <button type="button" class="btn-small" :disabled="!isMine(one)" :aria-label="`Remove ${one.output ?? one.name}`" @click="emit('unframe', one.id)"><AppIcon name="remove" />Remove</button>
        </fieldset>
      </div>
      <button v-if="hasRoom" type="button" class="btn-small" :disabled="!isEditable" title="For example, retry it or continue when it fails" @click="emit('frame', $event)"><AppIcon name="add" />Wrap it</button>
    </template>

    <template v-if="!source && inside.length">
      <h3>Changed inside</h3>
      <p v-for="one in inside" :key="one"><button type="button" class="btn-link-inline" @click="emit('pick', one)">{{ one }}</button> <button type="button" class="btn-small" :disabled="!isEditable" :aria-label="`Reset ${one}`" @click="emit('putBack', one)"><AppIcon name="back" />Reset</button></p>
    </template>

    <button v-if="!source" type="button" class="btn-danger" :disabled="!isEditable" @click="emit('remove')"><AppIcon name="remove" />Remove this step</button>
    <button v-else type="button" class="btn-small" :disabled="!isEditable || !Object.keys(written).length" @click="emit('putBack', path[1]!)"><AppIcon name="back" />Reset all changes</button>
  </div>
</template>
