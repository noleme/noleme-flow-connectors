<script setup lang="ts">
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { me } from '@/services/tools/me'
</script>

<template>
  <RouterLink to="/keys" class="dropdown-item"><AppIcon name="key" /><b>API keys</b><small>For your scripts and agents</small></RouterLink>
  <RouterLink v-if="me.isAdmin" to="/users" class="dropdown-item"><AppIcon name="people" /><b>Users</b><small>Who signed in, and their roles</small></RouterLink>
  <a href="/logout" class="dropdown-item"><AppIcon name="leave" /><b>Sign out</b><small>{{ me.email ?? me.name }}</small></a>
</template>
