<script setup lang="ts">
import type { Checked, Offered, Problem, Setting } from '@/domain/flow'
import SettingField from '@/pages/flow/components/SettingField.vue'
import type { Path } from '@/pages/flow/model/edit'

/**
 * A field for each input of a run.
 * @property values as they were given here, or as the server keeps them: a text, where a list is in JSON
 * @property offered what a value can name, as in `${today}`
 * @property title what a field is called, when the input is named around it. It can then be left empty
 */
const props = defineProps<{ inputs: Checked['inputs']; values: Record<string, unknown>; problems: Problem[]; offered?: Offered[]; title?: string }>()
const emit = defineEmits<{ set: [key: string, value: unknown] }>()

/** A list starts with the items of its default, to change some of them. */
function shown({ key, schema }: Checked['inputs'][number]) {
  const value = props.values[key]
  if (schema.type === 'boolean')
    return value === undefined ? undefined : String(value) === 'true'
  if (schema.type !== 'array')
    return value
  return typeof value === 'string' ? JSON.parse(value) : value ?? schema.default
}

/** A value in JSON is typed as it is sent: `"12"` isn't `12`. */
const fieldOf = (schema: Setting): Setting => schema.format !== 'json' ? schema
  : { ...schema, type: 'string', format: 'multiline', default: schema.default === undefined ? undefined : JSON.stringify(schema.default) }

function set(input: Checked['inputs'][number], [, index]: Path, value: unknown) {
  if (index === undefined)
    return emit('set', input.key, value)
  const list = [...shown(input) as unknown[]]
  list[Number(index)] = value
  emit('set', input.key, list)
}
</script>

<template>
  <SettingField
    v-for="input in inputs" :key="`${input.key} ${input.schema.type} ${input.schema.format}`" :path="[title ?? input.key]" :schema="fieldOf(input.schema)" :value="shown(input)"
    :is-required="title === undefined && input.schema.default === undefined" :problems="problems" :inputs="input.schema.format === 'json' ? undefined : offered" is-editable @set="(path, value) => set(input, path, value)"
  />
</template>
