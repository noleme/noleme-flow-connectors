import { onBeforeUnmount, reactive, ref } from 'vue'

/** A phone, whichever way it is held. The same as in flow.css. */
const SMALL = '(max-width: 700px), (max-height: 500px)'

/** Which of the panels around the graph are open. A small window has room for one at most, and starts with the graph alone. */
export function usePanels() {
  const query = window.matchMedia?.(SMALL)
  const isSmall = ref(query?.matches ?? false)
  const isOpen = reactive({ side: !isSmall.value, panel: !isSmall.value })

  function show(one: 'side' | 'panel') {
    if (isSmall.value)
      isOpen.side = isOpen.panel = false
    isOpen[one] = true
  }

  function follow() {
    isSmall.value = query!.matches
    isOpen.side = isOpen.panel = !isSmall.value
  }
  query?.addEventListener('change', follow)
  onBeforeUnmount(() => query?.removeEventListener('change', follow))

  return { isSmall, isOpen, show }
}
