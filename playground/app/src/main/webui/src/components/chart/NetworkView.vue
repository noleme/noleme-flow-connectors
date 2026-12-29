<script setup lang="ts">
import { select } from 'd3-selection'
import { zoom, zoomIdentity } from 'd3-zoom'
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, triggerRef, useId, useTemplateRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import ChartKey from '@/components/chart/ChartKey.vue'
import ChoiceSwitch from '@/components/ChoiceSwitch.vue'
import { coloringOf } from '@/components/chart/colors'
import { FLATNESS, place, type Placed } from '@/components/chart/layouts'
import { at, between, dotOf, linesOf, namePlace, namesThatFit, viewOf, type Side, type View } from '@/components/chart/lines'
import { isMajor, kindOf, kindsOf, networkOf, radiusOf, shortOf, toldOf, type Point, type Thing, type Tie } from '@/components/chart/network'
import { tipOf } from '@/components/chart/tip'
import { useFrame } from '@/components/chart/useFrame'
import type { Layout, Links, Row } from '@/domain/chart'
import { useTheme } from '@/layout/theme/useTheme'

const props = defineProps<{ chart: Links }>()

const LAYOUTS: Record<Layout, string> = { FREE: 'Free', LEVELS: 'Levels', CIRCLES: 'Circles' }
/** In milliseconds. Past some number of things, no one could follow them. */
const [MOVE, MOST_MOVING] = [400, 300]
/** About what the levels leave free, on both sides. */
const MARGINS = { x: 240, y: 60 }

const { isDark } = useTheme()
const round = useId()
const frame = useTemplateRef('frame')
const drawing = useTemplateRef('drawing')
const tip = useTemplateRef('tip')
const { width, height, pointer, side, follow } = useFrame(frame)
const layout = ref<Layout>(props.chart.layout)
const hidden = ref<ReadonlySet<string>>(new Set())
const hasPictures = ref(true)
/* What the circles go around, once someone has chosen it */
const middle = ref<string>()
const network = shallowRef<Placed>({ things: [], ties: [], layout: 'FREE', rings: [], room: 1 })
const view = shallowRef<View>(zoomIdentity)
const isMoving = ref(false)
/* What is pointed at, or has the focus */
const near = shallowRef<Thing | Tie | null>(null)
/* The next step of a move */
let moving = 0

/* Only the levels depend on it: the others stay where they are when the frame changes */
const shape = computed(() => layout.value === 'LEVELS' && height.value ? Math.max(1, Math.round(4 * (width.value - MARGINS.x) / (height.value - MARGINS.y)) / 4) : 1)
const coloring = computed(() => coloringOf({ ...props.chart, color: props.chart.link }, isDark.value))
const kinds = computed(() => kindsOf(props.chart, coloring.value))
const pictured = computed(() => networkOf(props.chart).things.some(thing => thing.image))
const write = computed(() => tipOf(props.chart.about.tooltip))
const drawn = (thing: Thing, r: number) => ({ thing, r, place: at(thing, view.value), name: namePlace(r, names.value.get(thing.id) ?? 'right') })
const dots = computed(() => network.value.things.map(thing => drawn(thing, dotOf(thing, network.value, view.value))))
/* In its full size, over the others. The one that the pointer is on stays as it is: the pointer would leave it otherwise */
const pointed = computed(() => near.value && !('strands' in near.value) ? drawn(near.value, radiusOf(near.value)) : null)
/* They stay on their side while they move */
const names = computed<Map<string, Side>>(before => isMoving.value && before ? before : namesThatFit(network.value, view.value, width.value))
const lines = computed(() => network.value.ties.map(tie => ({
  tie,
  lines: linesOf(isMoving.value ? { ...tie, bends: [] } : tie, network.value, view.value, names.value).map((line, index) => ({ ...line, color: coloring.value.of(tie.strands[index]!.rows[0]!) })),
})))
const closest = computed(() => {
  const now = near.value
  if (!now)
    return null
  const ties = 'strands' in now ? [now] : network.value.ties.filter(({ from, to }) => from === now || to === now)
  return { ties: new Set(ties), things: new Set([...ties.flatMap(({ from, to }) => [from, to]), ...'strands' in now ? [] : [now]]) }
})

