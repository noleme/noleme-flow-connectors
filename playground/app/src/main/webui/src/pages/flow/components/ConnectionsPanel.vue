<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import DropdownMenu from '@/components/DropdownMenu.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import NameField from '@/components/NameField.vue'
import SettingValue from '@/components/SettingValue.vue'
import type { Connection, ConnectionType, Module, Reachable } from '@/domain/flow'
import { DEFAULT_WORKSPACE } from '@/domain/workspace'
import SettingField from '@/pages/flow/components/SettingField.vue'
import { freeName, whyNotNamed, type Path } from '@/pages/flow/model/edit'
import { blank, titleOf } from '@/pages/flow/model/settings'
import { nameOf, settingsPageOf } from '@/services/tools/workspace'

/** Where steps read and write: what this flow or this workspace defines can be changed, and what it shares with others is shown. */
const props = defineProps<{ owner: 'flow' | 'workspace'; workspace: string; own: Record<string, Connection>; reachable: Reachable[]; modules: Module[]; isEditable: boolean }>()
const emit = defineEmits<{
  add: [name: string, type: string, config: Record<string, unknown>]
  remove: [name: string]
  rename: [from: string, to: string]
  set: [name: string, path: Path, value: unknown]
}>()

const others = computed(() => props.reachable.filter(one => !Object.hasOwn(props.own, one.name)))
const groups = computed(() => [
  { title: 'Shared in this workspace', connections: others.value.filter(one => one.scope === 'WORKSPACE'), from: props.workspace },
  { title: 'Shared with all workspaces', connections: others.value.filter(one => one.scope === 'EVERYWHERE'), from: DEFAULT_WORKSPACE },
  { title: 'Provisioned', connections: others.value.filter(one => one.scope === 'PROVISIONED'), from: '' },
].filter(group => group.connections.length))
const offered = computed(() => props.modules.flatMap(({ pictogram, connection }) => connection ? [{ ...connection, pictogram }] : []))
const typeOf = (connection: { type?: string | null }) => offered.value.find(one => one.type === connection.type)
/* What else it could have */
const leftOut = (connection: Reachable) => Object.keys(typeOf(connection)?.settings.properties ?? {}).filter(key => !Object.hasOwn(connection.config ?? {}, key)).map(titleOf)
const problemsOf = (name: string) => props.reachable.find(one => one.name === name)?.problems ?? []
/* Those of a setting are next to it */
const othersOf = (name: string) => problemsOf(name).filter(({ setting }) => !setting || !Object.hasOwn(typeOf(props.own[name]!)?.settings.properties ?? {}, setting.split(/[.[]/)[0]!))

function add(type: ConnectionType) {
  const name = freeName(`my-${type.type}`, name => Object.hasOwn(props.own, name) || others.value.some(one => one.name === name))
  emit('add', name, type.type, blank({ type: 'object', ...type.settings }) as Record<string, unknown>)
}

const refusal = ref({ name: '', message: '' })
function rename(name: string, to: string) {
  const message = to === name ? '' : whyNotNamed(to, props.own, `This ${props.owner} already has a connection named ${to}`)
  refusal.value = { name, message }
  if (!message && to !== name)
    emit('rename', name, to)
}
</script>

<template>
  <div class="step-panel">
    <h3>{{ owner === 'workspace' && workspace === DEFAULT_WORKSPACE ? 'Shared with all workspaces' : `Owned by this ${owner}` }}</h3>
    <p v-if="!Object.keys(own).length" class="setting-words">None yet. Connections you add here are available to {{ owner === 'flow' ? 'this flow only' : workspace === DEFAULT_WORKSPACE ? 'flows in every workspace' : 'flows in this workspace' }}, and replace shared ones with the same name.</p>
    <div v-if="Object.keys(own).length" class="connections">
      <section v-for="(connection, name) in own" :key="name" class="connection" :aria-label="`Connection ${name}`">
        <h4><ModuleIcon :path="typeOf(connection)?.pictogram" />{{ connection.type ?? 'No type' }} <small>{{ typeOf(connection)?.description }}</small></h4>
        <div class="setting" :class="{ wrong: refusal.name === name && refusal.message }">
          <label><span class="setting-title">name</span><NameField :disabled="!isEditable" :value="String(name)" @change="to => rename(String(name), to)" /></label>
          <p v-if="refusal.name === name && refusal.message" class="setting-wrong" role="alert">{{ refusal.message }}</p>
        </div>
        <p v-for="problem in othersOf(String(name))" :key="`${problem.setting} ${problem.message}`" class="setting-wrong">{{ problem.setting }} {{ problem.message }}</p>
        <SettingField
          v-for="(setting, key) in typeOf(connection)?.settings.properties" :key="key" :path="[String(key)]" :schema="setting" :value="connection.config?.[key]"
          :is-required="typeOf(connection)?.settings.required?.includes(String(key)) ?? false" :problems="problemsOf(String(name))" :is-editable="isEditable" @set="(path, value) => emit('set', String(name), path, value)"
        />
        <button type="button" class="btn-danger" :disabled="!isEditable" @click="emit('remove', String(name))"><AppIcon name="remove" />Remove this connection</button>
      </section>
    </div>
    <DropdownMenu :is-disabled="!isEditable">
      <template #label><AppIcon name="add" />Add a connection</template>
      <button v-for="type in offered" :key="type.type" type="button" class="dropdown-item" @click="add(type)"><ModuleIcon :path="type.pictogram" /><b>{{ type.type }}</b><small>{{ type.description }}</small></button>
    </DropdownMenu>

    <details v-for="group in groups" :key="group.title" open class="step-panel-more">
      <summary><AppIcon v-if="!group.from" name="lock" />{{ group.title }} <small>{{ group.connections.length }}</small></summary>
      <div class="connections">
        <section v-for="connection in group.connections" :key="connection.name" class="connection" :aria-label="`Shared connection ${connection.name}`">
          <h4><ModuleIcon :path="typeOf(connection)?.pictogram" />{{ connection.name }} <small>{{ connection.type }}</small></h4>
          <SettingValue v-if="connection.config" :value="connection.config" />
          <p v-if="leftOut(connection).length" class="setting-words">Not set: {{ leftOut(connection).join(', ') }}</p>
          <p v-for="problem in connection.problems" :key="`${problem.setting} ${problem.message}`" class="setting-wrong">{{ problem.setting }} {{ problem.message }}</p>
        </section>
      </div>
      <p v-if="group.from" class="setting-words">Defined in the workspace <RouterLink :to="settingsPageOf(group.from)">{{ nameOf(group.from) }}</RouterLink>.</p>
      <p v-else class="setting-words">Available in every workspace, and set in the application's configuration, under <code>playground.connections</code>. To use another one here, add a connection with the same name.</p>
    </details>
    <p class="setting-words">Connections store only the name of a secret, never its value. For a secret named <code>SHOP_PASSWORD</code>, set the environment variable <code>PLAYGROUND_SECRET_SHOP_PASSWORD</code> or create the file <code>secrets/SHOP_PASSWORD</code>.</p>
  </div>
</template>
