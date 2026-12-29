<script setup lang="ts">
import { computed } from 'vue'
import WorkspaceBadge from '@/components/WorkspaceBadge.vue'
import { PICTOGRAMS } from '@/domain/pictograms'
import { lettersOf, pictogramOf } from '@/domain/workspace'

/** One or two letters, or a pictogram. */
const badge = defineModel<string>({ required: true })
defineProps<{ name: string }>()

const isPictogram = computed(() => pictogramOf(badge.value) !== undefined)

function write(event: Event) {
  const field = event.target as HTMLInputElement
  /* The field has the same value again if nothing else was typed: Vue wouldn't write it */
  field.value = badge.value = [...field.value.replace(/[^\p{L}\p{N}]/gu, '')].slice(0, 2).join('')
}
</script>

<template>
  <fieldset class="badge-picker">
    <legend>Badge</legend>
    <div class="badge-letters">
      <WorkspaceBadge :name="name" :badge="badge" />
      <label class="form-field">One or two letters <input type="text" autocomplete="off" spellcheck="false" :placeholder="lettersOf(name, '')" :value="isPictogram ? '' : badge" @input="write" /></label>
    </div>
    <p id="badge-or">Or a pictogram</p>
    <div class="badge-choices" role="radiogroup" aria-labelledby="badge-or">
      <label title="Letters"><input v-model="badge" type="radio" name="badge" :value="isPictogram ? '' : badge" :checked="!isPictogram" aria-label="None, only letters" /><span>{{ lettersOf(name, isPictogram ? '' : badge) }}</span></label>
      <label v-for="(path, one) in PICTOGRAMS" :key="one" :title="String(one)"><input v-model="badge" type="radio" name="badge" :value="one" :aria-label="String(one)" /><svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path :d="path" /></svg></label>
    </div>
  </fieldset>
</template>
