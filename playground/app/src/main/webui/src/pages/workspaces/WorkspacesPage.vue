<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import WorkspaceBadge from '@/components/WorkspaceBadge.vue'
import NewWorkspace from '@/pages/workspaces/NewWorkspace.vue'
import { errorText } from '@/services/api/client'
import { me } from '@/services/tools/me'
import { useTitle } from '@/services/tools/useTitle'
import { inWorkspace, loadWorkspaces, settingsPageOf, workspaces } from '@/services/tools/workspace'

useTitle(() => 'Workspaces')
const isNew = ref(false)
const refused = ref('')

onMounted(() => loadWorkspaces().catch(caught => { refused.value = errorText(caught) }))
</script>

<template>
  <main class="main">
    <div class="page-top">
      <div class="page-head">
        <h1 class="page-title">Workspaces</h1>
        <p class="page-desc">A workspace groups flows with the connections they share. Its flows can also use the flows and connections of the default workspace.</p>
      </div>
      <button v-if="me.isAdmin" type="button" class="btn-apply" aria-haspopup="dialog" @click="isNew = true"><AppIcon name="add" />New workspace</button>
    </div>
    <p v-if="refused" class="form-error" role="alert">{{ refused }}</p>

    <div v-if="workspaces.length" class="table-card">
      <table>
        <thead><tr><th scope="col">Workspace</th><th scope="col">Description</th><th scope="col">Flows</th><th scope="col">Connections</th></tr></thead>
        <tbody>
          <tr v-for="one in workspaces" :key="one.id">
            <td><RouterLink :to="settingsPageOf(one.id)" class="table-link workspace-link"><WorkspaceBadge :name="one.name" :badge="one.badge" />{{ one.name }}</RouterLink></td>
            <td class="table-words">{{ one.description }}</td>
            <td><RouterLink :to="inWorkspace('/flows', one.id)" class="table-link">{{ one.flows }}</RouterLink></td>
            <td><RouterLink :to="settingsPageOf(one.id)" class="table-link">{{ one.connections }}</RouterLink></td>
          </tr>
        </tbody>
      </table>
    </div>
    <NewWorkspace v-if="isNew" @close="isNew = false" />
  </main>
</template>
