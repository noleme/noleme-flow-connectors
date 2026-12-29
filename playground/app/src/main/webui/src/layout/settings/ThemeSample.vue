<script setup lang="ts">
import AppIcon from '@/components/AppIcon.vue'
import StatePill from '@/components/StatePill.vue'
import type { Theme } from '@/layout/theme/themes'

/** A still picture of the application, with its own classes: whatever changes there changes here. */
defineProps<{ name: Theme; isDark: boolean }>()

const STEPS = [
  { name: 'orders', type: 'shop.make-orders', look: 'of-stream', left: 20, top: 56 },
  { name: 'rates', type: 'shop.rates', look: 'of-input', left: 20, top: 164 },
  { name: 'in-euros', type: 'shop.convert', look: 'of-join selected', left: 236, top: 56 },
  { name: 'checked', type: 'shop.check-orders', look: 'of-slice', left: 236, top: 164 },
  { name: 'report', type: 'flow.collect', look: 'of-data wrong', left: 452, top: 56 },
  { name: 'opened', type: 'commons.open', look: 'of-open', left: 452, top: 164 },
]
</script>

<template>
  <div class="theme-sample" :data-palette="name" :data-theme="isDark ? 'dark' : 'light'" inert>
    <div class="header">
      <span class="header-home"><img src="/favicon.svg" alt="" class="header-logo" /><span class="header-name">Flow playground</span></span>
      <span class="header-nav"><span class="header-nav-link current">Flows</span><span class="header-nav-link">Runs</span></span>
    </div>
    <div class="flow-bar">
      <h1>orders-in-euros</h1>
      <span class="flow-version">version 3</span>
      <button type="button" class="btn-reset"><AppIcon name="save" />Save</button>
      <button type="button" class="btn-go flow-run"><AppIcon name="run" />Run</button>
    </div>
    <div class="flow-work">
      <div class="theme-canvas">
        <svg><path d="M210 120h26" class="near" /><path d="M210 228c18 0 8-108 26-108" class="near" /><path d="M426 120h26" class="near" /></svg>
        <div v-for="step in STEPS" :key="step.name" class="step" :class="step.look" :style="{ left: `${step.left}px`, top: `${step.top}px` }">
          <div class="step-title"><b>{{ step.name }}</b><span>{{ step.type }}</span></div>
          <div class="step-ports"><span>value</span></div>
        </div>
      </div>
      <div class="flow-side">
        <div class="flow-tabs"><span class="flow-tab" aria-pressed="true">Step</span><span class="flow-tab">YAML</span></div>
        <div class="step-panel">
          <label class="setting"><span class="setting-title">currency</span><input type="text" value="EUR" /><span class="setting-words">What the amounts are turned into</span></label>
          <button type="button" class="btn-danger"><AppIcon name="remove" />Remove this step</button>
        </div>
      </div>
    </div>
    <div class="theme-foot">
      <pre><span class="yaml-comment"># What to convert</span>
<span class="yaml-key">in-euros</span>:
  <span class="yaml-key">type</span>: shop.convert
  <span class="yaml-key">config</span>: { <span class="yaml-key">currency</span>: <span class="yaml-text">"EUR"</span> }</pre>
      <div><StatePill state="QUEUED" /> <StatePill state="RUNNING" /> <StatePill state="SUCCEEDED" /> <StatePill state="FAILED" /></div>
    </div>
  </div>
</template>
