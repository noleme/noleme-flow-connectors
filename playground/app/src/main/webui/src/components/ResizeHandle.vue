<script setup lang="ts">
/** Goes before a panel, and gives it its size. */
const props = defineProps<{ axis: 'x' | 'y'; label: string; min: number }>()
const size = defineModel<number>({ required: true })

const STEP = 24
let from: { at: number; size: number } | null = null

const at = (event: PointerEvent) => props.axis === 'x' ? event.clientX : event.clientY

function resize(wanted: number) {
  /* What is on the other side keeps some room */
  const most = (props.axis === 'x' ? window.innerWidth : window.innerHeight) - 260
  size.value = Math.round(Math.min(Math.max(wanted, props.min), Math.max(most, props.min)))
}

function start(event: PointerEvent) {
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
  from = { at: at(event), size: size.value }
}

function move(event: PointerEvent) {
  if (from)
    resize(from.size + from.at - at(event))
}

function press(event: KeyboardEvent) {
  const [more, less] = props.axis === 'x' ? ['ArrowLeft', 'ArrowRight'] : ['ArrowUp', 'ArrowDown']
  if (event.key !== more && event.key !== less)
    return
  event.preventDefault()
  resize(size.value + (event.key === more ? STEP : -STEP))
}
</script>

<template>
  <div
    class="resize-handle"
    :class="`along-${axis}`"
    role="separator"
    tabindex="0"
    :aria-label="label"
    :aria-orientation="axis === 'x' ? 'vertical' : 'horizontal'"
    :aria-valuenow="size"
    :aria-valuemin="min"
    @pointerdown="start"
    @pointermove="move"
    @pointerup="from = null"
    @pointercancel="from = null"
    @keydown="press"
  />
</template>
