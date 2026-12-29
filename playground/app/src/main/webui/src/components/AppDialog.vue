<script setup lang="ts">
import { onMounted, useTemplateRef } from 'vue'
import AppIcon from '@/components/AppIcon.vue'

/** Over the page, as long as it is there. What has `autofocus` in it gets the keys. */
defineProps<{ title: string; words?: string }>()
defineEmits<{ close: [] }>()
const dialog = useTemplateRef('dialog')
onMounted(() => dialog.value!.showModal())
</script>

<template>
  <!-- What is typed here isn't for the page under it, whose keys remove steps. It can have the focus, for a click in it not to give it to that page -->
  <dialog ref="dialog" class="dialog" tabindex="-1" :aria-label="title" @keydown.stop @click.self="dialog!.close()" @close="$emit('close')">
    <div class="dialog-head">
      <h2>{{ title }} <small v-if="words">{{ words }}</small></h2>
      <button type="button" class="btn-small" @click="dialog!.close()"><AppIcon name="close" />Close</button>
    </div>
    <div class="dialog-body"><slot /></div>
  </dialog>
</template>
