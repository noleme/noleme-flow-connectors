<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import ActivationTable from '@/components/ActivationTable.vue'
import AppIcon from '@/components/AppIcon.vue'
import ListFilters from '@/components/ListFilters.vue'
import { STATE_NAMES } from '@/domain/activation'
import RunLimits from '@/pages/activations/RunLimits.vue'
import { listFlows } from '@/services/api/flows'
import { useFilters, useSort } from '@/services/tools/filters'
import { me } from '@/services/tools/me'
import { PAGE_SIZES } from '@/services/tools/pages'
import { useAsync } from '@/services/tools/useAsync'
import { useTitle } from '@/services/tools/useTitle'

const props = defineProps<{ workspace: string }>()
useTitle(() => 'Runs')
const isLimits = ref(false)
const { filters, isAny, set, clear } = useFilters(['flow', 'state', 'within', 'lasted'])
const sort = useSort({ sort: 'STARTED', order: 'DESC' })
/* shortcut: the choice has the first 250 flows, until a workspace has more */
const { data: flows, run: load } = useAsync(() => listFlows(props.workspace, {}, 1, PAGE_SIZES.at(-1)!))
onMounted(load)

/* In seconds. As pairs: an object would put its keys that are numbers first */
const WITHIN: [string, string][] = [['', 'Any time'], ['3600', 'Last hour'], ['86400', 'Last 24 hours'], ['604800', 'Last 7 days'], ['2592000', 'Last 30 days']]
const LASTED: [string, string][] = [['', 'Any duration'], ['1', '1 second or more'], ['10', '10 seconds or more'], ['60', '1 minute or more'], ['600', '10 minutes or more']]
const choices = computed(() => [
  { key: 'flow', label: 'Flow', value: filters.value.flow, options: [['', 'All flows'], ...(flows.value?.items ?? []).map((flow): [string, string] => [flow.id, flow.title])] as [string, string][] },
  { key: 'state', label: 'State', value: filters.value.state, options: { '': 'All states', ...STATE_NAMES } },
  { key: 'within', label: 'Started', value: filters.value.within, options: WITHIN },
  { key: 'lasted', label: 'Duration', value: filters.value.lasted, options: LASTED },
])
</script>

<template>
  <main class="main">
    <div class="page-top">
      <div class="page-head">
        <h1 class="page-title">Runs</h1>
        <p class="page-desc">The run history of this workspace. Runs keep going after you close the page.</p>
      </div>
      <button v-if="me.isAdmin" type="button" class="btn-reset" aria-haspopup="dialog" @click="isLimits = true"><AppIcon name="settings" />Run limits</button>
    </div>
    <ListFilters :choices="choices" :is-any="isAny" @choose="(key, value) => set(key as 'flow', value)" @clear="clear" />
    <ActivationTable v-model:sort="sort" :of="{ workspace, ...filters }" />
    <RunLimits v-if="isLimits" @close="isLimits = false" />
  </main>
</template>
