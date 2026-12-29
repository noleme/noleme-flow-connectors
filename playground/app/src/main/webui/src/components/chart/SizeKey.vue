<script setup lang="ts">
import type { Sizes } from '@/components/chart/maps'
import { tickOf } from '@/components/chart/numbers'

/** What the sizes on a map stand for. */
const props = defineProps<{ of: Sizes }>()
const values = () => props.of.of.map(({ value }) => value)
</script>

<template>
  <p class="chart-key">
    {{ of.column }}
    <template v-for="({ value, size }, index) in of.of" :key="value">
      <i v-if="of.type === 'circles'" class="size-circle" :style="{ width: `${2 * size}px`, height: `${2 * size}px` }" />
      <i v-else class="size-line" :style="{ height: `${size}px` }" />
      <span>{{ tickOf(value, index, values()) }}</span>
    </template>
  </p>
</template>
