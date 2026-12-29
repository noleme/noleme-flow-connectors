<script setup lang="ts">
import ModuleIcon from '@/components/ModuleIcon.vue'
import { familyOf } from '@/domain/families'
import type { Module, StepType } from '@/domain/flow'
import { SIDE, type Sketch } from '@/pages/blueprints/sketch'

/** Decorative: the words beside it tell what the flow does. */
defineProps<{ sketch: Sketch; types: Map<string, { type: StepType; module: Module }> }>()
const ICON = 22
</script>

<template>
  <svg class="flow-sketch" :viewBox="sketch.viewBox" aria-hidden="true">
    <path v-for="path in sketch.links" :key="path" :d="path" />
    <g v-for="step in sketch.steps" :key="step.name" :class="`of-${familyOf(types.get(step.type)?.type.kind)}`">
      <title>{{ step.name }}: {{ step.type }}</title>
      <rect :x="step.x" :y="step.y" :width="SIDE" :height="SIDE" rx="9" />
      <ModuleIcon :path="types.get(step.type)?.module.pictogram" :x="step.x + (SIDE - ICON) / 2" :y="step.y + (SIDE - ICON) / 2" :width="ICON" :height="ICON" />
    </g>
  </svg>
</template>
