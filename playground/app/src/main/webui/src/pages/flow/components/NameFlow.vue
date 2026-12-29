<script setup lang="ts">
import { ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import { UNTITLED, type SavedFlow } from '@/domain/flow'
import { nameFlow } from '@/services/api/flows'
import { useAttempt } from '@/services/tools/useAttempt'

/** Asks for the name of a flow that has none, and saves it. */
const props = defineProps<{ flow: SavedFlow; text: string }>()
const emit = defineEmits<{ saved: [flow: SavedFlow]; close: [] }>()
const name = ref(props.flow.title === UNTITLED ? '' : props.flow.title)
const { refused, isBusy, attempt } = useAttempt()
const save = () => attempt(async () => emit('saved', await nameFlow(props.flow.id, name.value.trim(), props.text)))
</script>

<template>
  <AppDialog title="Save this flow" @close="$emit('close')">
    <form class="dialog-form" @submit.prevent="save">
      <label class="form-field">Its name <input v-model="name" type="text" maxlength="80" autocomplete="off" spellcheck="false" autofocus @focus="($event.target as HTMLInputElement).select()" /></label>
      <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
      <div class="dialog-end">
        <p class="setting-words">Other flows can use it as <code>flows.{{ name.trim() || 'name' }}</code>. This name is permanent, but you can change the title later.</p>
        <button type="submit" class="btn-apply" :disabled="isBusy || !name.trim()"><AppIcon name="save" />Save</button>
      </div>
    </form>
  </AppDialog>
</template>
