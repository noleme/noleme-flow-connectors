<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import { choiceOf, isSecret, type Offered, type Problem, type Setting } from '@/domain/flow'
import type { Path } from '@/pages/flow/model/edit'
import { blank, gistOf, isInput, pathOf, shortOf, takes, titleOf, toldOf, typed } from '@/pages/flow/model/settings'
import { isRecord } from '@/services/tools/isRecord'

/**
 * One setting, whatever its shape: a list and a record have others in them, and one of several records has those of the chosen one.
 * A record that can be left out, or that is in a list, is folded.
 * @property inputs those of the run and the variables, that it can take. None if it can't
 */
const props = defineProps<{ path: Path; schema: Setting; value: unknown; isRequired: boolean; problems: Problem[]; isEditable: boolean; inputs?: Offered[] }>()
const emit = defineEmits<{ set: [path: Path, value: unknown] }>()

/* It's in a record of its own, which is shown as a single field */
const isName = computed(() => isSecret(props.schema))
const own = computed(() => isName.value ? [...props.path, 'secret'] : props.path)
const set = (value: unknown) => emit('set', own.value, value)
const key = computed(() => props.path.at(-1)!)
const title = computed(() => typeof key.value === 'number' ? '' : titleOf(key.value))
const label = computed(() => title.value || `${titleOf(String(props.path.at(-2)))} ${Number(key.value) + 1}`)
const wrong = computed(() => props.problems.filter(({ setting }) => setting === pathOf(props.path) || setting === pathOf(own.value)).map(problem => problem.message))

const isLeftOut = computed(() => props.value === undefined || props.value === null)
const isDuration = computed(() => props.schema.format === 'duration')
const isSwitch = computed(() => props.schema.type === 'boolean')
const told = (value: unknown) => isDuration.value ? shortOf(value) : toldOf(value)
const byDefault = computed(() => props.schema.default === undefined ? '' : `default: ${told(props.schema.default)}`)
const example = computed(() => props.schema.examples?.[0] ?? (isDuration.value ? 'PT1M30S' : undefined))
const hint = computed(() => {
  if (isName.value)
    return props.isRequired ? 'name of a secret' : 'name of a secret, optional'
  return byDefault.value || (example.value !== undefined ? `e.g. ${told(example.value)}` : props.isRequired ? '' : 'optional')
})
const limits = computed(() => {
  const { minimum, maximum } = props.schema
  if (minimum === undefined && maximum === undefined)
    return ''
  return minimum === undefined ? `${maximum} or less` : maximum === undefined ? `${minimum} or more` : `${minimum} to ${maximum}`
})

const list = computed(() => Array.isArray(props.value) ? props.value as unknown[] : [])
const record = computed(() => isRecord(props.value) ? props.value : {})
const choice = computed(() => choiceOf(props.schema))
const chosen = computed(() => choice.value?.options.find(option => option.name === record.value[choice.value!.by])?.schema)
const text = computed(() => {
  const value = isName.value ? record.value.secret : isSwitch.value ? props.value ?? props.schema.default : props.value
  return value === undefined || value === null ? '' : told(value)
})
const names = computed(() => isSwitch.value ? ['true', 'false'] : props.schema.enum)

/* The record whose settings are shown */
const inner = computed(() => choice.value ? chosen.value : props.schema)
const isGroup = computed(() => !isName.value && (props.schema.properties !== undefined || choice.value !== null))
const isFolded = computed(() => isGroup.value && (!props.isRequired || typeof key.value === 'number'))
const isWrongInside = computed(() => props.problems.some(({ setting }) => ['.', '['].some(next => setting?.startsWith(pathOf(props.path) + next))))
/* Only at first: then, it's up to who reads it */
const startsOpen = isWrongInside.value

/* What is in the field while someone types: "1." is read as 1, and would lose its dot */
const typing = ref<string | null>(null)
/* It doesn't turn into another field under the cursor */
const isLong = props.schema.format === 'multiline' || text.value.length > 34 || text.value.includes('\n')

function type(event: Event) {
  typing.value = (event.target as HTMLInputElement).value
  set(typed(props.schema, typing.value, props.isRequired))
}

