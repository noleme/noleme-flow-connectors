import { ref, watch } from 'vue'
import { THEME_NAMES, type Theme } from '@/layout/theme/themes'
import { keep, readKept } from '@/services/tools/kept'

const former = readKept('playground.palette')
const theme = ref<Theme>(THEME_NAMES.find(name => name === former) ?? 'graphite')
const isDark = ref(readKept('playground.theme') === 'dark')

/* index.html does the same before the first drawing */
function apply() {
  document.documentElement.dataset.palette = theme.value
  document.documentElement.dataset.theme = isDark.value ? 'dark' : 'light'
}

apply()
watch([theme, isDark], () => {
  apply()
  keep('playground.palette', theme.value)
  keep('playground.theme', isDark.value ? 'dark' : 'light')
}, { flush: 'sync' })

export const useTheme = () => ({ theme, isDark })
