<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import type { Version } from '@/domain/flow'
import { diffOf } from '@/pages/flow/model/diff'
import { errorText } from '@/services/api/client'
import { getVersion, listVersions } from '@/services/api/flows'
import { dateText } from '@/services/format/time'

/** What changed between two versions of a flow, or since one of them. */
const props = defineProps<{ flow: string; text: string }>()
const emit = defineEmits<{ restore: [yaml: string] }>()

/** Stands for the text that is being edited. */
const EDITED = 0
const versions = shallowRef<Version[]>([])
const texts = shallowRef(new Map<number, string>())
const from = ref(EDITED)
const to = ref(EDITED)
const error = ref('')

const textOf = (version: number) => version === EDITED ? props.text : texts.value.get(version)
const nameOf = ({ version, savedAt }: Version) => `version ${version}, ${dateText(savedAt)}`
const lines = computed(() => {
  const [before, after] = [textOf(from.value), textOf(to.value)]
  return before === undefined || after === undefined ? null : diffOf(before, after)
})

watch([from, to], async wanted => {
  try {
    for (const version of wanted.filter(one => textOf(one) === undefined)) {
      const { yaml } = await getVersion(props.flow, version)
      texts.value = new Map(texts.value).set(version, yaml)
    }
  }
  catch (caught) {
    error.value = errorText(caught)
  }
})
onMounted(async () => {
  try {
    versions.value = await listVersions(props.flow)
    /* What isn't saved yet, or what the last save changed */
    from.value = versions.value[0]?.version ?? EDITED
    texts.value = new Map([[from.value, (await getVersion(props.flow, from.value)).yaml]])
    if (textOf(from.value) === props.text && versions.value[1])
      from.value = versions.value[1].version
  }
  catch (caught) {
    error.value = errorText(caught)
  }
})
</script>

<template>
  <div class="versions">
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <div class="versions-bar">
      <label>From <select v-model="from"><option v-for="one in versions" :key="one.version" :value="one.version">{{ nameOf(one) }}</option></select></label>
      <label>to <select v-model="to"><option :value="EDITED">the current text</option><option v-for="one in versions" :key="one.version" :value="one.version">{{ nameOf(one) }}</option></select></label>
      <button type="button" class="btn-small" :disabled="textOf(from) === undefined || textOf(from) === text" @click="emit('restore', textOf(from)!)"><AppIcon name="back" />Restore version {{ from }}</button>
    </div>
    <p v-if="lines && textOf(from) === textOf(to)" class="panel-empty">Nothing changed between them.</p>
    <div v-else-if="lines" class="diff" tabindex="0">
      <div v-for="(line, index) in lines" :key="index" :class="`is-${line.kind}`">{{ { same: '  ', added: '+ ', removed: '- ', far: '  ' }[line.kind] }}{{ line.text }}</div>
    </div>
  </div>
</template>
