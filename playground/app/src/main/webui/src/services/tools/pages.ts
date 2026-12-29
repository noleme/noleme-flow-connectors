import { computed, ref, watch, type Ref } from 'vue'
import { keep, readKept } from '@/services/tools/kept'

export const PAGE_SIZES = [25, 50, 100, 250]
const KEY = 'playground.page-size'

/** How many rows a page has, in every table. It's kept for the next visit. */
export const pageSize = ref(PAGE_SIZES.find(size => String(size) === readKept(KEY)) ?? PAGE_SIZES[0]!)
watch(pageSize, size => keep(KEY, String(size)))

/** For a table that has all its rows already. One that the server has the rows of asks it for each page. */
export function usePages<T>(rows: Ref<T[]>) {
  const page = ref(1)
  const before = computed(() => (page.value - 1) * pageSize.value)
  return { page, before, shown: computed(() => rows.value.slice(before.value, before.value + pageSize.value)) }
}
