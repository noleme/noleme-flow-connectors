<script setup lang="ts">
import { STATE_NAMES, type State } from '@/domain/activation'

defineProps<{ state: State }>()
</script>

<template>
  <span class="state-pill" :class="`is-${state.toLowerCase()}`">{{ STATE_NAMES[state] }}</span>
</template>
