<script setup lang="ts">
import { onMounted } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { isAtLeast, ROLES, type Role, type User } from '@/domain/person'
import { errorText } from '@/services/api/client'
import { giveRole, listUsers } from '@/services/api/people'
import { dateText } from '@/services/format/time'
import { useAsync } from '@/services/tools/useAsync'
import { useAttempt } from '@/services/tools/useAttempt'
import { useTitle } from '@/services/tools/useTitle'
import { nameOf, settingsPageOf } from '@/services/tools/workspace'

useTitle(() => 'Users')

/** Who signed in, and the role that each has in the playground itself. */
const { data: users, error, run: load } = useAsync(listUsers)
const { refused, isBusy, attempt } = useAttempt()

/** What would add something to the role that the provider gives, and the one that they were given. */
const choicesFor = (user: User) => (Object.keys(ROLES) as Role[]).filter(role => role === user.given?.role || !isAtLeast(user.role, role))

const give = (user: User, role: string) => attempt(async () => {
  try {
    await giveRole(user.id, role as Role || null)
  }
  finally {
    /* Refused, the choice goes back to what they have */
    await load()
  }
})
onMounted(load)
</script>

<template>
  <main class="main">
    <div class="page-head">
      <h1 class="page-title">Users</h1>
      <p class="page-desc">Everyone who has signed in at least once. Admins can do everything, everywhere. In the default workspace, operators run the flows, viewers look at them, and callers can only call those that are APIs. For the other workspaces, choose the members in the settings of each one.</p>
    </div>
    <p v-if="refused || error" class="form-error" role="alert">{{ refused || errorText(error) }}</p>
    <div v-if="users" class="table-card">
      <table>
        <thead><tr><th scope="col">Name</th><th scope="col">Email</th><th scope="col">Role from sign-in</th><th scope="col">Role given here</th><th scope="col">Member of</th><th scope="col">First seen</th><th scope="col">Last seen</th></tr></thead>
        <tbody>
          <tr v-for="user in users" :key="user.id">
            <td>{{ user.name }}<small v-if="user.isYou"> (you)</small></td>
            <td>{{ user.email }}</td>
            <td><span v-if="user.role" class="role-fixed" title="It comes from the identity provider or the configuration, and can only be changed there"><AppIcon name="lock" />{{ ROLES[user.role] }}</span></td>
            <td>
              <template v-if="user.isYou">{{ user.given && ROLES[user.given.role] }}</template>
              <select v-else-if="choicesFor(user).length" :aria-label="`Role given to ${user.name}`" :value="user.given?.role ?? ''" :disabled="isBusy" @change="give(user, ($event.target as HTMLSelectElement).value)">
                <option value="">None</option>
                <option v-for="role in choicesFor(user)" :key="role" :value="role">{{ ROLES[role] }}</option>
              </select>
              <small v-if="user.given" class="role-by">by {{ user.given.by }} on {{ dateText(user.given.at) }}</small>
            </td>
            <td><ul class="role-list"><li v-for="(role, workspace) in user.workspaces" :key="workspace"><RouterLink :to="settingsPageOf(String(workspace))" class="table-link">{{ nameOf(String(workspace)) }}</RouterLink> <small>{{ ROLES[role] }}</small></li></ul></td>
            <td>{{ dateText(user.firstSeen) }}</td>
            <td>{{ dateText(user.lastSeen) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </main>
</template>
