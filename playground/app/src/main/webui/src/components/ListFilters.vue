<script setup lang="ts">
import { onBeforeUnmount } from 'vue'
import AppIcon from '@/components/AppIcon.vue'

/** The fields that filter a list: a search in the names, then a choice for each of the others. The first choice is everything. */
defineProps<{ search?: { label: string; value: string }; choices: { key: string; label: string; value: string; options: Record<string, string> | [string, string][] }[]; isAny: boolean }>()
const emit = defineEmits<{ search: [value: string]; choose: [key: string, value: string]; clear: [] }>()

let timer: ReturnType<typeof setTimeout> | undefined
function type(event: Event) {
  const { value } = event.target as HTMLInputElement
  clearTimeout(timer)
  timer = setTimeout(() => emit('search', value.trim()), 200)
}
onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <div class="filters" role="search">
    <input v-if="search" type="search" :placeholder="search.label" :aria-label="search.label" :value="search.value" autocomplete="off" @input="type" />
    <select v-for="one in choices" :key="one.key" :aria-label="one.label" :value="one.value" @change="emit('choose', one.key, ($event.target as HTMLSelectElement).value)">
      <option v-for="[value, words] in Array.isArray(one.options) ? one.options : Object.entries(one.options)" :key="value" :value="value">{{ words }}</option>
    </select>
    <button v-if="isAny" type="button" class="btn-small" @click="emit('clear')"><AppIcon name="close" />Clear</button>
  </div>
</template>
