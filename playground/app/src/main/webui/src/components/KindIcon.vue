<script setup lang="ts">
import { kindOf } from '@/domain/families'

/** What a step does with its values, whichever module it comes from. */
defineProps<{ kind: string | undefined }>()
</script>

<template>
  <svg class="icon kind-icon" viewBox="0 0 24 24" aria-hidden="true"><path :d="kindOf(kind).icon" /></svg>
</template>
