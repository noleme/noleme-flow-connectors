import type { Blueprint } from '@/domain/flow'
import { request } from '@/services/api/client'

export const listBlueprints = () => request<Blueprint[]>('/api/blueprints')
