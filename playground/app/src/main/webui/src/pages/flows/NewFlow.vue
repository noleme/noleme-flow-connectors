<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import ChoiceSwitch from '@/components/ChoiceSwitch.vue'
import { ofJson } from '@/pages/flow/model/formats'
import { openNew } from '@/services/tools/openNew'
import { useAttempt } from '@/services/tools/useAttempt'
import { nameOf } from '@/services/tools/workspace'

/** Starts a flow: from almost nothing, or from a text that someone has. */
const props = defineProps<{ workspace: string }>()
defineEmits<{ close: [] }>()

const FIRST_TEXT = `description: What it does

steps:
  hello:
    type: flow.text
    config: { text: Hello }

  result:
    type: flow.collect
    in: hello
    config: { name: greeting }
`
const SOURCES = { empty: 'New', yaml: 'From YAML', json: 'From JSON' }

const router = useRouter()
const source = ref<keyof typeof SOURCES>('empty')
const text = ref('')
const title = ref('')
const { refused, isBusy, attempt } = useAttempt()

async function read(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (!file)
    return
  text.value = await file.text()
  title.value = file.name.replace(/\.[^.]*$/, '')
  source.value = /\.json$/i.test(file.name) ? 'json' : 'yaml'
}

const open = () => attempt(async () => {
  if (source.value === 'empty')
    await openNew(router, props.workspace, FIRST_TEXT, '', true)
  else
    await openNew(router, props.workspace, source.value === 'json' ? ofJson(text.value) : text.value, title.value, false)
})
</script>

<template>
  <AppDialog title="New flow" :words="`in ${nameOf(workspace)}`" @close="$emit('close')">
    <form class="dialog-form" @submit.prevent="open">
      <ChoiceSwitch v-model="source" label="Start from" :choices="SOURCES" />
      <p v-if="source === 'empty'" class="setting-words">You start with a small example of two steps. For something more complete, start from a blueprint.</p>
      <template v-else>
        <label class="form-field">{{ source === 'yaml' ? 'YAML' : 'JSON' }} <textarea v-model="text" class="flow-text" rows="14" spellcheck="false" autocomplete="off" /></label>
        <label class="form-field">Or choose a file <input type="file" accept=".yml,.yaml,.json" @change="read" /></label>
      </template>
      <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
      <div class="dialog-end">
        <p class="setting-words">You name the flow when you save it.</p>
        <button type="submit" class="btn-apply" autofocus :disabled="isBusy || (source !== 'empty' && !text.trim())"><AppIcon name="add" />Create</button>
      </div>
    </form>
  </AppDialog>
</template>
