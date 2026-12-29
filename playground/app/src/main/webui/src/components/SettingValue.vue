<script setup lang="ts">
import { computed } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { isRecord } from '@/services/tools/isRecord'

/** A setting to read. A secret is the name that it has, after a lock. */
const props = defineProps<{ value: unknown }>()

const record = computed(() => isRecord(props.value) ? props.value : undefined)
const text = computed(() => typeof props.value === 'object' ? JSON.stringify(props.value) : String(props.value))
</script>

<template>
  <span v-if="record && 'secret' in record" class="secret" title="The name of a secret"><AppIcon name="lock" /><span class="sr-only">Secret </span>{{ record.secret }}</span>
  <dl v-else-if="record">
    <template v-for="(inner, key) in record" :key="key"><dt>{{ key }}</dt><dd><SettingValue :value="inner" /></dd></template>
  </dl>
  <template v-else>{{ text }}</template>
</template>
