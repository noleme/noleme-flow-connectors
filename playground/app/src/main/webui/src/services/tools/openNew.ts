import type { Router } from 'vue-router'
import { UNTITLED } from '@/domain/flow'
import { openFlow } from '@/services/api/flows'

/**
 * Goes to a new flow, which gets its name when it is saved.
 *
 * @param isOffered whether its text can be had again with a click: if nothing is done with it, it goes when its page is left
 */
export async function openNew(router: Router, workspace: string, yaml: string, title: string, isOffered: boolean) {
  const flow = await openFlow(workspace, title.trim().slice(0, 80) || UNTITLED, yaml)
  await router.push({ path: `/flows/${flow.id}`, state: { isOffered } })
}
