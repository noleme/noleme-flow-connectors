<script setup lang="ts">
import { ref } from 'vue'
import { RouterView } from 'vue-router'
import ResizeHandle from '@/components/ResizeHandle.vue'
import AppHeader from '@/layout/AppHeader.vue'
import ChatPanel from '@/layout/ChatPanel.vue'
import NoAccess from '@/layout/NoAccess.vue'
import { chat, resume } from '@/services/tools/chat'
import { me } from '@/services/tools/me'

const chatWidth = ref(400)
const hasAccess = me.value.home !== null
if (me.value.mayChat)
  resume()
</script>

<template>
  <NoAccess v-if="!hasAccess" />
  <template v-else>
    <AppHeader />
    <div class="app-body">
      <div class="app-page">
        <RouterView v-slot="{ Component, route }">
          <component :is="Component" :key="route.path" />
        </RouterView>
      </div>
      <template v-if="chat.isOpen">
        <ResizeHandle v-model="chatWidth" axis="x" :min="300" label="Width of the assistant" />
        <ChatPanel :style="{ width: `${chatWidth}px` }" />
      </template>
    </div>
  </template>
</template>
