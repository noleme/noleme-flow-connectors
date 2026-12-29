<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useTemplateRef } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import KindIcon from '@/components/KindIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import type { Module, StepType } from '@/domain/flow'
import { groupsOf, type Adding } from '@/pages/flow/model/adding'
import type { Frame } from '@/pages/flow/model/around'
import { FAMILY_NAMES, familyOf } from '@/domain/families'
import { isFound } from '@/services/tools/filters'

/** @property frames what can go around the step that was pointed at */
const props = defineProps<{ modules: Module[]; frames: Frame[]; adding: Adding }>()
const emit = defineEmits<{ add: [type: StepType]; frame: [id: string]; close: [] }>()

const search = ref('')
const isSearch = computed(() => search.value.trim() !== '')
/* Under no module: what was looked for, or what goes around a step */
const isFlat = computed(() => isSearch.value || props.adding.isAround === true)
const groups = computed(() => props.adding.isAround ? [] : groupsOf(props.modules, search.value).filter(group => group.types.length))
const around = computed(() => props.frames.filter(frame => isFound(`${frame.id} ${frame.name} ${frame.description}`, search.value)))
/* A search is for a step first: "all" is in "calls the step again" too */
const sections = computed(() => {
  const steps = groups.value.map(group => ({ ...group, frames: [] as Frame[] }))
  const own = around.value.length ? [{ module: null, types: [], frames: around.value }] : []
  return isSearch.value ? [...steps, ...own] : [...own, ...steps]
})
const title = computed(() => {
  const { after, link, isAround } = props.adding
  if (isAround)
    return `Wrap ${after}`
  if (link)
    return link.isOutput ? `Link ${link.step} to a new step` : `Link a new step to ${link.step}`
  return after ? `Add a step after ${after}` : 'Add a step'
})
const box = useTemplateRef<HTMLElement>('box')
const field = useTemplateRef<HTMLInputElement>('field')
const place = ref({ left: '0px', top: '0px' })

/** Up and down go through what is shown, from the search field on. */
function press(event: KeyboardEvent) {
  if (event.key === 'Escape')
    return emit('close')
  if (event.key === 'Enter' && event.target === field.value) {
    const first = groups.value[0]?.types[0]?.type
    if (isSearch.value && first)
      emit('add', first)
    else if (isSearch.value && around.value[0])
      emit('frame', around.value[0].id)
    return
  }
  if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp')
    return
  event.preventDefault()
  const all = [field.value!, ...box.value!.querySelectorAll<HTMLElement>('summary, .menu-type')].filter(one => one.checkVisibility())
  const next = all.indexOf(document.activeElement as HTMLElement) + (event.key === 'ArrowDown' ? 1 : -1)
  all[Math.min(Math.max(next, 0), all.length - 1)]?.focus()
}

const leave = (event: PointerEvent) => {
  if (!box.value?.contains(event.target as Node))
    emit('close')
}

onMounted(async () => {
  document.addEventListener('pointerdown', leave, true)
  await nextTick()
  const { offsetWidth, offsetHeight } = box.value!
  place.value = {
    left: `${Math.max(8, Math.min(props.adding.x, window.innerWidth - offsetWidth - 8))}px`,
    top: `${Math.max(8, Math.min(props.adding.y, window.innerHeight - offsetHeight - 8))}px`,
  }
  field.value!.focus()
})
onBeforeUnmount(() => document.removeEventListener('pointerdown', leave, true))
</script>

<template>
  <div ref="box" class="menu" :class="{ around: adding.isAround }" role="dialog" :aria-label="title" :style="place" @keydown="press" @contextmenu.prevent>
    <h2>{{ title }}</h2>
    <input ref="field" v-model="search" type="search" placeholder="Search" aria-label="Search" />
    <div class="menu-types">
      <component :is="isFlat ? 'div' : 'details'" v-for="{ module: of, types, frames: some } in sections" :key="of?.name ?? (some.length ? ' around' : ' found')" name="module">
        <summary v-if="!isFlat && of"><ModuleIcon :path="of.pictogram" />{{ of.name }} <span>{{ types.length }}</span></summary>
        <summary v-else-if="!isFlat"><AppIcon name="around" />wrap {{ adding.after }} <span>{{ some.length }}</span></summary>
        <button v-for="{ type, module } in types" :key="type.type" type="button" class="menu-type" :class="`of-${familyOf(type.kind)}`" @click="emit('add', type)">
          <i /><b><ModuleIcon v-if="!of" :path="module.pictogram" />{{ type.type }}</b> <span><KindIcon :kind="type.kind" />{{ FAMILY_NAMES[familyOf(type.kind)].split(':')[0] }}</span>
          <small><MarkdownText :text="type.description" is-line /></small>
        </button>
        <button v-for="frame in some" :key="frame.id" type="button" class="menu-type" @click="emit('frame', frame.id)">
          <i /><b><ModuleIcon :path="frame.pictogram" />{{ frame.name }}</b> <span>{{ isSearch && !adding.isAround ? `wraps ${adding.after}` : '' }}</span>
          <small><MarkdownText :text="frame.description" is-line /></small>
        </button>
      </component>
      <p v-if="!sections.length" class="panel-empty">{{ isSearch ? 'Nothing matches.' : 'No step type fits there.' }}</p>
    </div>
  </div>
</template>