const offered = computed(() => props.inputs?.filter(input => takes(props.schema, input.schema)) ?? [])
const groups = computed(() => [{ name: 'Inputs', items: offered.value.filter(one => !one.isVariable) }, { name: 'Variables', items: offered.value.filter(one => one.isVariable) }].filter(group => group.items.length))
/* A text can have more around the input: it stays a field */
const isTaken = computed(() => isInput(props.value) && (props.schema.type !== 'string' || props.schema.enum !== undefined || props.schema.format === 'date'))
const field = useTemplateRef<HTMLInputElement | HTMLTextAreaElement>('field')

/** It goes where the cursor is in a text, and replaces any other value. */
function take(event: Event) {
  const list = event.target as HTMLSelectElement
  const input = `\${${list.value}}`
  list.value = ''
  if (props.schema.type !== 'string' || props.schema.format === 'date' || !field.value)
    return set(input)
  const { value, selectionStart, selectionEnd } = field.value
  typing.value = null
  set(value.slice(0, selectionStart ?? value.length) + input + value.slice(selectionEnd ?? value.length))
}

/** What was filled stays, if the other one has it too. */
function choose(name: unknown) {
  const { by, options } = choice.value!
  const schema = options.find(option => option.name === name)?.schema
  if (!schema)
    return set(undefined)
  const kept = Object.entries(record.value).filter(([key]) => Object.hasOwn(schema.properties ?? {}, key))
  set({ [by]: name, ...blank(schema) as object, ...Object.fromEntries(kept) })
}

const root = useTemplateRef<HTMLElement>('root')

/** The one that was just added is there to be filled. */
async function add() {
  set([...list.value, blank(props.schema.items!)])
  await nextTick()
  const added = [...root.value?.querySelectorAll(':scope > fieldset > .setting-item') ?? []].at(-1)
  added?.querySelector('details')?.setAttribute('open', '')
  added?.querySelector<HTMLElement>('input, select, textarea')?.focus()
}

const pickName = (name: string) => set(name === '' ? undefined : isSwitch.value ? name === 'true' : name)
const pick = (item: string, isPicked: boolean) => set(props.schema.items!.enum!.filter(one => one === item ? isPicked : list.value.includes(one)))
const control = computed(() => ({ 'disabled': !props.isEditable, 'aria-label': label.value, 'aria-invalid': wrong.value.length > 0 }))
</script>

