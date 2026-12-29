import countries from '@/assets/borders/countries.json?url'
import departments from '@/assets/borders/french-departments.json?url'
import { areasIn, type Area } from '@/components/chart/maps'
import type { Background, Borders } from '@/domain/chart'
import { request } from '@/services/api/client'

export const getBackground = () => request<Background>('/api/map')

const FILES: Record<Borders, string> = { COUNTRIES: countries, FRENCH_DEPARTMENTS: departments }
const read = new Map<Borders, Promise<Area[]>>()

/** They come with the page, and are read once. */
export function getAreas(borders: Borders): Promise<Area[]> {
  const asked = read.get(borders) ?? fetch(FILES[borders]).then(async answer => {
    if (!answer.ok)
      throw new Error(`The borders aren't there (${answer.status})`)
    return areasIn(await answer.json())
  })
  read.set(borders, asked)
  asked.catch(() => read.delete(borders))
  return asked
}
