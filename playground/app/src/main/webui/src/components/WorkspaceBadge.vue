<script setup lang="ts">
import { lettersOf, pictogramOf } from '@/domain/workspace'

withDefaults(defineProps<{ name: string; badge?: string }>(), { badge: '' })
</script>

<template>
  <span class="workspace-badge" aria-hidden="true">
    <svg v-if="pictogramOf(badge)" class="icon" viewBox="0 0 24 24"><path :d="pictogramOf(badge)" /></svg>
    <template v-else>{{ lettersOf(name, badge) }}</template>
  </span>
</template>