<template>
  <div ref="root" class="setting" :class="{ wrong: wrong.length, offered: offered.length && isEditable }">
    <div v-if="isTaken">
      <span v-if="title" class="setting-title">{{ title }}</span>
      <p class="setting-taken"><code>{{ value }}</code> <button type="button" class="btn-small" :disabled="!isEditable" :aria-label="`Remove ${value} from ${label}`" @click="set(typeof key === 'number' ? blank(schema) : undefined)"><AppIcon name="remove" />Remove</button></p>
    </div>

    <fieldset v-else-if="schema.type === 'array' && schema.items?.enum">
      <legend>{{ title }}</legend>
      <p v-if="schema.description" class="setting-words"><MarkdownText :text="schema.description" is-line /></p>
      <div class="setting-picks">
        <label v-for="item in schema.items.enum" :key="item" class="setting-check">
          <input type="checkbox" :disabled="!isEditable" :checked="list.includes(item)" @change="pick(item, ($event.target as HTMLInputElement).checked)" /> {{ item }}
        </label>
      </div>
    </fieldset>

    <fieldset v-else-if="schema.type === 'array'">
      <legend>{{ title }} <small v-if="isLeftOut">{{ byDefault || (example === undefined ? '' : hint) }}</small></legend>
      <p v-if="schema.description" class="setting-words"><MarkdownText :text="schema.description" is-line /></p>
      <div v-for="(item, index) in list" :key="index" class="setting-item">
        <SettingField :path="[...path, index]" :schema="schema.items!" :value="item" is-required :problems="problems" :is-editable="isEditable" :inputs="inputs" @set="(...change) => emit('set', ...change)" />
        <button type="button" class="btn-small" :disabled="!isEditable" title="Remove" :aria-label="`Remove ${titleOf(String(key))} ${index + 1}`" @click="set(list.filter((_, other) => other !== index))"><AppIcon name="remove" /></button>
      </div>
      <button type="button" class="btn-small" :disabled="!isEditable" @click="add"><AppIcon name="add" />Add one</button>
    </fieldset>

    <component :is="isFolded ? 'details' : 'fieldset'" v-else-if="isGroup" :open="isFolded ? startsOpen : undefined" :class="{ set: !isLeftOut, wrong: isWrongInside }">
      <summary v-if="isFolded"><span class="setting-title">{{ title || Number(key) + 1 }}</span> <small><template v-if="!isLeftOut">{{ gistOf(value) }}</template><MarkdownText v-else-if="schema.description" :text="schema.description" is-line /><template v-else>optional</template></small></summary>
      <legend v-else>{{ title }}</legend>
      <p v-if="schema.description" class="setting-words"><MarkdownText :text="schema.description" is-line /></p>
      <SettingField
        v-if="choice" :path="[...path, choice.by]" :schema="{ type: 'string', enum: choice.options.map(option => option.name), description: chosen?.description }" :value="record[choice.by]"
        :is-required="isRequired" :problems="problems" :is-editable="isEditable" @set="(_, name) => choose(name)"
      />
      <SettingField
        v-for="(one, name) in inner?.properties" :key="name" :path="[...path, name]" :schema="one" :value="record[name]"
        :is-required="inner?.required?.includes(String(name)) ?? false" :problems="problems" :is-editable="isEditable" :inputs="inputs" @set="(...change) => emit('set', ...change)"
      />
      <button v-if="!isRequired && !isLeftOut" type="button" class="btn-small" :disabled="!isEditable" :aria-label="`Clear ${label}`" @click="set(undefined)"><AppIcon name="remove" />Clear</button>
    </component>

    <!-- shortcut: names that the type doesn't know are written in the YAML, until a type of the application has some -->
    <p v-else-if="schema.type === 'object' && !isName" class="setting-words">{{ title }}: write it in the YAML</p>

    <label v-else>
      <!-- A field for a date shows its own format, and never a placeholder -->
      <span v-if="title" class="setting-title">{{ title }}<AppIcon v-if="isName" name="lock" /> <small v-if="schema.format === 'date' && isLeftOut">{{ hint }}</small></span>
      <select v-if="names" v-bind="control" :value="text" @change="pickName(($event.target as HTMLSelectElement).value)">
        <!-- A switch that has a default is always one or the other -->
        <option v-if="!isSwitch || schema.default === undefined" value="" :disabled="isRequired">{{ byDefault || (isRequired ? 'Choose' : 'Not set') }}</option>
        <option v-if="text && !names.includes(text)" :value="text">{{ text }}</option>
        <option v-for="item in names" :key="item" :value="item">{{ item }}{{ isSwitch && item === String(schema.default) ? ' (default)' : '' }}</option>
      </select>
      <textarea v-else-if="isLong" ref="field" v-bind="control" rows="5" spellcheck="false" :placeholder="hint" :value="typing ?? text" @input="type" @blur="typing = null" />
      <input
        v-else ref="field" v-bind="control" :type="schema.format === 'date' ? 'date' : 'text'" :inputmode="schema.type === 'integer' || schema.type === 'number' ? 'decimal' : 'text'"
        autocomplete="off" spellcheck="false" :placeholder="hint" :value="typing ?? text" @input="type" @blur="typing = null"
      />
    </label>

    <select v-if="offered.length && isEditable" class="setting-inputs" :aria-label="`Use an input or a variable in ${label}`" title="Use an input or a variable" @change="take">
      <option value="">${ }</option>
      <optgroup v-for="group in groups" :key="group.name" :label="group.name">
        <option v-for="one in group.items" :key="one.key" :value="one.key">{{ one.key }}</option>
      </optgroup>
    </select>

    <p v-for="message in wrong" :key="message" class="setting-wrong">{{ message }}</p>
    <p v-if="(schema.description || limits) && (isTaken || schema.type !== 'array' && !isGroup)" class="setting-words"><MarkdownText v-if="schema.description" :text="schema.description" is-line /><template v-if="limits">{{ schema.description ? '. ' : '' }}{{ limits }}</template></p>
  </div>
</template>
