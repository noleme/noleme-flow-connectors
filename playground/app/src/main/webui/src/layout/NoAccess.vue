<script setup lang="ts">
import { computed } from 'vue'
import KeysPage from '@/pages/access/KeysPage.vue'
import { me } from '@/services/tools/me'

/** For someone who signed in, and can't look at any workspace. */
const isCaller = computed(() => Object.keys(me.value.roles).length > 0)
</script>

<template>
  <main class="main">
    <div class="page-head">
      <h1 class="page-title">{{ isCaller ? 'You can only call APIs' : 'You have no access yet' }}</h1>
      <p class="page-desc">You are signed in as {{ me.name }}<template v-if="me.email && me.email !== me.name"> ({{ me.email }})</template>. <template v-if="isCaller">Your scripts can call the flows that are APIs, with one of the keys below. To see the flows, ask</template><template v-else>Ask</template> an admin of this playground to add you to a workspace, then load this page again.</p>
    </div>
    <p><a href="/logout" class="btn-reset">Sign out</a></p>
  </main>
  <KeysPage v-if="isCaller" />
</template>
