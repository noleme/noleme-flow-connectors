<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import ChoiceSwitch from '@/components/ChoiceSwitch.vue'
import CopyBlock from '@/components/CopyBlock.vue'
import { isAtLeast, ROLES, type ApiKey, type Role } from '@/domain/person'
import { errorText } from '@/services/api/client'
import { listKeys, makeKey, removeKey } from '@/services/api/people'
import { dateText } from '@/services/format/time'
import { me } from '@/services/tools/me'
import { useAsync } from '@/services/tools/useAsync'
import { useAttempt } from '@/services/tools/useAttempt'
import { useTitle } from '@/services/tools/useTitle'
import { nameOf, workspaces } from '@/services/tools/workspace'

useTitle(() => 'API keys')

/** What scripts and agents bring in place of signing in. */
const whose = ref<'mine' | 'all'>('mine')
const { data: listed, error, run: load } = useAsync(() => listKeys(whose.value === 'all'))
const { refused, isBusy, attempt } = useAttempt()

const name = ref('')
const role = ref<Role>('VIEWER')
/** Empty for all of them. */
const workspace = ref('')
const days = ref(30)
const made = shallowRef<{ key: ApiKey; text: string } | null>(null)
/** The one whose removal waits for a second click. */
const doomed = ref<string | null>(null)

const CAN: Record<Role, string> = { CALLER: 'Only call APIs', VIEWER: 'Look only', OPERATOR: 'Look and run', ADMIN: 'Look, run and change' }
/** What they can do themselves there, or somewhere. */
const roles = computed(() => (Object.keys(ROLES) as Role[]).filter(one => me.value.isAdmin || (workspace.value ? [me.value.roles[workspace.value]] : Object.values(me.value.roles)).some(theirs => isAtLeast(theirs, one))))
const lifetimes = computed(() => {
  const longest = listed.value?.longest ?? 30
  return [...[7, 30, 90, 365].filter(one => one < longest), longest]
})
const isOver = (key: ApiKey) => new Date(key.expiresAt).getTime() < Date.now()
/** The commands by what each is for: nobody runs both at once. */
const usage = computed((): Record<string, string> => {
  const { origin } = window.location
  if (made.value?.key.role === 'CALLER')
    return { 'Call a flow': `curl -H "X-API-Key: ${made.value.text}" -H "Content-Type: application/json" -d '{}' ${origin}/api/flows/run/ID_OF_THE_FLOW` }
  return {
    'Script': `curl -H "X-API-Key: ${made.value?.text}" ${origin}/api/workspaces`,
    'Claude Code': `claude mcp add --transport http flow-playground ${origin}/mcp --header "X-API-Key: ${made.value?.text}"`,
  }
})

const make = () => attempt(async () => {
  made.value = await makeKey(name.value.trim(), role.value, workspace.value || null, days.value)
  name.value = ''
  await load()
})

/** The first click doesn't disable the button, which would lose its focus, and forget the click. */
function remove(id: string) {
  if (doomed.value !== id) {
    doomed.value = id
    return
  }
  doomed.value = null
  attempt(async () => {
    await removeKey(id)
    if (made.value?.key.id === id)
      made.value = null
    await load()
  })
}

watch(whose, load)
watch(roles, all => {
  if (!all.includes(role.value))
    role.value = all.includes('VIEWER') ? 'VIEWER' : 'CALLER'
})
watch(lifetimes, all => {
  if (!all.includes(days.value))
    days.value = all[0]!
})
onMounted(load)
</script>

<template>
  <main class="main">
    <div class="page-head">
      <h1 class="page-title">API keys</h1>
      <p class="page-desc">With a key, a script or an agent uses the playground as you, without signing in. It never does more than you can, and can't use the assistant or create other keys.</p>
    </div>
    <p v-if="refused || error" class="form-error" role="alert">{{ refused || errorText(error) }}</p>

    <template v-if="listed">
      <form class="key-form" @submit.prevent="make">
        <label class="form-field">Name <input v-model="name" type="text" maxlength="80" autocomplete="off" placeholder="What it's for" /></label>
        <label class="form-field">It can <select v-model="role"><option v-for="one in roles" :key="one" :value="one">{{ CAN[one] }}</option></select></label>
        <label class="form-field">In <select v-model="workspace"><option value="">All my workspaces</option><option v-for="one in workspaces" :key="one.id" :value="one.id">{{ one.name }}</option></select></label>
        <label class="form-field">For <select v-model="days"><option v-for="one in lifetimes" :key="one" :value="one">{{ one }} days</option></select></label>
        <button type="submit" class="btn-apply" :disabled="isBusy || !name.trim()"><AppIcon name="add" />Create</button>
      </form>

      <section v-if="made" class="key-made" aria-labelledby="key-made">
        <h2 id="key-made">Your key “{{ made.key.name }}”</h2>
        <p class="setting-words">Copy it now: it won't be shown again. Whoever has it can act as you, so keep it out of your code.</p>
        <CopyBlock :text="made.text">Key</CopyBlock>
        <p class="setting-words">{{ made.key.role === 'CALLER' ? 'To call a flow. Its run settings have the whole command, with its inputs:' : "To use it in a script, or to give the playground's tools to Claude Code:" }}</p>
        <CopyBlock v-for="(command, use) in usage" :key="use" :text="command">{{ use }}</CopyBlock>
      </section>

      <ChoiceSwitch v-if="me.isAdmin" v-model="whose" label="Whose keys" :choices="{ mine: 'My keys', all: 'Keys of everyone' }" />
      <div class="table-card">
        <table>
          <thead><tr><th scope="col">Name</th><th v-if="whose === 'all'" scope="col">Owner</th><th scope="col">It can</th><th scope="col">In</th><th scope="col">Created</th><th scope="col">Last used</th><th scope="col">Expires</th><th scope="col"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            <tr v-for="key in listed.keys" :key="key.id">
              <td class="table-words">{{ key.name }}</td>
              <td v-if="whose === 'all'">{{ key.owner }}</td>
              <td>{{ CAN[key.role] }}</td>
              <td>{{ key.workspace === null ? 'All workspaces' : nameOf(key.workspace) }}</td>
              <td>{{ dateText(key.madeAt) }}</td>
              <td>{{ key.usedAt ? dateText(key.usedAt) : 'Never' }}</td>
              <td :class="{ 'key-over': isOver(key) }">{{ isOver(key) ? 'Expired on ' : '' }}{{ dateText(key.expiresAt) }}</td>
              <td class="table-action"><button type="button" class="btn-danger" :aria-label="`Remove ${key.name}`" @click="remove(key.id)" @blur="doomed = null"><AppIcon name="remove" />{{ doomed === key.id ? 'It stops working' : 'Remove' }}</button></td>
            </tr>
          </tbody>
        </table>
        <p v-if="!listed.keys.length" class="table-empty">No keys yet.</p>
      </div>
    </template>
  </main>
</template>
