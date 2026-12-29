<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import ChoiceSwitch from '@/components/ChoiceSwitch.vue'
import CodeEditor from '@/components/CodeEditor.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import { toJson } from '@/pages/flow/model/formats'
import { errorText } from '@/services/api/client'
import { writeJava } from '@/services/api/flows'
import { useAsync } from '@/services/tools/useAsync'

/** The flow as a text, to give to someone or to keep elsewhere. */
const props = defineProps<{ flow: string; title: string; text: string; workspace: string }>()
defineEmits<{ close: [] }>()

const FORMATS = { yml: 'YAML', json: 'JSON', java: 'Java' }
const HELP = {
  yml: "To import it, open Flows and choose New flow. Shared connections and the flows used as steps aren't included.",
  json: "To import it, open Flows and choose New flow. JSON has no comments, so those of the YAML are left out. Shared connections and the flows used as steps aren't included.",
  java: 'To run it, add the connectors that it imports to your project. `main` opens the connections, with the secrets in variables such as `FLOW_SECRET_SHOP_PASSWORD`. Steps that only the playground has, such as charts, are comments. Variables such as `${now.date}` are arguments that `main` gives. The comments of the YAML are left out.',
}
const format = ref<keyof typeof FORMATS>('yml')
const { data: java, error, run: write } = useAsync(() => writeJava(props.workspace, props.flow, props.title, props.text))
const shown = computed(() => ({ yml: props.text, json: toJson(props.text), java: java.value?.text ?? null })[format.value])
const file = computed(() => ({
  /* Java wants the file of a class to have its name */
  name: `${format.value === 'java' ? java.value?.className : props.title.replace(/[^\p{L}\p{N}._-]+/gu, '-')}.${format.value}`,
  address: `data:text/plain;charset=utf-8,${encodeURIComponent(shown.value ?? '')}`,
}))
const told = ref('')

watch(format, () => {
  told.value = ''
  if (format.value === 'java' && !java.value)
    write()
})

async function copy() {
  try {
    await navigator.clipboard.writeText(shown.value!)
    told.value = 'Copied'
  }
  catch {
    told.value = "The browser doesn't let this page copy: select the text"
  }
}
</script>

<template>
  <AppDialog title="Share" :words="title" class="share" @close="$emit('close')">
    <div class="share-bar">
      <ChoiceSwitch v-model="format" label="Format" :choices="FORMATS" />
      <span role="status">{{ told }}</span>
      <template v-if="shown !== null">
        <button type="button" class="btn-reset" @click="copy"><AppIcon name="copy" />Copy</button>
        <a class="btn-reset" :href="file.address" :download="file.name"><AppIcon name="download" />Download</a>
      </template>
    </div>
    <CodeEditor v-if="shown !== null" :key="format" :model-value="shown" :problems="[]" :language="format === 'java' ? 'java' : 'yaml'" is-read-only />
    <p v-else-if="format === 'json'" class="form-error" role="alert">The YAML has an error, so it can't be converted to JSON. See the Debug tab.</p>
    <p v-else-if="error" class="form-error" role="alert">{{ errorText(error) }}</p>
    <div v-else-if="java" class="share-problems" role="alert">
      <p>This flow can't be written in Java:</p>
      <ul>
        <li v-for="problem in java.problems" :key="`${problem.step} ${problem.setting} ${problem.message}`"><strong v-if="problem.step">{{ problem.step }}</strong> <code v-if="problem.setting">{{ problem.setting }}</code> {{ problem.message }}</li>
      </ul>
    </div>
    <MarkdownText v-if="shown !== null" class="setting-words" :text="HELP[format]" />
  </AppDialog>
</template>
