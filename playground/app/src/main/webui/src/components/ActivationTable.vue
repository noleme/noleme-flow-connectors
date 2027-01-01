<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import InputsLine from '@/components/InputsLine.vue'
import SortHeader from '@/components/SortHeader.vue'
import StatePill from '@/components/StatePill.vue'
import TablePages from '@/components/TablePages.vue'
import { isOver, STOPS, type Activation } from '@/domain/activation'
import { listActivations, stopActivation, type RunFilter } from '@/services/api/activations'
import { errorText } from '@/services/api/client'
import type { Page } from '@/domain/page'
import { dateText, lasted } from '@/services/format/time'
import type { Sort } from '@/services/tools/filters'
import { mayRun } from '@/services/tools/me'
import { pageSize } from '@/services/tools/pages'
import { useAttempt } from '@/services/tools/useAttempt'

/** The runs of a flow, or of those of a workspace, the latest first until someone sorts them. It looks again each second. */
const props = defineProps<{ of: RunFilter; shown?: string }>()
const sort = defineModel<Sort>('sort', { default: () => ({ sort: 'STARTED', order: 'DESC' }) })

const BETWEEN_LOOKS = 1_000
const activations = shallowRef<Page<Activation> | null>(null)
const page = ref(1)
const error = ref('')
const now = ref(Date.now())
let timer: ReturnType<typeof setTimeout> | undefined
let looks = 0

async function look() {
  clearTimeout(timer)
  const mine = ++looks
  const [found, refused] = await listActivations({ ...props.of, ...sort.value }, page.value, pageSize.value).then(
    found => [found, ''] as const,
    caught => [activations.value, errorText(caught)] as const
  )
  /* Another page was asked for meanwhile, or this one was left */
  if (mine !== looks)
    return
  activations.value = found
  error.value = refused
  now.value = Date.now()
  timer = setTimeout(look, BETWEEN_LOOKS)
}

/* Its refusal stays, when the next look finds nothing wrong */
const { refused, attempt } = useAttempt()
const stop = ({ id, stopAskedAt }: Activation) => attempt(() => stopActivation(id, stopAskedAt !== null))

watch([page, pageSize], look)
watch(() => JSON.stringify([props.of, sort.value]), () => {
  page.value = 1
  look()
})
const isFiltered = computed(() => [props.of.workspace && props.of.flow, props.of.state, props.of.within, props.of.lasted].some(Boolean))
onMounted(look)
onBeforeUnmount(() => {
  looks++
  clearTimeout(timer)
})
</script>

<template>
  <p v-if="refused || error" class="form-error" role="alert">{{ refused || error }}</p>

  <div v-if="activations" class="table-card">
    <table>
      <thead><tr><th scope="col">State</th><SortHeader v-if="of.workspace" v-model="sort" by="FLOW" first="ASC">Flow</SortHeader><SortHeader v-model="sort" by="STARTED" first="DESC">Started</SortHeader><th scope="col">Inputs</th><th scope="col">Duration</th><th scope="col"><span class="sr-only">Stop</span></th></tr></thead>
      <tbody>
        <tr v-for="one in activations.items" :key="one.id" :aria-current="one.id === shown || undefined">
          <td><StatePill :state="one.state" /></td>
          <td v-if="of.workspace" class="table-words">{{ one.flowTitle }}</td>
          <td><RouterLink :to="{ path: `/flows/${one.flow}`, query: { run: one.id } }" class="table-link">{{ dateText(one.askedAt) }}</RouterLink> <span v-if="one.origin === 'CALL'" class="table-origin" title="Called by a program"><AppIcon name="api" /><span class="sr-only">called by a program</span></span><span v-else-if="one.origin !== 'MANUAL'" class="table-origin" title="Started by its schedule"><AppIcon name="clock" /><span class="sr-only">by its schedule</span></span></td>
          <td><InputsLine :inputs="one.inputs" /></td>
          <td>{{ lasted(one, now) }}</td>
          <td class="table-action"><button v-if="!isOver(one.state) && mayRun" type="button" class="btn-danger" :title="one.stopAskedAt ? STOPS : undefined" @click="stop(one)"><AppIcon name="stop" />{{ one.stopAskedAt ? 'Stop now' : 'Stop' }}</button></td>
        </tr>
      </tbody>
    </table>
    <p v-if="!activations.total" class="table-empty">{{ isFiltered ? 'No run matches these filters.' : 'No run yet.' }}</p>
  </div>
  <TablePages v-if="activations" v-model="page" :total="activations.total" />
</template>
