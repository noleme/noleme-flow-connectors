import { watchEffect } from 'vue'

/** What the browser calls the page: the application, then what is open in it. Each page of the router tells its own. */
export const useTitle = (open: () => string) => watchEffect(() => {
  document.title = `Flow playground · ${open()}`
})
