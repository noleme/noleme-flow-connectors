<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import NameField from '@/components/NameField.vue'
import type { Problem } from '@/domain/flow'
import { shortType } from '@/domain/families'
import SettingField from '@/pages/flow/components/SettingField.vue'
import { decidedOn, frameOf } from '@/pages/flow/model/around'
import { whyNotNamed, type Takes } from '@/pages/flow/model/edit'
import type { Reference } from '@/pages/flow/model/fits'

/**
 * One output of the failures of a step: its name, and which ones go there.
 * @property all the names of those of the step, the first that is tried first
 * @property taken the names that it can't have
 * @property offered what can decide, if another step does
 */
const props = defineProps<{ name: string; takes: Takes; all: string[]; taken: Record<string, unknown>; offered: Reference[]; problems: Problem[]; isEditable: boolean }>()
const emit = defineEmits<{ rename: [to: string]; set: [takes: Takes]; move: [by: -1 | 1] }>()

const kind = computed(() => decidedOn(props.takes) ?? 'all')
const path = computed(() => frameOf(props.name))
const problemsAt = (setting: string) => props.problems.filter(problem => problem.setting === setting)
const decider = computed(() => String(props.takes.if ?? ''))

const choose = (one: string) => emit('set', one === 'all' ? {} : { [one]: '' })

const refusal = ref('')
watch(() => props.name, () => { refusal.value = '' })
function rename(to: string) {
  refusal.value = to === props.name ? '' : whyNotNamed(to, props.taken, `The step already gives ${to}`)
  if (!refusal.value && to !== props.name)
    emit('rename', to)
}
</script>

<template>
  <div class="setting" :class="{ wrong: refusal || problemsAt(path).length }">
    <label><span class="setting-title">name</span><NameField :disabled="!isEditable" :value="name" @change="rename" /></label>
    <p v-if="refusal" class="setting-wrong" role="alert">{{ refusal }}</p>
    <p v-for="problem in problemsAt(path)" :key="problem.message" class="setting-wrong">{{ problem.message }}</p>
  </div>
  <div class="setting">
    <label>
      <span class="setting-title">which failures</span>
      <select :value="kind" :disabled="!isEditable" @change="choose(($event.target as HTMLSelectElement).value)">
        <option value="all">All of them</option>
        <option value="type">With a given type</option>
        <option value="matching">With a given message</option>
        <option value="if">Chosen by another step</option>
      </select>
    </label>
  </div>
  <SettingField
    v-if="kind === 'type'" :path="['onError', name, 'type']" :schema="{ type: 'string', description: 'A failure goes here if its exception is of this type or of a subtype. One that caused it counts too', examples: ['ConnectException'] }" :value="takes.type"
    is-required :problems="problems" :is-editable="isEditable" @set="(_, value) => emit('set', { type: String(value) })"
  />
  <SettingField
    v-else-if="kind === 'matching'" :path="['onError', name, 'matching']" :schema="{ type: 'string', description: 'A failure goes here if its `error` contains this text. It can also be a regular expression', examples: ['returned 404'] }" :value="takes.matching"
    is-required :problems="problems" :is-editable="isEditable" @set="(_, value) => emit('set', { matching: String(value) })"
  />
  <div v-else-if="kind === 'if'" class="setting" :class="{ wrong: problemsAt(`${path}.if`).length }">
    <label>
      <span class="setting-title">step <small>Boolean</small></span>
      <select :value="decider" :disabled="!isEditable" @change="emit('set', { if: ($event.target as HTMLSelectElement).value })">
        <option value="">Not linked</option>
        <option v-if="decider && !offered.some(output => output.ref === decider)" :value="decider">{{ decider }} (doesn't fit)</option>
        <option v-for="output in offered" :key="output.ref" :value="output.ref">{{ output.ref }}: {{ shortType(output.type) }}</option>
      </select>
    </label>
    <p class="setting-words">A failure goes here if this step gives <code>true</code> for the same value.</p>
    <p v-for="problem in problemsAt(`${path}.if`)" :key="problem.message" class="setting-wrong">{{ problem.message }}</p>
  </div>
  <p v-if="all.length > 1" class="branch-order">
    <span class="setting-words">Tried {{ all.indexOf(name) + 1 }} of {{ all.length }}</span>
    <button type="button" class="btn-small" :disabled="!isEditable || all[0] === name" :aria-label="`Try ${name} sooner`" @click="emit('move', -1)"><AppIcon name="less" />Sooner</button>
    <button type="button" class="btn-small" :disabled="!isEditable || all.at(-1) === name" :aria-label="`Try ${name} later`" @click="emit('move', 1)"><AppIcon name="more" />Later</button>
  </p>
</template>
