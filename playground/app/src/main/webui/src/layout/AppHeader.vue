<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import DropdownMenu from '@/components/DropdownMenu.vue'
import PersonLinks from '@/layout/PersonLinks.vue'
import SettingsPanel from '@/layout/settings/SettingsPanel.vue'
import { useTheme } from '@/layout/theme/useTheme'
import WorkspaceSwitcher from '@/layout/WorkspaceSwitcher.vue'
import { chat } from '@/services/tools/chat'
import { me, WHY_NOT_CHAT } from '@/services/tools/me'
import { inWorkspace } from '@/services/tools/workspace'

const { isDark } = useTheme()
const route = useRoute()
const isSettings = ref(false)
const pages = computed(() => [['/', 'Blueprints'], ['/flows', 'Flows'], ['/runs', 'Runs'], ['/modules', 'Modules']].map(([path, name]) => ({ path: inWorkspace(path!), name })))
/* A flow has the same address in any workspace */
const isCurrent = (path: string) => path === inWorkspace('/') ? route.path === path : route.path.startsWith(path) || (path.endsWith('/flows') && route.path.startsWith('/flows'))
</script>

<template>
  <header class="header">
    <RouterLink :to="inWorkspace('/')" class="header-home">
      <img src="/favicon.svg" alt="" class="header-logo" />
      <span class="header-name">Flow playground</span>
    </RouterLink>
    <WorkspaceSwitcher />
    <nav class="header-nav" aria-label="Pages">
      <RouterLink v-for="page in pages" :key="page.name" :to="page.path" class="header-nav-link" :class="{ current: isCurrent(page.path) }">{{ page.name }}</RouterLink>
    </nav>
    <div class="header-tools">
      <button class="header-tool" type="button" aria-label="Assistant" :title="me.mayChat ? 'Assistant' : WHY_NOT_CHAT" :disabled="!me.mayChat" :aria-pressed="chat.isOpen" @click="chat.isOpen = !chat.isOpen"><AppIcon name="chat" /></button>
      <button class="header-tool in-menu" type="button" aria-label="Dark mode" title="Light or dark" :aria-pressed="isDark" @click="isDark = !isDark"><AppIcon :name="isDark ? 'sun' : 'moon'" /></button>
      <button class="header-tool in-menu" type="button" aria-label="Settings" title="Settings" aria-haspopup="dialog" @click="isSettings = true"><AppIcon name="settings" /></button>
      <DropdownMenu v-if="me.isLogin" class="header-person in-menu">
        <template #label><AppIcon name="person" /><span class="sr-only">Signed in as</span><span class="header-person-name">{{ me.name }}</span></template>
        <PersonLinks />
      </DropdownMenu>
      <DropdownMenu class="header-menu">
        <template #label><AppIcon name="menu" /><span class="sr-only">Menu</span></template>
        <RouterLink v-for="page in pages" :key="page.name" :to="page.path" class="dropdown-item" :class="{ current: isCurrent(page.path) }"><b>{{ page.name }}</b></RouterLink>
        <hr />
        <button type="button" class="dropdown-item" @click="isDark = !isDark"><AppIcon :name="isDark ? 'sun' : 'moon'" /><b>{{ isDark ? 'Light mode' : 'Dark mode' }}</b></button>
        <button type="button" class="dropdown-item" aria-haspopup="dialog" @click="isSettings = true"><AppIcon name="settings" /><b>Settings</b></button>
        <PersonLinks v-if="me.isLogin" />
      </DropdownMenu>
    </div>
    <SettingsPanel v-if="isSettings" @close="isSettings = false" />
  </header>
</template>
