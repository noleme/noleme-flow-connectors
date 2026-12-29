<script setup lang="ts">
import { computed } from 'vue'
import type { Problem } from '@/domain/flow'

const props = defineProps<{ problem: Problem }>()
defineEmits<{ select: [step: string] }>()

/** One inside a flow, such as `few/checked`, for a change that is told as `inside.checked.minAmount`. */
const at = computed(() => [props.problem.step, /^inside\.([\w-]+)/.exec(props.problem.setting ?? '')?.[1]].filter(Boolean).join('/'))
</script>

<template>
  <p class="problem">
    <button v-if="problem.step" type="button" class="btn-link-inline" @click="$emit('select', at)">{{ problem.step }}</button>{{ ' ' }}
    <code v-if="problem.setting">{{ problem.setting }}</code> {{ problem.message }}
  </p>
</template>