const zooming = zoom<SVGSVGElement, unknown>().scaleExtent([0.05, 8]).clickDistance(4).extent(() => [[0, 0], [width.value, height.value]]).on('zoom', ({ transform }) => { view.value = transform })
onMounted(() => select(drawing.value!).call(zooming))
onBeforeUnmount(() => cancelAnimationFrame(moving))

const isSized = () => width.value && height.value && drawing.value && network.value.things.length
const show = ({ x, y, k }: View) => select(drawing.value!).call(zooming.transform, zoomIdentity.translate(x, y).scale(k))

watch(() => props.chart.layout, wanted => { layout.value = wanted })
/* The colours of the light theme tell which links go in one line, whatever the theme is: another one doesn't move anything */
watch([() => props.chart, layout, hidden, middle, hasPictures, shape], ([chart, chosen]) => {
  const shown = hasPictures.value ? chart : { ...chart, fromImage: null, toImage: null }
  const strandOf = coloringOf({ ...chart, color: chart.link }, false).of
  const made = networkOf(shown, strandOf, row => !hidden.value.size || !hidden.value.has(kindOf(chart, kinds.value, row)))
  const before = new Map(network.value.things.map(({ id, x, y }) => [id, { x, y }]))
  move(place(made, chosen, { middle: middle.value, before: network.value.layout === chosen ? before : undefined, shape: shape.value }), before)
}, { immediate: true })
watch([width, height], () => {
  if (isSized())
    show(viewOf(network.value, width.value, height.value))
}, { flush: 'post' })

/** Takes things to their place, for the eye to follow them. */
function move(made: Placed, before: Map<string, Point>) {
  cancelAnimationFrame(moving)
  near.value = null
  network.value = made
  isMoving.value = false
  if (!isSized())
    return
  const [seen, wanted] = [view.value, viewOf(made, width.value, height.value)]
  /* The first time, there is nothing to follow */
  if (!before.size || seen === zoomIdentity || made.things.length > MOST_MOVING || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)
    return show(wanted)

  const ways = made.things.map(({ id, x, y }) => ({ from: before.get(id) ?? { x, y }, to: { x, y } }))
  const start = performance.now()
  const step = (now: number) => {
    const part = Math.min(1, Math.max(0, (now - start) / MOVE))
    const eased = 1 - (1 - part) ** 3
    made.things.forEach((thing, index) => Object.assign(thing, between(ways[index]!.from, ways[index]!.to, eased)))
    isMoving.value = part < 1
    triggerRef(network)
    show({ ...between(seen, wanted, eased), k: seen.k + (wanted.k - seen.k) * eased })
    if (part < 1)
      moving = requestAnimationFrame(step)
  }
  step(start)
}

watch(near, now => {
  if (!now)
    return
  const rows: Row[] = [...closest.value!.ties].flatMap(tie => tie.strands.flatMap(strand => strand.rows))
  tip.value?.replaceChildren(write.value(toldOf(props.chart, rows, coloring.value.of, 'strands' in now ? undefined : now.name)))
}, { flush: 'post' })

function toggled(set: ReadonlySet<string>, one: string): ReadonlySet<string> {
  return set.has(one) ? new Set([...set].filter(other => other !== one)) : new Set([...set, one])
}

/* Only without a layout of their own: a thing has its place in the levels and in the circles, and a drag there moves the view */
let held: Thing | null = null
function drag(event: PointerEvent) {
  follow(event)
  if (!held)
    return
  Object.assign(held, { x: (pointer.value.x - view.value.x) / view.value.k, y: (pointer.value.y - view.value.y) / view.value.k })
  triggerRef(network)
}

function hold(event: PointerEvent, thing: Thing) {
  if (layout.value !== 'FREE')
    return
  held = thing;
  (event.currentTarget as Element).setPointerCapture(event.pointerId)
}

/** The view would move with what is held. */
function keepView(event: Event) {
  if (layout.value === 'FREE')
    event.stopPropagation()
}

function choose({ id }: Thing) {
  if (layout.value === 'CIRCLES')
    middle.value = id
}

/** What can't be loaded leaves a dot, as for those that have no picture. */
function forget(thing: Thing) {
  thing.image = null
  triggerRef(network)
}

