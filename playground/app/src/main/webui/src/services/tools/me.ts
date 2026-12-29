import { computed, shallowRef } from 'vue'
import { isAtLeast, type Me } from '@/domain/person'
import { DEFAULT_WORKSPACE } from '@/domain/workspace'
import { getMe } from '@/services/api/people'
import { currentWorkspace } from '@/services/tools/workspace'

/** The server decides what someone can do. The page only doesn't offer the rest. */
export const me = shallowRef<Me>({ isLogin: false, id: null, name: '', email: null, isAdmin: true, mayChat: true, roles: {}, home: DEFAULT_WORKSPACE, preferences: null })

export const canChange = (workspace: string) => me.value.isAdmin || me.value.roles[workspace] === 'ADMIN'

/** In the workspace of the page. */
export const mayChange = computed(() => canChange(currentWorkspace.value))
/** As it was saved, and when it runs by itself. */
export const mayRun = computed(() => me.value.isAdmin || isAtLeast(me.value.roles[currentWorkspace.value], 'OPERATOR'))
export const WHY_NOT_CHANGE = 'Only an admin of this workspace can change it'
export const WHY_NOT_RUN = 'You can only look at this workspace. To run its flows, you need the role of operator or admin'

export const WHY_NOT_CHAT = 'The assistant is only for people who were given a role. Ask an admin of the playground for one'

/** Before the first page, which depends on it. */
export async function loadMe() {
  /* If the server doesn't answer, nobody is offered what is for admins */
  me.value = { ...me.value, isAdmin: false, mayChat: false }
  me.value = await getMe()
  currentWorkspace.value = me.value.home ?? DEFAULT_WORKSPACE
}
