<script setup lang="ts">
import { ref } from 'vue'

/** A name that changes once it's typed: with Enter, or when the field is left. What is being typed stays when the page is drawn again. */
defineProps<{ value: string }>()
const emit = defineEmits<{ change: [name: string] }>()

const typing = ref<string | null>(null)

function change() {
  const name = typing.value?.trim()
  typing.value = null
  if (name !== undefined)
    emit('change', name)
}
</script>

<template>
  <input type="text" autocomplete="off" spellcheck="false" :value="typing ?? value" @input="typing = ($event.target as HTMLInputElement).value" @change="change" @blur="typing = null" />
</template>
