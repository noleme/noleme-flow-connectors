<script setup lang="ts">
import { Background, Controls, Panel, VueFlow, type ConnectEndEvent, type Connection, type Edge, type Node, type NodeMouseEvent, type VueFlowInstance } from '@xyflow/vue'
import { computed, markRaw, nextTick, ref, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import KindIcon from '@/components/KindIcon.vue'
import type { Given, Pace } from '@/domain/activation'
import type { Place } from '@/domain/flow'
import { useTheme } from '@/layout/theme/useTheme'
import LooseEnd from '@/pages/flow/components/LooseEnd.vue'
import StepNode from '@/pages/flow/components/StepNode.vue'
import { below, type Adding } from '@/pages/flow/model/adding'
import { byFamily, FAMILY_NAMES, familyOf } from '@/domain/families'
import { canLink } from '@/pages/flow/model/fits'
import { PORT_TOP, sizeOf, STEP_WIDTH, type Graph, type LinkView, type StepView } from '@/pages/flow/model/graph'

const props = defineProps<{ graph: Graph; given: Given; paces: Record<string, Pace>; isRunning: boolean; selected: string[]; inner?: string; isEditable: boolean; isMoved: boolean; history: { undo: number; redo: number }; adding?: Adding | null }>()
const emit = defineEmits<{
  select: [steps: string[]]
  move: [places: Record<string, Place>]
  arrange: []
  link: [from: string, output: string, to: string, input: string]
  remove: [steps: string[], links: LinkView[]]
  add: [adding: Adding]
  undo: []
  redo: []
  toggle: [step: string]
  /** To the flow that a step is. */
  define: [name: string]
  /** One inside the first, or none for the first itself. */
  pick: [step: string, inner: string | undefined]
  /** What was just picked, in its panel. */
  open: []
  openFrame: [step: string, frame: string]
  unframe: [step: string, frame: string]
  pace: [step: string, pace: Pace]
}>()

const { isDark } = useTheme()
let canvas: VueFlowInstance | undefined
const MIDDLE_BUTTON = 1
/* From there on, what a step says can be read */
const READABLE = 0.6
/* A finger has neither a wheel nor a middle button: it moves the graph */
const isTouch = window.matchMedia?.('(pointer: coarse)').matches ?? false
const nodeTypes = { step: markRaw(StepNode), end: markRaw(LooseEnd) } as never
/* No step has a name with a space */
const LOOSE = 'loose end'
/* A type that is a flow, and not one of a module */
const OF_FLOWS = 'flows.'
const nodes = ref<Node[]>([])
const edges = ref<Edge[]>([])

/* The size of the steps is known a little after they are there */
let isToFit = true

function fit() {
  if (isToFit && nodes.value.length)
    canvas?.fitView({ padding: '40px', maxZoom: 1 })
  isToFit &&= !nodes.value.length
}

const chosenLinks = () => edges.value.filter(edge => edge.selected).map(edge => edge.id)
/* With the kinds that are there, of each */
const families = computed(() => {
  const there = [...new Set(props.graph.steps.map(step => step.type?.kind ?? 'pipe'))]
  return byFamily(there.map(kind => ({ kind }))).map(({ family, all }) => ({ family, kinds: all.map(one => one.kind) }))
})

watch(() => [props.graph, props.given, props.paces, props.adding, props.isEditable, props.inner] as const, draw, { immediate: true })
watch(() => [props.graph, props.selected, props.adding] as const, () => {
  const chosen = chosenLinks()
  const near = (link: { from: string; to: string }) => [link.from, link.to].some(step => props.selected.includes(step)) ? 'near' : ''
  edges.value = props.graph.links.map((link): Edge => ({
    id: link.id,
    source: link.from,
    sourceHandle: link.output,
    target: link.to,
    targetHandle: link.input,
    selected: chosen.includes(link.id),
    class: `${link.isFailure ? 'of-failure ' : ''}${near(link)}`,
  }))
  edges.value.push(...props.graph.settings.map(link => ({
    id: link.id, source: link.from, sourceHandle: link.output, target: link.to, targetHandle: link.input,
    class: `for-settings ${near(link)}`, selectable: false, focusable: false, ariaLabel: `${link.from} is in the setting ${link.setting} of ${link.to}`,
  })))
  /* A link that was let go stays there until it is known where it goes */
  const loose = props.adding?.link
  if (loose) {
    const end = { step: LOOSE, port: 'end' }, [from, to] = loose.isOutput ? [loose, end] : [end, loose]
    edges.value.push({ id: LOOSE, source: from.step, sourceHandle: from.port, target: to.step, targetHandle: to.port, class: 'pending', selectable: false })
  }
}, { immediate: true })
watch(() => props.selected, selected => {
  if (nodes.value.some(node => !!node.selected !== selected.includes(node.id)))
    draw()
})

function draw() {
  const former = new Map(nodes.value.map(node => [node.id, node]))
  nodes.value = props.graph.steps.map(step => {
    const before = former.get(step.name)
    return {
      /* What was measured of it, without which it can't be moved or framed: unless its ports may be others */
      ...((before?.data?.step as StepView | undefined)?.typeName === step.typeName ? before : {}),
      id: step.name,
      type: 'step',
      /* News of a run come while someone drags */
      position: before?.dragging ? before.position : step.place,
      selected: props.selected.includes(step.name),
      /* Where someone put the others, there may be no room for it */
      zIndex: step.inside ? 1 : 0,
      ariaLabel: `${step.name}, ${step.typeName}`,
      data: {
        step,
        inner: props.selected.includes(step.name) ? props.inner : undefined,
        given: props.given[step.name] ?? {},
        pace: props.paces[step.name],
        setPace: (pace: Pace) => emit('pace', step.name, pace),
        isEditable: props.isEditable,
        toggle: () => emit('toggle', step.name),
        define: step.typeName.startsWith(OF_FLOWS) ? () => emit('define', step.typeName.slice(OF_FLOWS.length)) : undefined,
        frame: (event: MouseEvent) => emit('add', { ...below(event), after: step.name, at: null, link: null, isAround: true }),
        openFrame: (frame: string) => emit('openFrame', step.name, frame),
        unframe: (frame: string) => props.isEditable && emit('unframe', step.name, frame),
      },
    }
  })
  const { link, at } = props.adding ?? {}
  if (link && at)
    nodes.value.push({ id: LOOSE, type: 'end', position: { x: at.x + (link.isOutput ? 0 : STEP_WIDTH), y: at.y + PORT_TOP }, draggable: false, selectable: false, focusable: false, data: { isTarget: link.isOutput } })
}

const keep = ({ nodes: moved }: { nodes: Node[] }) => emit('move', Object.fromEntries(moved.map(({ id, position }) => [id, { x: Math.round(position.x), y: Math.round(position.y) }])))

const connect = ({ source, sourceHandle, target, targetHandle }: Connection) => emit('link', source, sourceHandle!, target, targetHandle!)
/* Vue Flow asks it of the links that it is given too, and those of the text are drawn whatever they are */
const isValid = (link: Connection | Edge) => 'id' in link || isFit(link)
const isFit = ({ source, sourceHandle, target, targetHandle }: Connection) => canLink(props.graph, source, sourceHandle ?? '', target, targetHandle ?? '')

/** A link that is let go where there is no port asks for the step that it goes to. */
function letGo({ event, connectionState: { fromHandle, toHandle } }: ConnectEndEvent) {
  const { clientX: x, clientY: y } = 'changedTouches' in event ? event.changedTouches[0]! : event
  const under = document.elementFromPoint(x, y)
  if (!props.isEditable || !fromHandle?.id || toHandle || !under?.closest('.vue-flow') || under.closest('.vue-flow__node')?.getAttribute('data-id') === fromHandle.nodeId)
    return
  const isOutput = fromHandle.type === 'source', place = canvas!.screenToFlowPosition({ x, y })
  emit('add', { x: x + 12, y, after: null, at: { x: place.x - (isOutput ? 0 : STEP_WIDTH), y: place.y - PORT_TOP }, link: { step: fromHandle.nodeId, port: fromHandle.id, isOutput } })
}

function open(event: MouseEvent | TouchEvent, after: string | null = null) {
  event.preventDefault()
  if (!props.isEditable || !('clientX' in event))
    return
  const { clientX: x, clientY: y } = event
  if (after)
    emit('select', [after])
  emit('add', { x, y, after, at: after ? null : canvas!.screenToFlowPosition({ x, y }), link: null })
}

const innerOf = (event: MouseEvent | TouchEvent) => (event.target as HTMLElement).closest<HTMLElement>('[data-inner]')?.dataset.inner

function openStep({ node, event }: NodeMouseEvent) {
  emit('open')
  /* To close the slice would take away the step inside that was picked */
  if ((node.data.step as StepView).type?.kind === 'slice' && !innerOf(event))
    emit('toggle', node.id)
}

const openBelow = (event: MouseEvent) => emit('add', { ...below(event), after: props.selected.length === 1 ? props.selected[0]! : null, at: null, link: null })

function press(event: KeyboardEvent) {
  /* One that is held down doesn't go from what is around a step to the step */
  if (event.repeat || event.key !== 'Delete' && event.key !== 'Backspace')
    return
  const links = props.graph.links.filter(link => chosenLinks().includes(link.id))
  if (props.isEditable && (props.selected.length || links.length))
    emit('remove', props.selected, links)
}

async function arrange() {
  emit('arrange')
  isToFit = true
  await nextTick()
  fit()
}

/** Of a point of the screen. */
const placeAt = (point: Place): Place => canvas!.screenToFlowPosition(point)

/**
 * Shows one step large enough to be read.
 * @param room what the graph has now, which Vue Flow learns only later
 */
function center(name: string, { width, height }: { width: number; height: number }) {
  const step = props.graph.steps.find(one => one.name === name)
  if (!canvas || !step)
    return
  const zoom = Math.max(canvas.getViewport().zoom, READABLE), size = sizeOf(step)
  canvas.setViewport({ x: width / 2 - (step.place.x + size.width / 2) * zoom, y: height / 2 - (step.place.y + size.height / 2) * zoom, zoom })
}

/** @param by how much the room of the graph grew: what was in its middle stays there */
function recenter(by: { width: number; height: number }) {
  const { x, y, zoom } = canvas!.getViewport()
  canvas!.setViewport({ x: x + by.width / 2, y: y + by.height / 2, zoom })
}

defineExpose({ press, placeAt, center, recenter })
</script>

<template>
  <VueFlow
    v-model:nodes="nodes"
    v-model:edges="edges"
    :node-types="nodeTypes"
    :color-mode="isDark ? 'dark' : 'light'"
    :class="{ running: isRunning }"
    :min-zoom="0.1"
    :max-zoom="2"
    :nodes-connectable="isEditable"
    :is-valid-connection="isValid"
    :delete-key-code="null"
    :selection-on-drag="!isTouch"
    :pan-on-drag="isTouch || [MIDDLE_BUTTON]"
    :pan-on-scroll="true"
    @init="canvas = $event"
    @nodes-initialized="fit"
    @node-drag-stop="keep"
    @selection-drag-stop="keep"
    @selection-change="emit('select', $event.nodes.map((node: Node) => node.id))"
    @node-click="emit('pick', $event.node.id, innerOf($event.event))"
    @connect="connect"
    @connect-end="letGo"
    @pane-context-menu="open($event)"
    @selection-context-menu="open($event.event)"
    @edge-context-menu="open($event.event)"
    @node-double-click="openStep"
    @node-context-menu="open($event.event, $event.node.id)"
  >
    <Panel position="top-left" class="canvas-legend">
      <span v-for="{ family, kinds } in families" :key="family" :class="`of-${family}`"><KindIcon v-for="kind in kinds" :key="kind" :kind="kind" />{{ FAMILY_NAMES[family] }}</span>
      <span v-if="graph.settings.length"><svg class="for-settings" width="18" height="4" aria-hidden="true"><path d="M1 2H18" /></svg>in a setting</span>
      <span v-if="graph.links.some(link => link.isFailure)"><svg class="of-failure" width="18" height="4" aria-hidden="true"><path d="M1 2H18" /></svg>on error</span>
    </Panel>
    <Panel position="top-right" class="canvas-tools">
      <button type="button" class="btn-small" :disabled="!isEditable" title="You can also right-click the canvas" @click="openBelow"><AppIcon name="add" />Add a step</button>
      <button type="button" class="btn-small" :disabled="!history.undo" @click="emit('undo')"><AppIcon name="back" />Undo</button>
      <button type="button" class="btn-small" :disabled="!history.redo" @click="emit('redo')"><AppIcon name="forth" />Redo</button>
      <button v-if="isMoved" type="button" class="btn-small" @click="arrange"><AppIcon name="order" />Put in order</button>
    </Panel>
    <Background :gap="22" :size="1.5" />
    <Controls :show-interactive="false" />
  </VueFlow>
</template>
