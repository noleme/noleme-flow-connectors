<script setup lang="ts">
import { computed, ref, useTemplateRef } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import { choiceOf, type Offered, type Problem, type Setting } from '@/domain/flow'
import type { Path } from '@/pages/flow/model/edit'
import { blank, isInput, pathOf, takes, titleOf, toldOf, typed } from '@/pages/flow/model/settings'
import { isRecord } from '@/services/tools/isRecord'

/**
 * One setting, whatever its shape: a list and a record have others in them, and one of several records has those of the chosen one.
 * @property inputs those of the run and the variables, that it can take. None if it can't
 */
const props = defineProps<{ path: Path; schema: Setting; value: unknown; isRequired: boolean; problems: Problem[]; isEditable: boolean; inputs?: Offered[] }>()
const emit = defineEmits<{ set: [path: Path, value: unknown] }>()

const set = (value: unknown) => emit('set', props.path, value)
const key = computed(() => props.path.at(-1)!)
const title = computed(() => typeof key.value === 'number' ? '' : titleOf(key.value))
const label = computed(() => title.value || `${titleOf(String(props.path.at(-2)))} ${Number(key.value) + 1}`)
const wrong = computed(() => props.problems.filter(problem => problem.setting === pathOf(props.path)).map(problem => problem.message))

const isLeftOut = computed(() => props.value === undefined || props.value === null)
const byDefault = computed(() => props.schema.default === undefined ? '' : `default: ${toldOf(props.schema.default)}`)
const example = computed(() => props.schema.examples?.[0] ?? (props.schema.format === 'duration' ? 'PT1M30S' : undefined))
const hint = computed(() => byDefault.value || (example.value !== undefined ? `e.g. ${toldOf(example.value)}` : props.isRequired ? '' : 'optional'))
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
const text = computed(() => isLeftOut.value ? '' : typeof props.value === 'object' ? JSON.stringify(props.value) : String(props.value))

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

const pick = (item: string, isPicked: boolean) => set(props.schema.items!.enum!.filter(one => one === item ? isPicked : list.value.includes(one)))
const control = computed(() => ({ 'disabled': !props.isEditable, 'aria-label': label.value, 'aria-invalid': wrong.value.length > 0 }))
</script>

<template>
  <div class="setting" :class="{ wrong: wrong.length, offered: offered.length && isEditable }">
    <div v-if="isTaken">
      <span v-if="title" class="setting-title">{{ title }}</span>
      <p class="setting-taken"><code>{{ value }}</code> <button type="button" class="btn-small" :disabled="!isEditable" :aria-label="`Remove ${value} from ${label}`" @click="set(typeof key === 'number' ? blank(schema) : undefined)"><AppIcon name="remove" />Remove</button></p>
    </div>

    <label v-else-if="schema.type === 'boolean'" class="setting-check">
      <input type="checkbox" v-bind="control" :checked="(value ?? schema.default) === true" @change="set(($event.target as HTMLInputElement).checked)" /> {{ title }}
    </label>

    <fieldset v-else-if="schema.type === 'array' && schema.items?.enum">
      <legend>{{ title }}</legend>
      <label v-for="item in schema.items.enum" :key="item" class="setting-check">
        <input type="checkbox" :disabled="!isEditable" :checked="list.includes(item)" @change="pick(item, ($event.target as HTMLInputElement).checked)" /> {{ item }}
      </label>
    </fieldset>

    <fieldset v-else-if="schema.type === 'array'">
      <legend>{{ title }} <small v-if="isLeftOut">{{ byDefault || (example === undefined ? '' : hint) }}</small></legend>
      <div v-for="(item, index) in list" :key="index" class="setting-item">
        <SettingField :path="[...path, index]" :schema="schema.items!" :value="item" is-required :problems="problems" :is-editable="isEditable" :inputs="inputs" @set="(...change) => emit('set', ...change)" />
        <button type="button" class="btn-small" :disabled="!isEditable" :aria-label="`Remove ${titleOf(String(key))} ${index + 1}`" @click="set(list.filter((_, other) => other !== index))"><AppIcon name="remove" />Remove</button>
      </div>
      <button type="button" class="btn-small" :disabled="!isEditable" @click="set([...list, blank(schema.items!)])"><AppIcon name="add" />Add one</button>
    </fieldset>

    <fieldset v-else-if="schema.type === 'object' && schema.properties">
      <legend>{{ title }} <small v-if="!isRequired">optional</small></legend>
      <SettingField
        v-for="(inner, name) in schema.properties" :key="name" :path="[...path, name]" :schema="inner" :value="record[name]"
        :is-required="schema.required?.includes(String(name)) ?? false" :problems="problems" :is-editable="isEditable" :inputs="inputs" @set="(...change) => emit('set', ...change)"
      />
    </fieldset>

    <fieldset v-else-if="choice">
      <legend>{{ title }} <small v-if="!isRequired">optional</small></legend>
      <SettingField
        :path="[...path, choice.by]" :schema="{ type: 'string', enum: choice.options.map(option => option.name), description: chosen?.description }" :value="record[choice.by]"
        :is-required="isRequired" :problems="problems" :is-editable="isEditable" @set="(_, name) => choose(name)"
      />
      <SettingField
        v-for="(inner, name) in chosen?.properties" :key="name" :path="[...path, name]" :schema="inner" :value="record[name]"
        :is-required="chosen?.required?.includes(String(name)) ?? false" :problems="problems" :is-editable="isEditable" :inputs="inputs" @set="(...change) => emit('set', ...change)"
      />
    </fieldset>

    <!-- shortcut: names that the type doesn't know are written in the YAML, until a type of the application has some -->
    <p v-else-if="schema.type === 'object'" class="setting-words">{{ title }}: write it in the YAML</p>

    <label v-else>
      <!-- A field for a date shows its own format, and never a placeholder -->
      <span v-if="title" class="setting-title">{{ title }} <small v-if="schema.format === 'date' && isLeftOut">{{ hint }}</small></span>
      <select v-if="schema.enum" v-bind="control" :value="text" @change="set(($event.target as HTMLSelectElement).value || undefined)">
        <option value="" :disabled="isRequired">{{ byDefault || (isRequired ? 'Choose' : 'Not set') }}</option>
        <option v-if="text && !schema.enum.includes(text)" :value="text">{{ text }}</option>
        <option v-for="item in schema.enum" :key="item" :value="item">{{ item }}</option>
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
    <p v-if="schema.description || limits" class="setting-words"><MarkdownText v-if="schema.description" :text="schema.description" is-line /><template v-if="limits">{{ schema.description ? '. ' : '' }}{{ limits }}</template></p>
  </div>
</template>
