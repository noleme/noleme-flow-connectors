<script setup lang="ts">
import { onMounted, reactive, shallowRef } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import AppIcon from '@/components/AppIcon.vue'
import { getPlaces, setPlaces, type Places, type RunPlaces } from '@/services/api/scheduler'
import { useAttempt } from '@/services/tools/useAttempt'

/** How many runs go on at once, in all the workspaces. */
const emit = defineEmits<{ close: [] }>()
const places = shallowRef<RunPlaces | null>(null)
const wanted = reactive({ manual: 1, scheduled: 1 })
const { refused, isBusy, attempt } = useAttempt()

const told = ({ running, waiting }: Places) => `${running} running, ${waiting} waiting`
const save = () => attempt(async () => {
  await setPlaces(wanted.manual, wanted.scheduled)
  emit('close')
})
onMounted(() => attempt(async () => {
  places.value = await getPlaces()
  wanted.manual = places.value.manual.most
  wanted.scheduled = places.value.scheduled.most
}))
</script>

<template>
  <AppDialog title="Run limits" words="for all workspaces" @close="$emit('close')">
    <form class="dialog-form" @submit.prevent="save">
      <template v-if="places">
        <label class="form-field">Runs started by people, at the same time <input v-model.number="wanted.manual" type="number" min="1" max="1000" required autofocus /> <small>{{ told(places.manual) }}</small></label>
        <label class="form-field">Runs started by schedules, at the same time <input v-model.number="wanted.scheduled" type="number" min="1" max="1000" required /> <small>{{ told(places.scheduled) }}</small></label>
      </template>
      <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
      <p class="setting-words">Other runs wait for their turn. A lower limit doesn't stop the runs in progress. API calls and flows that are always active don't count.</p>
      <div class="dialog-end">
        <p class="setting-words">This applies immediately, and is kept after a restart. It replaces <code>max-concurrent-runs</code> and <code>max-concurrent-scheduled-runs</code> of the configuration.</p>
        <button type="submit" class="btn-apply" :disabled="isBusy || !places"><AppIcon name="save" />Save</button>
      </div>
    </form>
  </AppDialog>
</template>
