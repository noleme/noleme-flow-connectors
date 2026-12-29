<script setup lang="ts">
import AppIcon from '@/components/AppIcon.vue'
import type { Pace } from '@/domain/activation'
import { mayRun } from '@/services/tools/me'

/** Of a stream, while it runs. One that was ended can't go on. */
defineProps<{ step: string; pace: Pace }>()
const emit = defineEmits<{ pace: [pace: Pace] }>()
</script>

<template>
  <span class="pace" role="group" :aria-label="`Stream of ${step}`">
    <template v-if="pace !== 'STOP'">
      <button v-if="pace === 'WAIT'" type="button" class="held" :disabled="!mayRun" title="Resume" aria-label="Go on" @click.stop="emit('pace', 'GO_ON')"><AppIcon name="run" /></button>
      <button v-else type="button" :disabled="!mayRun" title="Pause. Values it already gave continue through the flow" aria-label="Pause" @click.stop="emit('pace', 'WAIT')"><AppIcon name="pause" /></button>
      <button type="button" :disabled="!mayRun" title="End now. The run completes with the values given so far" aria-label="End" @click.stop="emit('pace', 'STOP')"><AppIcon name="end" /></button>
    </template>
    <small v-else>ended early</small>
  </span>
</template>
