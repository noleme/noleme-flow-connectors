<script setup lang="ts">
import { computed } from 'vue'
import MarkdownText from '@/components/MarkdownText.vue'
import { choiceOf, type Setting } from '@/domain/flow'

/** What can be set, to read. */
const props = defineProps<{ schema: Setting }>()

const choice = computed(() => choiceOf(props.schema))
const isSecret = (setting: Setting) => 'secret' in (setting.properties ?? {})
function values(setting: Setting): string {
  if (setting.enum)
    return setting.enum.join(' | ')
  if (isSecret(setting))
    return 'name of a secret'
  const { by, options } = choiceOf(setting) ?? {}
  if (options)
    return `${by}: ${options.map(option => option.name).join(' | ')}`
  return setting.items ? `list of ${values(setting.items)}` : [setting.type ?? 'any'].flat().join(' | ')
}
const ofRequired = (name: string) => props.schema.required?.includes(name) ? '' : ', optional'
const told = (name: string, setting: Setting) => values(setting) + (setting.default === undefined ? ofRequired(name) : `, default: ${setting.default}`)
</script>

<template>
  <dl v-if="choice" class="setting-list">
    <template v-for="{ name, schema: one } in choice.options" :key="name">
      <dt>{{ name }}</dt>
      <dd>
        <MarkdownText v-if="one.description" :text="one.description" is-line />
        <SettingList :schema="one" />
      </dd>
    </template>
  </dl>
  <dl v-else-if="Object.keys(schema.properties ?? {}).length" class="setting-list">
    <template v-for="(setting, name) in schema.properties" :key="name">
      <dt>{{ name }}</dt>
      <dd>
        {{ told(String(name), setting) }}<template v-if="setting.description">. <MarkdownText :text="setting.description" is-line /></template>
        <SettingList v-if="!isSecret(setting)" :schema="setting" />
      </dd>
    </template>
  </dl>
</template>
