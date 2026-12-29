<script setup lang="ts">
import AppDialog from '@/components/AppDialog.vue'
import ThemeSample from '@/layout/settings/ThemeSample.vue'
import { THEMES, type Theme } from '@/layout/theme/themes'
import { useTheme } from '@/layout/theme/useTheme'

defineEmits<{ close: [] }>()
const { theme, isDark } = useTheme()

function use(name: Theme, dark: boolean) {
  theme.value = name
  isDark.value = dark
}
</script>

<template>
  <AppDialog title="Settings" class="settings" @close="$emit('close')">
    <fieldset class="settings-body">
      <legend>Theme</legend>
      <section v-for="(words, name) in THEMES" :key="name" class="theme-row">
        <h3>{{ name }}</h3>
        <p>{{ words }}</p>
        <!-- Without its "for", a label is for the first button in it, which is one of the sample -->
        <label v-for="dark in [false, true]" :key="`${dark}`" class="theme-mode" :for="`${name}-${dark}`">
          <ThemeSample :name="name" :is-dark="dark" />
          <span><input :id="`${name}-${dark}`" type="radio" name="theme" :checked="theme === name && isDark === dark" :aria-label="`${name}, ${dark ? 'dark' : 'light'}`" @change="use(name, dark)" /> {{ dark ? 'Dark' : 'Light' }}</span>
        </label>
      </section>
    </fieldset>
  </AppDialog>
</template>
