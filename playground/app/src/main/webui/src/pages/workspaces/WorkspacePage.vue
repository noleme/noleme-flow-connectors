<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import WorkspaceBadge from '@/components/WorkspaceBadge.vue'
import type { Module, Reachable } from '@/domain/flow'
import { DEFAULT_WORKSPACE, type Workspace } from '@/domain/workspace'
import ConnectionsPanel from '@/pages/flow/components/ConnectionsPanel.vue'
import { addConnection, readFlow, removeConnection, renameConnection, setConnectionSetting } from '@/pages/flow/model/edit'
import BadgePicker from '@/pages/workspaces/BadgePicker.vue'
import MembersPanel from '@/pages/workspaces/MembersPanel.vue'
import { errorText } from '@/services/api/client'
import { listModules } from '@/services/api/flows'
import { checkWorkspace, deleteWorkspace, getWorkspace, saveWorkspace } from '@/services/api/workspaces'
import { mayChange, me, WHY_NOT_CHANGE } from '@/services/tools/me'
import { useAttempt } from '@/services/tools/useAttempt'
import { useTitle } from '@/services/tools/useTitle'
import { currentWorkspace, inWorkspace, loadWorkspaces } from '@/services/tools/workspace'

const props = defineProps<{ id: string }>()
const router = useRouter()
const saved = shallowRef<Workspace | null>(null)
useTitle(() => saved.value?.name ?? 'Workspace')
const name = ref('')
const description = ref('')
const badge = ref('')
/** It has the connections as a flow does, so that both are edited alike. */
const text = ref('')
const modules = shallowRef<Module[]>([])
const reachable = shallowRef<Reachable[]>([])
const { refused, isBusy, attempt } = useAttempt()
const isDoomed = ref(false)

const own = computed(() => readFlow(text.value)?.connections ?? {})
const isChanged = computed(() => saved.value !== null && (name.value !== saved.value.name || description.value !== saved.value.description || badge.value !== saved.value.badge || text.value !== saved.value.yaml))

function show(workspace: Workspace) {
  saved.value = workspace
  name.value = workspace.name
  description.value = workspace.description
  badge.value = workspace.badge
  text.value = workspace.yaml
}

const load = () => attempt(async () => {
  const [workspace, known] = await Promise.all([getWorkspace(props.id), listModules(props.id)])
  modules.value = known
  currentWorkspace.value = workspace.id
  show(workspace)
  await check()
})

const save = () => attempt(async () => {
  show(await saveWorkspace({ ...saved.value!, name: name.value.trim(), description: description.value.trim(), badge: badge.value, yaml: text.value }))
  await loadWorkspaces()
})

/** With a second click. The first one doesn't disable the button, which would lose its focus, and forget the click. */
function remove() {
  if (!isDoomed.value) {
    isDoomed.value = true
    return
  }
  isDoomed.value = false
  attempt(async () => {
    await deleteWorkspace(props.id)
    currentWorkspace.value = DEFAULT_WORKSPACE
    await loadWorkspaces()
    await router.push('/workspaces')
  })
}

async function check() {
  const asked = text.value, told = await checkWorkspace(props.id, asked)
  if (asked === text.value)
    reachable.value = told
}
let timer: ReturnType<typeof setTimeout> | undefined
watch(text, () => {
  clearTimeout(timer)
  timer = setTimeout(() => check().catch(caught => { refused.value = errorText(caught) }), 200)
})

onMounted(load)
onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <main class="main">
    <p><RouterLink to="/workspaces" class="table-link">All workspaces</RouterLink></p>
    <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>
    <template v-if="saved">
      <div class="page-head">
        <h1 class="page-title workspace-title"><WorkspaceBadge :name="saved.name" :badge="saved.badge" />{{ saved.name }}</h1>
        <p class="page-desc"><RouterLink :to="inWorkspace('/flows', id)">{{ saved.flows }} {{ saved.flows === 1 ? 'flow' : 'flows' }}</RouterLink></p>
        <p v-if="saved.isDemo && me.isLogin" class="page-desc">This is a demo: everyone who signs in can open it and run its flows.</p>
      </div>
      <form class="workspace-form" @submit.prevent="save">
        <div class="workspace-actions">
          <button type="submit" class="btn-apply" :disabled="!isChanged || !name.trim() || isBusy || !mayChange" :title="mayChange ? '' : WHY_NOT_CHANGE"><AppIcon name="save" />Save</button>
          <span v-if="isChanged" class="flow-version">changed, not saved</span>
          <button v-if="id !== DEFAULT_WORKSPACE && me.isAdmin" type="button" class="btn-danger" :disabled="saved.flows > 0 || isBusy" :title="saved.flows ? 'Move or delete its flows first' : ''" @click="remove" @blur="isDoomed = false"><AppIcon name="remove" />{{ isDoomed ? 'Delete it with its connections' : 'Delete' }}</button>
        </div>
        <fieldset class="workspace-about" :disabled="!mayChange">
          <label class="form-field">Name <input v-model="name" type="text" maxlength="80" autocomplete="off" /></label>
          <label class="form-field">Description <textarea v-model="description" rows="2" maxlength="300" /></label>
          <BadgePicker v-model="badge" :name="name" />
        </fieldset>
        <ConnectionsPanel
          owner="workspace" :workspace="id" :own="own" :reachable="reachable" :modules="modules" :is-editable="mayChange"
          @add="(one, type, config) => text = addConnection(text, one, type, config)" @remove="one => text = removeConnection(text, one)"
          @rename="(from, to) => text = renameConnection(text, from, to)" @set="(one, path, value) => text = setConnectionSetting(text, one, path, value)"
        />
      </form>
      <MembersPanel v-if="me.isLogin && mayChange" :workspace="id" />
    </template>
  </main>
</template>
