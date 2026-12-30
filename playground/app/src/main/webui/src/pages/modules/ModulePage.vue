<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import SettingList from '@/components/SettingList.vue'
import TypeCards from '@/components/TypeCards.vue'
import { errorText } from '@/services/api/client'
import { listModules } from '@/services/api/flows'
import { useAsync } from '@/services/tools/useAsync'
import { useTitle } from '@/services/tools/useTitle'
import { inWorkspace } from '@/services/tools/workspace'

const props = defineProps<{ workspace: string; name: string }>()
useTitle(() => props.name)
const { data: modules, error, run: load } = useAsync(() => listModules(props.workspace))
const module = computed(() => modules.value?.find(one => one.name === props.name))
onMounted(load)
</script>

<template>
  <main class="main">
    <p><RouterLink :to="inWorkspace('/modules', workspace)" class="table-link">All modules</RouterLink></p>
    <p v-if="error" class="form-error" role="alert">{{ errorText(error) }}</p>
    <template v-if="module">
      <div class="page-head">
        <h1 class="page-title module-title"><ModuleIcon :path="module.pictogram" />{{ module.name }}</h1>
        <MarkdownText :text="module.description" class="page-desc" />
      </div>
      <section v-if="module.connection" class="module-part">
        <h2><AppIcon name="plug" />Connection <small><MarkdownText :text="module.connection.description" is-line /></small></h2>
        <div class="module-box"><SettingList :schema="module.connection.settings" /></div>
      </section>
      <section v-if="module.wrappers.length" class="module-part">
        <h2><AppIcon name="around" />Wrappers <small>go around a step of any module</small></h2>
        <div class="types are-open">
          <article v-for="one in module.wrappers" :key="one.wrapper" class="type">
            <h3>{{ one.wrapper }}</h3>
            <p><MarkdownText :text="one.description" is-line /></p>
            <SettingList :schema="one.settings" />
          </article>
        </div>
      </section>
      <TypeCards v-if="module.types.length" :types="module.types" />
    </template>
    <p v-else-if="modules" class="panel-empty">There is no module named {{ name }}.</p>
  </main>
</template>
