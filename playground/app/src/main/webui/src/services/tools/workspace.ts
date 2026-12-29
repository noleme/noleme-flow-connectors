import { ref, shallowRef } from 'vue'
import { DEFAULT_WORKSPACE, type Workspace } from '@/domain/workspace'
import { listWorkspaces } from '@/services/api/workspaces'

/** The id of the one of the last page that was in one. */
export const currentWorkspace = ref(DEFAULT_WORKSPACE)

/** As they were when they were last asked for. */
export const workspaces = shallowRef<Workspace[]>([])

export async function loadWorkspaces() {
  workspaces.value = await listWorkspaces()
}

const find = (id: string) => workspaces.value.find(one => one.id === id)
export const nameOf = (id: string) => find(id)?.name ?? id
export const badgeOf = (id: string) => find(id)?.badge

/** The address of a page that each workspace has, such as `/flows`: the default one has the shortest. */
export const inWorkspace = (path: string, id: string = currentWorkspace.value) => id === DEFAULT_WORKSPACE ? path : `/w/${encodeURIComponent(id)}${path === '/' ? '' : path}`

export const settingsPageOf = (id: string) => `/workspaces/${encodeURIComponent(id)}`
