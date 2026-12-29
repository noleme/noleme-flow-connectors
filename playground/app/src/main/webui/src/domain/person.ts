/** Each one has what the earlier ones have. */
export type Role = 'CALLER' | 'VIEWER' | 'OPERATOR' | 'ADMIN'

export const ROLES: Record<Role, string> = { CALLER: 'Caller', VIEWER: 'Viewer', OPERATOR: 'Operator', ADMIN: 'Admin' }

const RANKS = Object.keys(ROLES) as Role[]
/** Without a role, they have less than any. */
export const isAtLeast = (role: Role | null | undefined, least: Role) => role != null && RANKS.indexOf(role) >= RANKS.indexOf(least)

/** What someone chose for themselves, whatever browser they use. */
export interface Preferences {
  theme: string
  isDark: boolean
  /** How many rows a table shows. */
  pageSize: number
  /** The one that examples of requests are for. null for someone who chose before there were several. */
  tool: string | null
}

/** Who has the page open. */
export interface Me {
  /** Without a login, nobody has a name, and everyone is an admin. */
  isLogin: boolean
  /** null without a login. */
  id: string | null
  name: string
  email: string | null
  /** In all workspaces. */
  isAdmin: boolean
  /** Whether the assistant is for them: the demo isn't enough. */
  mayChat: boolean
  /** Otherwise, by the id of each workspace that they can open. */
  roles: Record<string, Role>
  /** The workspace to start from. null for someone who can't open any. */
  home: string | null
  /** null as long as they chose nothing. */
  preferences: Preferences | null
}

export interface Member {
  id: string
  name: string
  email: string | null
  /** In the workspace that was asked about. */
  role: Role | null
}

/** Someone who signed in, as the admins of the playground see them. */
export interface User {
  id: string
  name: string
  email: string | null
  /** What the identity provider or the configuration gave them, when they last came. */
  role: Role | null
  /** What an admin gave them here. The higher of both counts. */
  given: { role: Role; by: string; at: string } | null
  /** By the id of each workspace where they were given one. */
  workspaces: Record<string, Role>
  firstSeen: string
  lastSeen: string
  isYou: boolean
}

/** What a script or an agent brings in place of signing in. */
export interface ApiKey {
  id: string
  name: string
  owner: string
  /** The highest that it has anywhere. */
  role: Role
  /** The only one that it's for. null for all those of its owner. */
  workspace: string | null
  madeAt: string
  expiresAt: string
  usedAt: string | null
}
