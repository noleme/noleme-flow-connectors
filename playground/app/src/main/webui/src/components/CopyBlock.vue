<script setup lang="ts">
import { watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { useCopy } from '@/services/tools/useCopy'

/** A text to take elsewhere. What tells or picks which one goes in the bar above it, beside the button. */
const props = defineProps<{ text: string }>()
const { copied, copy } = useCopy()
watch(() => props.text, () => { copied.value = '' })
</script>

<template>
  <div class="copy-block">
    <div class="copy-bar">
      <slot />
      <span role="status">{{ copied }}</span>
      <button type="button" class="btn-small" @click="copy(text)"><AppIcon name="copy" />Copy</button>
    </div>
    <pre tabindex="0">{{ text }}</pre>
  </div>
</template>
