<script setup lang="ts">
import { onMounted } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import KindIcon from '@/components/KindIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import { byFamily, FAMILY_NAMES, mainKindOf } from '@/domain/families'
import { errorText } from '@/services/api/client'
import { listModules } from '@/services/api/flows'
import { useAsync } from '@/services/tools/useAsync'
import { useTitle } from '@/services/tools/useTitle'
import { inWorkspace } from '@/services/tools/workspace'

const props = defineProps<{ workspace: string }>()
useTitle(() => 'Modules')
const { data: modules, error, run: load } = useAsync(() => listModules(props.workspace))
onMounted(load)

/** The first paragraph is enough to choose one. */
const inShort = (description: string) => description.split(/\n\s*\n/)[0]!
</script>

<template>
  <main class="main">
    <div class="page-head">
      <h1 class="page-title">Modules</h1>
      <p class="page-desc">Browse the steps you can use in your flows. Open a module to see its steps and their settings.</p>
    </div>
    <p v-if="error" class="form-error" role="alert">{{ errorText(error) }}</p>
    <div class="modules">
      <RouterLink v-for="module in modules" :key="module.name" :to="inWorkspace(`/modules/${module.name}`, workspace)" class="module">
        <h2><ModuleIcon :path="module.pictogram" />{{ module.name }}</h2>
        <p><MarkdownText :text="inShort(module.description)" is-line /></p>
        <ul class="module-counts">
          <li v-for="{ family, all } in byFamily(module.types)" :key="family" :class="`of-${family}`" :title="FAMILY_NAMES[family]"><KindIcon :kind="mainKindOf(family)" />{{ all.length }}<span class="sr-only">{{ ` ${FAMILY_NAMES[family]}` }}</span></li>
          <li v-if="module.wrappers.length" title="wrapper: goes around a step"><AppIcon name="around" />{{ module.wrappers.length }}<span class="sr-only">{{ ' wrapper' }}</span></li>
          <li v-if="module.connection" class="module-connection" title="Connects to another system"><AppIcon name="plug" /><span class="sr-only">Connects to another system</span></li>
        </ul>
      </RouterLink>
    </div>
  </main>
</template>
