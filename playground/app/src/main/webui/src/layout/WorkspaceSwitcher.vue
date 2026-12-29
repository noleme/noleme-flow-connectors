<script setup lang="ts">
import { onMounted } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import DropdownMenu from '@/components/DropdownMenu.vue'
import WorkspaceBadge from '@/components/WorkspaceBadge.vue'
import { badgeOf, currentWorkspace, inWorkspace, loadWorkspaces, nameOf, settingsPageOf, workspaces } from '@/services/tools/workspace'

/** Tells which workspace the pages show, and shows the same page in another. */
const route = useRoute()

/** A flow is in one workspace only: the others have their list. */
function there(id: string) {
  if (route.meta.isOfEach)
    return inWorkspace(route.path.replace(/^\/w\/[^/]+/, '') || '/', id)
  if (route.path.startsWith('/flows/'))
    return inWorkspace('/flows', id)
  return route.path.startsWith('/workspaces/') ? settingsPageOf(id) : route.fullPath
}
/* The pages tell when the server doesn't answer */
onMounted(() => loadWorkspaces().catch(() => {}))
</script>

<template>
  <DropdownMenu class="workspace-switcher">
    <template #label><span class="sr-only">Workspace</span><WorkspaceBadge :name="nameOf(currentWorkspace)" :badge="badgeOf(currentWorkspace)" /><span class="workspace-name">{{ nameOf(currentWorkspace) }}</span></template>
    <RouterLink v-for="one in workspaces" :key="one.id" :to="there(one.id)" class="dropdown-item" :class="{ current: one.id === currentWorkspace }" active-class="" exact-active-class="" @click.exact="currentWorkspace = one.id">
      <WorkspaceBadge :name="one.name" :badge="one.badge" /><b>{{ one.name }}</b><small>{{ one.flows }} {{ one.flows === 1 ? 'flow' : 'flows' }}</small>
    </RouterLink>
    <RouterLink :to="settingsPageOf(currentWorkspace)" class="dropdown-item"><AppIcon name="cog" /><b>Workspace settings</b><small>The name, badge and connections of this one</small></RouterLink>
    <RouterLink to="/workspaces" class="dropdown-item"><AppIcon name="settings" /><b>Manage workspaces</b><small>All of them, and new ones</small></RouterLink>
  </DropdownMenu>
</template>
