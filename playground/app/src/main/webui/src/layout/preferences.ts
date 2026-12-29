import { watch } from 'vue'
import { THEME_NAMES } from '@/layout/theme/themes'
import { useTheme } from '@/layout/theme/useTheme'
import { savePreferences } from '@/services/api/people'
import { TOOL_NAMES, tool } from '@/services/tools/commands'
import { me } from '@/services/tools/me'
import { PAGE_SIZES, pageSize } from '@/services/tools/pages'

/** Takes what they chose, in this browser or in another, and tells the server what they choose next. Without a login, only the browser keeps it. */
export function followPreferences() {
  const { id, preferences } = me.value
  if (!id)
    return
  const { theme, isDark } = useTheme()
  if (preferences) {
    theme.value = THEME_NAMES.find(name => name === preferences.theme) ?? theme.value
    isDark.value = preferences.isDark
    pageSize.value = PAGE_SIZES.find(size => size === preferences.pageSize) ?? pageSize.value
    tool.value = TOOL_NAMES.find(name => name === preferences.tool) ?? tool.value
  }
  /* One after the other: the last choice is the one that stays */
  let saving: Promise<void> = Promise.resolve()
  const save = () => { saving = saving.then(() => savePreferences({ theme: theme.value, isDark: isDark.value, pageSize: pageSize.value, tool: tool.value })).catch(() => {}) }
  watch([theme, isDark, pageSize, tool], save)
  /* What the browser had until now becomes theirs */
  if (!preferences)
    save()
}
