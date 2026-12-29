<script setup lang="ts">
import { onBeforeUnmount, onMounted, useTemplateRef } from 'vue'

/** A button that opens a list of others. It closes once one is picked, or with a click elsewhere. */
defineProps<{ isDisabled?: boolean }>()

const box = useTemplateRef<HTMLDetailsElement>('box')
const close = () => { box.value!.open = false }
const leave = (event: PointerEvent) => {
  if (!box.value!.contains(event.target as Node))
    close()
}
function escape() {
  close()
  box.value!.querySelector('summary')!.focus()
}
onMounted(() => document.addEventListener('pointerdown', leave, true))
onBeforeUnmount(() => document.removeEventListener('pointerdown', leave, true))
</script>

<template>
  <details ref="box" class="dropdown" :inert="isDisabled" @keydown.esc.stop="escape">
    <summary class="btn-small"><slot name="label" /></summary>
    <div class="dropdown-list" @click="close"><slot /></div>
  </details>
</template>
