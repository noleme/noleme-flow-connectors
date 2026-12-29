import type { Component } from 'vue'
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { DEFAULT_WORKSPACE } from '@/domain/workspace'
import KeysPage from '@/pages/access/KeysPage.vue'
import UsersPage from '@/pages/access/UsersPage.vue'
import ActivationsPage from '@/pages/activations/ActivationsPage.vue'
import BlueprintsPage from '@/pages/blueprints/BlueprintsPage.vue'
import FlowPage from '@/pages/flow/FlowPage.vue'
import FlowsPage from '@/pages/flows/FlowsPage.vue'
import ModulePage from '@/pages/modules/ModulePage.vue'
import ModulesPage from '@/pages/modules/ModulesPage.vue'
import WorkspacePage from '@/pages/workspaces/WorkspacePage.vue'
import WorkspacesPage from '@/pages/workspaces/WorkspacesPage.vue'
import { me } from '@/services/tools/me'
import { currentWorkspace, inWorkspace } from '@/services/tools/workspace'

/** A page that each workspace has. `inWorkspace` tells its address. */
const ofEach = (path: string, component: Component): RouteRecordRaw[] => [
  { path, component, props: to => ({ workspace: DEFAULT_WORKSPACE, ...to.params }), meta: { isOfEach: true } },
  { path: `/w/:workspace${path}`, component, props: true, meta: { isOfEach: true } },
]

export const routes: RouteRecordRaw[] = [
  ...ofEach('/', BlueprintsPage),
  ...ofEach('/flows', FlowsPage),
  ...ofEach('/runs', ActivationsPage),
  // A page of its own for each flow: nothing of the former one stays. The flow tells its workspace
  { path: '/flows/:id', component: FlowPage, props: true },
  ...ofEach('/modules', ModulesPage),
  ...ofEach('/modules/:name', ModulePage),
  { path: '/workspaces', component: WorkspacesPage },
  { path: '/workspaces/:id', component: WorkspacePage, props: true },
  { path: '/keys', component: KeysPage },
  { path: '/users', component: UsersPage },
  { path: '/:rest(.*)*', redirect: '/flows' },
]

export const router = createRouter({ history: createWebHistory(), routes })

/* The shortest addresses are those of the default workspace, which not everyone can open */
router.beforeEach(to => {
  const { home } = me.value
  if (to.meta.isOfEach && !to.params.workspace && home && home !== DEFAULT_WORKSPACE)
    return { path: inWorkspace(to.path, home), query: to.query, replace: true }
})

router.afterEach(to => {
  if (to.meta.isOfEach)
    currentWorkspace.value = String(to.params.workspace ?? DEFAULT_WORKSPACE)
})
