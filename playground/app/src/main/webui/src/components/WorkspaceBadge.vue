<script setup lang="ts">
import { colorOf, lettersOf, pictogramOf } from '@/domain/workspace'

withDefaults(defineProps<{ name: string; badge?: string }>(), { badge: '' })
</script>

<template>
  <span class="workspace-badge" :style="colorOf(badge) && { background: colorOf(badge), color: '#ffffff' }" aria-hidden="true">
    <svg v-if="pictogramOf(badge)" class="icon" viewBox="0 0 24 24"><path :d="pictogramOf(badge)" /></svg>
    <template v-else>{{ lettersOf(name, badge) }}</template>
  </span>
</template>
