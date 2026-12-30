<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import type { Blueprint } from '@/domain/flow'
import { readFlow } from '@/pages/flow/model/edit'
import FlowSketch from '@/pages/blueprints/FlowSketch.vue'
import { sketchOf } from '@/pages/blueprints/sketch'
import { errorText } from '@/services/api/client'
import { listBlueprints } from '@/services/api/blueprints'
import { listModules } from '@/services/api/flows'
import { mayChange, WHY_NOT_CHANGE } from '@/services/tools/me'
import { openNew } from '@/services/tools/openNew'
import { useAsync } from '@/services/tools/useAsync'
import { useAttempt } from '@/services/tools/useAttempt'
import { useTitle } from '@/services/tools/useTitle'
import { inWorkspace, nameOf, workspaces } from '@/services/tools/workspace'

const props = defineProps<{ workspace: string }>()
useTitle(() => 'Blueprints')
const router = useRouter()
const { data: blueprints, error, run: load } = useAsync(listBlueprints)
const { data: modules, error: modulesError, run: loadModules } = useAsync(() => listModules(props.workspace))
const types = computed(() => new Map((modules.value ?? []).flatMap(module => module.types.map(type => [type.type, { type, module }]))))
const cards = computed(() => (blueprints.value ?? []).map(blueprint => {
  const definition = readFlow(blueprint.yaml) ?? {}
  const sketch = sketchOf(definition)
  return { blueprint, sketch, description: definition.description, modules: [...new Set(sketch.steps.flatMap(step => types.value.get(step.type)?.module ?? []))] }
}))

/** The workspace of the samples, which isn't always there. */
const DEMO = 'demo'
const hasDemo = computed(() => workspaces.value.some(one => one.id === DEMO && one.isDemo))

const { refused, isBusy, attempt } = useAttempt()
/** Nothing to fill in: it can run at once, and saving it asks for its name. */
const use = (blueprint: Blueprint) => attempt(() => openNew(router, props.workspace, blueprint.yaml, blueprint.name, true))

onMounted(() => Promise.all([load(), loadModules()]))
</script>

<template>
  <main class="main">
    <div class="page-head">
      <h1 class="page-title">Blueprints</h1>
      <p class="page-desc">Ready-made flows for common data tasks.
        Their databases, tables, files and APIs are only samples: put your own in their place.
        <template v-if="hasDemo">To try flows that already work, open the workspace <RouterLink :to="inWorkspace('/flows', DEMO)">{{ nameOf(DEMO) }}</RouterLink>.</template>
      </p>
    </div>
    <p v-if="refused || error || modulesError" class="form-error" role="alert">{{ refused || errorText(error ?? modulesError) }}</p>

    <div v-if="modules" class="blueprints">
      <article v-for="{ blueprint, sketch, description, modules: used } in cards" :key="blueprint.name" class="blueprint">
        <FlowSketch :sketch="sketch" :types="types" />
        <h2>{{ blueprint.title }}</h2>
        <p>{{ description }}</p>
        <div class="blueprint-end">
          <ul aria-label="Modules">
            <li v-for="module in used" :key="module.name"><ModuleIcon :path="module.pictogram" />{{ module.name }}</li>
          </ul>
          <button type="button" class="btn-reset" :aria-label="`Use it: ${blueprint.title}`" :disabled="isBusy || !mayChange" :title="mayChange ? '' : WHY_NOT_CHANGE" @click="use(blueprint)"><AppIcon name="add" />Use it</button>
        </div>
      </article>
    </div>
  </main>
</template>
