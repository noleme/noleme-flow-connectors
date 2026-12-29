<script setup lang="ts">
import { computed, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import ValueView from '@/components/ValueView.vue'

/** What a run was given, on one line of a table. If it's long, it is cut, and a window shows all of it. */
const props = defineProps<{ inputs: Record<string, string> }>()
const LONGEST = 40
const isOpen = ref(false)
const text = computed(() => Object.entries(props.inputs).map(([key, value]) => `${key} ${value}`).join(', '))
const isCut = computed(() => text.value.length > LONGEST)

/** A list is written as JSON. */
function read(value: string): unknown {
  try {
    const list = JSON.parse(value)
    return Array.isArray(list) ? list : value
  }
  catch {
    return value
  }
}
</script>

<template>
  <span class="table-inputs">{{ isCut ? `${text.slice(0, LONGEST).trimEnd()}...` : text }}<button v-if="isCut" type="button" aria-label="Show the inputs" title="Show the inputs" aria-haspopup="dialog" @click="isOpen = true"><AppIcon name="look" /></button></span>
  <AppDialog v-if="isOpen" title="Inputs" @close="isOpen = false">
    <section v-for="(value, key) in inputs" :key="key" class="input-told"><h3>{{ key }}</h3><ValueView :value="read(value)" /></section>
  </AppDialog>
</template>
