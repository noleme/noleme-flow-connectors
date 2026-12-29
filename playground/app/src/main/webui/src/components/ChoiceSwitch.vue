<script setup lang="ts" generic="T extends string">
import { computed } from 'vue'

/** One of a few, side by side. */
const props = defineProps<{ label: string; choices: Record<T, string> }>()
const chosen = defineModel<T>({ required: true })
const all = computed(() => Object.entries(props.choices) as [T, string][])
</script>

<template>
  <div class="switch" role="group" :aria-label="label">
    <button v-for="[one, words] in all" :key="one" type="button" :aria-pressed="chosen === one" @click="chosen = one">{{ words }}</button>
  </div>
</template>
