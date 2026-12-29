<script setup lang="ts">
import { nextTick, useTemplateRef, watch } from 'vue'
import type { LogLine } from '@/domain/activation'

const props = defineProps<{ lines: LogLine[] }>()
defineEmits<{ select: [step: string] }>()
const list = useTemplateRef<HTMLElement>('list')

/* Follows the end, unless someone scrolled up to read */
watch(() => props.lines, async () => {
  const element = list.value
  if (!element || element.scrollTop + element.clientHeight < element.scrollHeight - 40)
    return
  await nextTick()
  element.scrollTop = element.scrollHeight
})
</script>

<template>
  <div ref="list" class="log" tabindex="0" aria-label="Log of the run">
    <div v-for="(line, index) in lines" :key="index" class="log-line" :class="`is-${line.level.toLowerCase()}`">
      <span class="log-time">{{ (line.at / 1000).toFixed(2) }}</span>
      <span class="log-level">{{ line.level }}</span>
      <span><button v-if="line.step" type="button" class="btn-link-inline" @click="$emit('select', line.step)">{{ line.step }}</button> {{ line.text }}</span>
    </div>
    <p v-if="!lines.length" class="panel-empty">Nothing was logged.</p>
  </div>
</template>
