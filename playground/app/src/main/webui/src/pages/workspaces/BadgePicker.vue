<script setup lang="ts">
import { computed } from 'vue'
import WorkspaceBadge from '@/components/WorkspaceBadge.vue'
import { PICTOGRAM_THEMES } from '@/domain/pictograms'
import { BADGE_COLORS, lettersOf, partsOf, pictogramOf } from '@/domain/workspace'

/** One or two letters, or a pictogram, and a color. */
const badge = defineModel<string>({ required: true })
defineProps<{ name: string }>()

const change = (told: string, color: string) => { badge.value = color ? `${told}:${color}` : told }
const told = computed({ get: () => partsOf(badge.value).told, set: one => change(one, color.value) })
const color = computed({ get: () => partsOf(badge.value).color, set: one => change(told.value, one) })
const isPictogram = computed(() => pictogramOf(badge.value) !== undefined)

function write(event: Event) {
  const field = event.target as HTMLInputElement
  /* The field has the same value again if nothing else was typed: Vue wouldn't write it */
  field.value = told.value = [...field.value.replace(/[^\p{L}\p{N}]/gu, '')].slice(0, 2).join('')
}
</script>

<template>
  <fieldset class="badge-picker">
    <legend>Badge</legend>
    <p id="badge-color">Color</p>
    <div class="badge-colors" role="radiogroup" aria-labelledby="badge-color">
      <label title="that of the theme"><input v-model="color" type="radio" name="badge-color" value="" aria-label="that of the theme" /><span /></label>
      <label v-for="(shade, one) in BADGE_COLORS" :key="one" :title="String(one)"><input v-model="color" type="radio" name="badge-color" :value="one" :aria-label="String(one)" /><span :style="{ background: shade }" /></label>
    </div>
    <div class="badge-letters">
      <WorkspaceBadge :name="name" :badge="badge" />
      <label class="form-field">One or two letters <input type="text" autocomplete="off" spellcheck="false" :placeholder="lettersOf(name, '')" :value="isPictogram ? '' : told" @input="write" /></label>
    </div>
    <p id="badge-or">Or a pictogram</p>
    <div class="badge-choices" role="radiogroup" aria-labelledby="badge-or">
      <label title="Letters"><input v-model="told" type="radio" name="badge" :value="isPictogram ? '' : told" :checked="!isPictogram" aria-label="None, only letters" /><span>{{ lettersOf(name, isPictogram ? '' : badge) }}</span></label>
      <template v-for="(pictograms, theme) in PICTOGRAM_THEMES" :key="theme">
        <p>{{ theme }}</p>
        <label v-for="(path, one) in pictograms" :key="one" :title="String(one)"><input v-model="told" type="radio" name="badge" :value="one" :aria-label="String(one)" /><svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path :d="path" /></svg></label>
      </template>
    </div>
  </fieldset>
</template>
