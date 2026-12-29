<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import KindIcon from '@/components/KindIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import SettingList from '@/components/SettingList.vue'
import { byFamily, FAMILY_NAMES, familyOf, shortType, type Family } from '@/domain/families'
import type { StepType } from '@/domain/flow'
import { isFound } from '@/services/tools/filters'

const props = defineProps<{ types: StepType[] }>()
const search = ref('')
/** The one whose settings show. */
const opened = shallowRef<StepType | null>(null)
const families = computed(() => byFamily(props.types.filter(type => isFound(`${type.type} ${type.description}`, search.value))))

/** `Slice`, and what that is. */
const nameOf = (family: Family) => {
  const [name, words] = FAMILY_NAMES[family].split(': ')
  return [name![0]!.toUpperCase() + name!.slice(1), words]
}
const ports = (all: { name: string; type: string }[]) =>
  all.map(port => port.name === 'value' ? shortType(port.type) : `${port.name}: ${shortType(port.type)}`).join(', ') || 'nothing'
const settingsOf = (type: StepType) => Object.keys(type.settings.properties ?? {})
</script>

<template>
  <input v-if="types.length > 6" v-model="search" type="search" class="types-search" placeholder="Search the steps" aria-label="Search the steps" />
  <section v-for="{ family, all } in families" :key="family" class="module-part" :class="`of-${family}`">
    <h2><KindIcon v-for="kind in new Set(all.map(type => type.kind))" :key="kind" :kind="kind" />{{ nameOf(family)[0] }} <small>{{ nameOf(family)[1] }}</small></h2>
    <div class="types">
      <button v-for="type in all" :key="type.type" type="button" class="type" aria-haspopup="dialog" @click="opened = type">
        <b><KindIcon :kind="type.kind" />{{ type.type }}</b>
        <MarkdownText :text="type.description" is-line class="type-words" />
        <span class="type-ports">{{ ports(type.inputs) }} → {{ ports(type.outputs) }}</span>
        <span class="type-ports">{{ settingsOf(type).length ? `Settings: ${settingsOf(type).join(', ')}` : 'No settings' }}</span>
      </button>
    </div>
  </section>
  <p v-if="!families.length" class="panel-empty">No step matches.</p>

  <AppDialog v-if="opened" :title="opened.type" :words="FAMILY_NAMES[familyOf(opened.kind)]" @close="opened = null">
    <div class="type-told">
      <MarkdownText :text="opened.description" />
      <dl class="setting-list">
        <dt>Takes</dt><dd>{{ ports(opened.inputs) }}</dd>
        <dt>Gives</dt><dd>{{ ports(opened.outputs) }}</dd>
        <template v-if="opened.connection"><dt>Connection</dt><dd>{{ opened.connection }}</dd></template>
      </dl>
      <template v-if="settingsOf(opened).length"><h3>Settings</h3><SettingList :schema="opened.settings" /></template>
    </div>
  </AppDialog>
</template>
