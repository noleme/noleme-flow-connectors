<script setup lang="ts">
import { markdown } from '@/services/format/markdown'

/** A text in Markdown. In a line, it can be in a button or a paragraph: it has neither paragraphs nor lists. */
defineProps<{ text: string; isLine?: boolean }>()
</script>

<template>
  <!-- eslint-disable vue/no-v-html: it has no HTML of its own -->
  <span v-if="isLine" class="markdown" v-html="markdown.renderInline(text)" />
  <div v-else class="markdown" v-html="markdown.render(text)" />
</template>
