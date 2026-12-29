<script setup lang="ts">
import { PICTOGRAMS } from '@/domain/pictograms'

/** What a module is about, as it tells. Without a path, it is a box. */
defineProps<{ path: string | null | undefined }>()
</script>

<template>
  <svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path :d="path ?? PICTOGRAMS.box" /></svg>
</template>
