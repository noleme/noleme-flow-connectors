<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import ListFilters from '@/components/ListFilters.vue'
import SortHeader from '@/components/SortHeader.vue'
import StatePill from '@/components/StatePill.vue'
import TablePages from '@/components/TablePages.vue'
import { whenText, type Schedule } from '@/domain/schedule'
import NewFlow from '@/pages/flows/NewFlow.vue'
import { errorText } from '@/services/api/client'
import { deleteFlow, listFlows } from '@/services/api/flows'
import { dateText } from '@/services/format/time'
import { callsDone } from '@/services/tools/chat'
import { useFilters, useSort } from '@/services/tools/filters'
import { mayChange, WHY_NOT_CHANGE } from '@/services/tools/me'
import { pageSize } from '@/services/tools/pages'
import { useAsync } from '@/services/tools/useAsync'
import { useTitle } from '@/services/tools/useTitle'
import { inWorkspace, nameOf, workspaces } from '@/services/tools/workspace'

const props = defineProps<{ workspace: string }>()
useTitle(() => 'Flows')
const page = ref(1)
const { filters, isAny, set, clear } = useFilters(['name', 'trigger'])
const sort = useSort({ sort: 'SAVED', order: 'DESC' })
const { data: flows, error, run: load } = useAsync(() => listFlows(props.workspace, { ...filters.value, ...sort.value }, page.value, pageSize.value))
const elsewhere = computed(() => workspaces.value.filter(one => one.id !== props.workspace && one.flows))
const isNew = ref(false)
const refused = ref('')
/** The one whose deletion waits for a second click. */
const doomed = ref<string | null>(null)

const TRIGGERS = { '': 'Any trigger', SCHEDULE: 'On a schedule', API: 'API', PAUSED: 'Paused', NONE: 'No trigger' }
const choices = computed(() => [{ key: 'trigger', label: 'Triggers', value: filters.value.trigger, options: TRIGGERS }])
const told = ({ when, isOn, next, skipped }: Schedule) =>
  [isOn ? `Scheduled: ${whenText(when)}` : `Paused: ${whenText(when)}`, next && `Next run on ${dateText(next)}`, skipped && `${skipped} skipped, because the flow was still running`].filter(Boolean).join('\n')

async function remove(id: string) {
  if (doomed.value !== id) {
    doomed.value = id
    return
  }
  doomed.value = null
  refused.value = ''
  try {
    await deleteFlow(id)
  }
  catch (caught) {
    refused.value = errorText(caught)
  }
  await load()
}

/* The assistant may have made one */
watch([page, pageSize, callsDone], load)
watch([filters, sort], () => {
  page.value = 1
  load()
})
onMounted(load)
</script>

<template>
  <main class="main">
    <div class="page-top">
      <div class="page-head">
        <h1 class="page-title">Flows</h1>
        <p class="page-desc">Build, run and schedule the flows of this workspace.</p>
      </div>
      <button type="button" class="btn-apply" :disabled="!mayChange" :title="mayChange ? '' : WHY_NOT_CHANGE" aria-haspopup="dialog" @click="isNew = true"><AppIcon name="add" />New flow</button>
    </div>
    <p v-if="refused || error" class="form-error" role="alert">{{ refused || errorText(error) }}</p>

    <ListFilters :search="{ label: 'Search by name', value: filters.name }" :choices="choices" :is-any="isAny" @search="value => set('name', value)" @choose="(_, value) => set('trigger', value)" @clear="clear" />
    <div v-if="flows" class="table-card">
      <table>
        <thead><tr><SortHeader v-model="sort" by="NAME" first="ASC">Flow</SortHeader><th scope="col">Version</th><SortHeader v-model="sort" by="SAVED" first="DESC">Saved</SortHeader><SortHeader v-model="sort" by="LAST_RUN" first="DESC">Last run</SortHeader><th scope="col" title="What runs the flow, besides someone in the page">Triggers</th><th scope="col"><span class="sr-only">Actions</span></th></tr></thead>
        <tbody>
          <tr v-for="flow in flows.items" :key="flow.id">
            <td class="table-words"><RouterLink :to="`/flows/${flow.id}`" class="table-link">{{ flow.title }}</RouterLink> <small v-if="flow.name && flow.title !== flow.name" title="The name other flows use for it">flows.{{ flow.name }}</small></td>
            <td :class="{ 'table-off': !flow.version }">{{ flow.version || 'not saved' }}</td>
            <td>{{ dateText(flow.updatedAt) }}</td>
            <td><template v-if="flow.last"><StatePill :state="flow.last.state" /> {{ dateText(flow.last.askedAt) }}</template><template v-else>never</template></td>
            <td>
              <ul class="table-triggers">
                <li v-if="flow.schedule" :class="{ 'is-on': flow.schedule.isOn }" :title="told(flow.schedule)"><AppIcon name="clock" />{{ whenText(flow.schedule.when) }}<template v-if="!flow.schedule.isOn">, paused</template></li>
                <li v-if="flow.endpoint" :class="{ 'is-on': flow.endpoint.isOn }" :title="flow.endpoint.isOn ? `Programs can call it, and get ${flow.endpoint.result}` : 'Paused: calls are refused'"><AppIcon name="api" />API<template v-if="!flow.endpoint.isOn">, paused</template></li>
              </ul>
            </td>
            <td class="table-action">
              <RouterLink :to="`/flows/${flow.id}`" class="btn-small"><AppIcon :name="mayChange ? 'edit' : 'look'" />{{ mayChange ? 'Edit' : 'Open' }}</RouterLink>
              <RouterLink :to="{ path: inWorkspace('/runs', workspace), query: { flow: flow.id } }" class="btn-small"><AppIcon name="table" />Runs</RouterLink>
              <button v-if="mayChange" type="button" class="btn-danger" @click="remove(flow.id)" @blur="doomed = null"><AppIcon name="remove" />{{ doomed === flow.id ? 'Delete it with its runs' : 'Delete' }}</button>
            </td>
          </tr>
        </tbody>
      </table>
      <p v-if="!flows.total && isAny" class="table-empty">No flow matches these filters.</p>
      <p v-else-if="!flows.total" class="table-empty">
        {{ nameOf(workspace) }} has no flow yet.
        <template v-if="elsewhere.length">There are some in <template v-for="(one, index) in elsewhere" :key="one.id">{{ index ? ', ' : '' }}<RouterLink :to="inWorkspace('/flows', one.id)">{{ one.name }}</RouterLink> ({{ one.flows }})</template>.</template>
      </p>
    </div>
    <TablePages v-if="flows" v-model="page" :total="flows.total" />
    <NewFlow v-if="isNew" :workspace="workspace" @close="isNew = false" />
  </main>
</template>
