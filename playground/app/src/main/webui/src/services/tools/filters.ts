import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

/** Whether a text has each of the words that someone looks for. */
export const isFound = (text: string, search: string): boolean => search.toLowerCase().split(/\s+/).every(word => text.toLowerCase().includes(word))

/** What a listing is filtered by. It is in the address of the page, so that a link can set it. */
export function useFilters<K extends string>(keys: K[]) {
  const route = useRoute(), router = useRouter()
  const filters = computed(() => Object.fromEntries(keys.map(key => [key, String(route.query[key] ?? '')])) as Record<K, string>)
  return {
    filters,
    isAny: computed(() => keys.some(key => filters.value[key])),
    set: (key: K, value: string) => router.replace({ query: { ...route.query, [key]: value || undefined } }),
    clear: () => router.replace({ query: { ...route.query, ...Object.fromEntries(keys.map(key => [key, undefined])) } }),
  }
}

/** What a listing is sorted by, as the server names it. */
export interface Sort {
  sort: string
  order: 'ASC' | 'DESC'
}

/** It is in the address too. */
export function useSort(first: Sort) {
  const route = useRoute(), router = useRouter()
  return computed<Sort>({
    get: () => ({ sort: String(route.query.sort ?? first.sort), order: (route.query.order ?? first.order) as Sort['order'] }),
    set: (sort) => { router.replace({ query: { ...route.query, ...sort } }) },
  })
}