function focus(thing: Thing) {
  pointer.value = at(thing, view.value)
  near.value = thing
}
</script>

<template>
  <div class="network-tools">
    <ChoiceSwitch v-model="layout" label="Layout" :choices="LAYOUTS" />
    <button v-if="pictured" type="button" class="btn-small" :aria-pressed="hasPictures" @click="hasPictures = !hasPictures"><AppIcon name="picture" />Pictures</button>
    <div v-if="kinds.length" class="network-kinds" role="group" aria-label="Links to show">
      <button v-for="{ name, count, color } in kinds" :key="name" type="button" :aria-pressed="!hidden.has(name)" :style="{ '--tie': color }" @click="hidden = toggled(hidden, name)"><i />{{ name }}<span>{{ count.toLocaleString() }}</span></button>
    </div>
    <ChartKey v-else-if="coloring.key" :of="coloring.key" />
  </div>
  <div ref="frame" class="chart-frame chart-network" :class="`is-${network.layout.toLowerCase()}`" @pointermove.capture="drag" @pointerup="held = null" @pointercancel="held = null">
    <svg ref="drawing">
      <clipPath :id="round" clipPathUnits="objectBoundingBox"><circle cx=".5" cy=".5" r=".5" /></clipPath>
      <ellipse v-for="ring in network.rings" :key="ring" :cx="view.x" :cy="view.y" :rx="ring * view.k * FLATNESS" :ry="ring * view.k" />
      <g v-for="{ tie, lines: strands } in lines" :key="`${tie.from.id} ${tie.to.id}`" class="tie" :class="{ 'is-far': closest && !closest.ties.has(tie), 'is-near': closest?.ties.has(tie) }" @pointerenter="near = tie" @pointerleave="near = null">
        <g v-for="{ path, arrows, color } in strands" :key="color" :style="{ '--tie': color }">
          <path class="line" :d="path" />
          <path class="arrow" :d="arrows" />
          <path class="line reach" :d="path" />
        </g>
      </g>
      <g
        v-for="{ thing, r, place, name } in dots" :key="thing.id" class="thing" :class="{ 'is-far': closest && !closest.things.has(thing), 'is-under': near === thing, 'is-major': isMajor(thing) }"
        :transform="`translate(${place.x},${place.y})`" tabindex="0" :role="network.layout === 'CIRCLES' ? 'button' : 'img'" :aria-label="`${thing.name}, ${thing.links} ${thing.links === 1 ? 'link' : 'links'}`"
        @pointerenter="near = thing" @pointerleave="near = null" @focus="focus(thing)" @blur="near = null" @mousedown="keepView" @touchstart.passive="keepView" @pointerdown="hold($event, thing)" @click="choose(thing)" @keydown.enter="choose(thing)"
      >
        <circle class="reach" :r="Math.max(12, r + 2)" />
        <circle :r="r" />
        <image v-if="thing.image" :href="thing.image" :x="1.5 - r" :y="1.5 - r" :width="2 * r - 3" :height="2 * r - 3" preserveAspectRatio="xMidYMin slice" :clip-path="`url(#${round})`" @error="forget(thing)" />
        <text v-if="names.has(thing.id) || closest?.things.has(thing)" :x="name.x" :y="name.y" :text-anchor="name.anchor">{{ shortOf(thing.name) }}</text>
      </g>
      <g v-if="pointed" class="thing is-pointed" :class="{ 'is-major': isMajor(pointed.thing) }" :transform="`translate(${pointed.place.x},${pointed.place.y})`" aria-hidden="true">
        <circle :r="pointed.r" />
        <image v-if="pointed.thing.image" :href="pointed.thing.image" :x="1.5 - pointed.r" :y="1.5 - pointed.r" :width="2 * pointed.r - 3" :height="2 * pointed.r - 3" preserveAspectRatio="xMidYMin slice" :clip-path="`url(#${round})`" />
        <text :x="pointed.name.x" :y="pointed.name.y" :text-anchor="pointed.name.anchor">{{ shortOf(pointed.thing.name) }}</text>
      </g>
    </svg>
    <p v-if="!network.things.length" class="network-none">Choose the links to show.</p>
    <div v-show="near" ref="tip" class="chart-tip" :style="side" />
  </div>
</template>
