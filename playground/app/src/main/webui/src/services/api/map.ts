import type { Background } from '@/domain/chart'
import { request } from '@/services/api/client'

export const getBackground = () => request<Background>('/api/map')
