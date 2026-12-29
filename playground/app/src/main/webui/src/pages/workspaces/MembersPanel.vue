<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { ROLES, type Member, type Role } from '@/domain/person'
import { errorText } from '@/services/api/client'
import { findPeople, listMembers, removeMember, setMember } from '@/services/api/people'
import { me } from '@/services/tools/me'
import { useAsync } from '@/services/tools/useAsync'
import { useAttempt } from '@/services/tools/useAttempt'

/** Who has a role in a workspace. The admins of the playground choose them, and its own admins see them. */
const props = defineProps<{ workspace: string }>()
const { data: members, error, run: load } = useAsync(() => listMembers(props.workspace))
const { refused, isBusy, attempt } = useAttempt()

const like = ref('')
const found = shallowRef<Member[] | null>(null)
const others = computed(() => found.value?.filter(one => !members.value?.some(member => member.id === one.id)))

const give = (person: string, role: Role) => attempt(async () => {
  await setMember(props.workspace, person, role)
  await load()
})
const remove = (person: string) => attempt(async () => {
  await removeMember(props.workspace, person)
  await load()
})

let timer: ReturnType<typeof setTimeout> | undefined
watch(like, asked => {
  clearTimeout(timer)
  found.value = null
  if (asked.trim())
    timer = setTimeout(() => attempt(async () => {
      const people = await findPeople(props.workspace, asked.trim())
      if (asked === like.value)
        found.value = people
    }), 200)
})
onMounted(load)
onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <section class="members" aria-labelledby="members">
    <h2 id="members">Members</h2>
    <p class="setting-words">A caller can only call the flows that are APIs, and sees nothing here. A viewer also sees the flows, their runs and the connections. An operator also runs and schedules the flows, and makes them APIs. An admin also changes them. Admins of the whole playground can do this everywhere, and aren't listed here.</p>
    <p v-if="refused || error" class="form-error" role="alert">{{ refused || errorText(error) }}</p>
    <div v-if="members" class="table-card">
      <table>
        <thead><tr><th scope="col">Name</th><th scope="col">Email</th><th scope="col">Role</th><th scope="col"><span class="sr-only">Actions</span></th></tr></thead>
        <tbody>
          <tr v-for="one in members" :key="one.id">
            <td>{{ one.name }}</td>
            <td>{{ one.email }}</td>
            <td>
              <select v-if="me.isAdmin" :aria-label="`Role of ${one.name}`" :value="one.role" :disabled="isBusy" @change="give(one.id, ($event.target as HTMLSelectElement).value as Role)"><option v-for="(name, role) in ROLES" :key="role" :value="role">{{ name }}</option></select>
              <template v-else>{{ ROLES[one.role!] }}</template>
            </td>
            <td class="table-action"><button v-if="me.isAdmin" type="button" class="btn-danger" :disabled="isBusy" @click="remove(one.id)"><AppIcon name="remove" />Remove</button></td>
          </tr>
        </tbody>
      </table>
      <p v-if="!members.length" class="table-empty">Nobody yet.</p>
    </div>
    <template v-if="me.isAdmin">
      <label class="form-field">Add someone <input v-model="like" type="search" placeholder="Name or email" autocomplete="off" /></label>
      <ul v-if="others" class="members-found">
        <li v-for="one in others" :key="one.id"><span>{{ one.name }} <small>{{ one.email }}</small></span><button type="button" class="btn-small" :disabled="isBusy" :aria-label="`Add ${one.name}`" @click="give(one.id, 'VIEWER')"><AppIcon name="add" />Add</button></li>
        <li v-if="!others.length" class="setting-words">Nobody else matches. People can be added once they have signed in for the first time.</li>
      </ul>
    </template>
  </section>
</template>
