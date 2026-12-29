<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import { createWorkspace } from '@/services/api/workspaces'
import { useAttempt } from '@/services/tools/useAttempt'
import { loadWorkspaces, settingsPageOf } from '@/services/tools/workspace'

defineEmits<{ close: [] }>()
const router = useRouter()
const name = ref('')
const description = ref('')
const { refused, isBusy, attempt } = useAttempt()

const create = () => attempt(async () => {
  const made = await createWorkspace(name.value.trim(), description.value.trim())
  await loadWorkspaces()
  await router.push(settingsPageOf(made.id))
})
</script>

<template>
  <AppDialog title="New workspace" @close="$emit('close')">
    <form class="dialog-form" @submit.prevent="create">
      <label class="form-field">Name <input v-model="name" type="text" maxlength="80" autocomplete="off" autofocus /></label>
      <label class="form-field">Description (optional) <textarea v-model="description" rows="2" maxlength="300" /></label>
      <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
      <div class="dialog-end">
        <p class="setting-words">Next, choose its badge and add its connections.</p>
        <button type="submit" class="btn-apply" :disabled="isBusy || !name.trim()"><AppIcon name="add" />Create</button>
      </div>
    </form>
  </AppDialog>
</template>
