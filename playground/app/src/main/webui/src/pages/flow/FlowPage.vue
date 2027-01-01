<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, useTemplateRef, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import ActivationTable from '@/components/ActivationTable.vue'
import AppIcon from '@/components/AppIcon.vue'
import NameField from '@/components/NameField.vue'
import ResizeHandle from '@/components/ResizeHandle.vue'
import StatePill from '@/components/StatePill.vue'
import CodeEditor from '@/components/CodeEditor.vue'
import { isOver, STOPS, type Pace } from '@/domain/activation'
import type { Checked, FlowDefinition, Module, Offered, Place, SavedFlow, StepType } from '@/domain/flow'
import type { ToldEndpoint } from '@/domain/endpoint'
import { whenText, type ToldSchedule } from '@/domain/schedule'
import { DEFAULT_WORKSPACE } from '@/domain/workspace'
import AddStepMenu from '@/pages/flow/components/AddStepMenu.vue'
import ConnectionsPanel from '@/pages/flow/components/ConnectionsPanel.vue'
import FlowCanvas from '@/pages/flow/components/FlowCanvas.vue'
import LogView from '@/pages/flow/components/LogView.vue'
import MetricsView from '@/pages/flow/components/MetricsView.vue'
import NameFlow from '@/pages/flow/components/NameFlow.vue'
import ProblemLine from '@/pages/flow/components/ProblemLine.vue'
import EndpointView from '@/pages/flow/components/EndpointView.vue'
import RunForm from '@/pages/flow/components/RunForm.vue'
import RunResults from '@/pages/flow/components/RunResults.vue'
import ScheduleView from '@/pages/flow/components/ScheduleView.vue'
import ShareFlow from '@/pages/flow/components/ShareFlow.vue'
import StepPanel from '@/pages/flow/components/StepPanel.vue'
import TimelineView from '@/pages/flow/components/TimelineView.vue'
import VersionsView from '@/pages/flow/components/VersionsView.vue'
import { below, linkBack, newStep, reachable, type Adding } from '@/pages/flow/model/adding'
import { branchOf, decidedBy, frameOf, framesOf, NON_FATAL, offered } from '@/pages/flow/model/around'
import { givenAs } from '@/pages/flow/model/settings'
import { changed, setInside, writtenAt } from '@/pages/flow/model/changes'
import { addBranch, addConnection, addStep, freeName, link, moveBranch, putBack, readFlow, removeBranch, removeConnection, removeSteps, renameBranch, renameConnection, renameStep, setBranch, setConnectionSetting, setOption, setSetting, setWith, type Option, type Path } from '@/pages/flow/model/edit'
import { refOf } from '@/pages/flow/model/fits'
import { graphOf, sizeOf, STEP_WIDTH, type LinkView } from '@/pages/flow/model/graph'
import { freePlace } from '@/pages/flow/model/layout'
import { useActivation } from '@/pages/flow/model/useActivation'
import { isField, useClipboard } from '@/pages/flow/model/useClipboard'
import { useInsides } from '@/pages/flow/model/useInsides'
import { useLayout } from '@/pages/flow/model/useLayout'
import { usePanels } from '@/pages/flow/model/usePanels'
import { useSaving } from '@/pages/flow/model/useSaving'
import { countGoing, listActivations, paceStream, stopActivation, stopAll } from '@/services/api/activations'
import { errorText } from '@/services/api/client'
import { checkText, deleteFlow, getFlow, getFlowNamed, listModules, listVariables, moveFlow, renameFlow, runFlow } from '@/services/api/flows'
import { getEndpoint } from '@/services/api/endpoints'
import { getSchedule } from '@/services/api/schedules'
import { dateText, lasted } from '@/services/format/time'
import { callsDone } from '@/services/tools/chat'
import { canChange, mayChange, mayRun, WHY_NOT_CHANGE, WHY_NOT_RUN } from '@/services/tools/me'
import { useAttempt } from '@/services/tools/useAttempt'
import { useTitle } from '@/services/tools/useTitle'
import { currentWorkspace, loadWorkspaces, workspaces } from '@/services/tools/workspace'

type Tab = 'debug' | 'versions' | 'runs' | 'results' | 'timeline' | 'log' | 'metrics'

const props = defineProps<{ id: string }>()
const route = useRoute()
const router = useRouter()

/** What a call refuses is told next to the buttons. */
const { refused: message, error, isBusy, attempt } = useAttempt()
const { flow, text, edited, isChanged, isNew, isBehind, isConflict, open, showSaved, save: saveNext, saveOver, dropMine } = useSaving(props.id, { error, attempt }, () => forgetPlaces())
useTitle(() => flow.value?.title ?? 'Flow')
const modules = shallowRef<Module[]>([])
const variables = shallowRef<Offered[]>([])
const frames = computed(() => framesOf(modules.value))
const types = computed(() => new Map(modules.value.flatMap(module => module.types).map(type => [type.type, type])))
const checked = shallowRef<Checked>({ definition: null, problems: [], inputs: [], connections: [] })
/** The last one that could be read: a letter too many doesn't empty the graph. */
const definition = shallowRef<FlowDefinition>({})
const isReadable = ref(true)
/** What is typed for the next run. */
const inputs = ref<Record<string, unknown>>({})
const run = useActivation()
const { layout, arrange } = useLayout(props.id, error => { message.value = `The positions of the steps can't be saved: ${errorText(error)}` })

const selected = shallowRef<string[]>([])
/** A step inside the one that is selected, such as `few/checked`: the panel is for it as long as its slice is open. */
const picked = ref('')
const adding = shallowRef<Adding | null>(null)
/** What the panel of a step scrolls to. */
const shown = shallowRef<{ step: string; id: string; isNew: boolean }>()
const history = shallowRef({ undo: 0, redo: 0 })
const side = ref<'step' | 'connections' | 'yaml'>('step')
const tab = ref<Tab>('debug')
/** The results that are unfolded. */
const openResults = ref<string[]>([])
/** The window that is open over the page. */
const over = ref<'name' | 'share' | null>(null)
const now = ref(Date.now())
/** How many runs of this flow can still be stopped, whoever started them. */
const going = ref(0)
/** When it runs by itself. */
const schedule = shallowRef<ToldSchedule | null>(null)
/** How programs call it. */
const endpoint = shallowRef<ToldEndpoint | null>(null)
const { isSmall, isOpen, show } = usePanels()
const sideWidth = ref(Math.round(Math.max(320, window.innerWidth * 0.3)))
const panelHeight = ref(Math.round(Math.max(180, window.innerHeight * 0.3)))
const editor = useTemplateRef('editor')
const canvas = useTemplateRef('canvas')
const runForm = useTemplateRef('runForm')
const area = useTemplateRef('area')
/** Where the mouse is over the graph, on the screen. */
const pointer = shallowRef<Place | null>(null)

const workspace = computed(() => flow.value?.workspace ?? DEFAULT_WORKSPACE)
const { insides, toggle } = useInsides(workspace, text, definition, error => { message.value = errorText(error) })
const graph = computed(() => graphOf(definition.value, types.value, checked.value.problems, layout.value, insides.value, frames.value, checked.value.inputs))
/** Of a step inside: as it is in its flow. */
const sourceOf = (at: string) => insides.value[at.split('/')[0]!]?.nodes.find(node => node.step && node.label === at.split('/')[1])?.step
const isInside = computed(() => selected.value.length === 1 && picked.value.split('/')[0] === selected.value[0] && sourceOf(picked.value) !== undefined)
const current = computed(() => isInside.value ? picked.value : selected.value[0]!)
const isActive = computed(() => run.activation.value !== null && !isOver(run.activation.value.state))
const missing = computed(() => checked.value.inputs.filter(input => input.schema.default === undefined && ['', '[]'].includes(givenAs(inputs.value[input.key]).trim())).map(input => input.key))
const failed = computed(() => run.outcome.value?.problems.flatMap(problem => problem.step ?? []) ?? [])
const isAlways = computed(() => schedule.value?.schedule.isOn === true && schedule.value.schedule.when.kind === 'always')
const whyNotRun = computed(() => !mayRun.value ? WHY_NOT_RUN : isChanged.value && !mayChange.value ? 'Only an admin of this workspace can run changes that are not saved' : checked.value.problems.length ? 'Fix the problems below first' : isAlways.value ? 'It is always active: disable its schedule to run it yourself' : '')
/** The names of what it keeps, which can answer a call. */
const results = computed(() => Object.values(definition.value.steps ?? {}).filter(step => types.value.get(step?.type ?? '')?.kind === 'collect').flatMap(step => typeof step.config?.name === 'string' ? step.config.name : []))
const tabs = computed(() => [
  { id: 'debug' as const, name: 'Debug', count: checked.value.problems.length },
  { id: 'versions' as const, name: 'Versions', count: 0 },
  { id: 'runs' as const, name: 'Runs', count: 0 },
  { id: 'results' as const, name: 'Results', count: 0 },
  { id: 'timeline' as const, name: 'Timeline', count: 0 },
  { id: 'log' as const, name: 'Log', count: run.lines.value.length },
  { id: 'metrics' as const, name: 'Metrics', count: 0 },
])

function showSide(one: typeof side.value) {
  side.value = one
  show('side')
}

function showTab(one: Tab) {
  tab.value = one
  show('panel')
}

/** The tabs that have something new since they were last looked at. */
const news = ref<Tab[]>([])
function tellNew(one: Tab) {
  if (!news.value.includes(one) && !(isOpen.panel && tab.value === one))
    news.value.push(one)
}
watch([tab, () => isOpen.panel], () => {
  if (isOpen.panel)
    news.value = news.value.filter(one => one !== tab.value)
})
watch(() => flow.value?.version, (now, before) => {
  if (before !== undefined && now! > before)
    tellNew('versions')
})
/** Of a run that was started here: it may be over before the page first sees it. */
let started = ''
watch(run.activation, (now, before) => {
  if (!now || !isOver(now.state) || now.id !== started && !(now.id === before?.id && !isOver(before.state)))
    return
  started = ''
  tellNew('results')
})

const load = () => attempt(async () => {
  const saved = await getFlow(props.id)
  currentWorkspace.value = saved.workspace
  const [known, named] = await Promise.all([listModules(saved.workspace), listVariables()])
  modules.value = known
  variables.value = named.map(({ name, schema }) => ({ key: name, schema, isVariable: true }))
  layout.value = saved.layout
  open(saved)
  await count()
  const asked = typeof route.query.run === 'string' ? route.query.run : (await listActivations({ flow: props.id }, 1, 1)).items[0]?.id
  if (asked) {
    tab.value = 'results'
    await run.follow(asked)
  }
})

async function save() {
  if (isNew.value)
    over.value = 'name'
  else
    await saveNext()
}

function named(saved: SavedFlow) {
  over.value = null
  showSaved(saved)
}

/* What can be called is what was last saved, and the assistant can change how */
watch([() => flow.value?.version, callsDone], async () => { endpoint.value = await getEndpoint(props.id).catch(() => endpoint.value) })

const retitle = (title: string) => attempt(async () => {
  if (!title || title === flow.value!.title)
    return
  await renameFlow(props.id, title)
  flow.value = { ...flow.value!, title }
  isOffered = false
})

/** It keeps its versions and its runs. What it can use is that of the other workspace. */
const moveTo = (to: string) => attempt(async () => {
  await moveFlow(props.id, to)
  modules.value = await listModules(to)
  flow.value = { ...flow.value!, workspace: to }
  currentWorkspace.value = to
  isOffered = false
  await Promise.all([check(), loadWorkspaces()])
})

/* Someone only looked at it, and can have it again: it isn't one more in the list */
let isOffered = window.history.state?.isOffered === true
onBeforeRouteLeave(async () => {
  if (isOffered && isNew.value && !isChanged.value && !run.activation.value && !Object.keys(layout.value).length)
    await deleteFlow(props.id).catch(() => {})
})

const start = () => attempt(async () => {
  const wanted = Object.fromEntries(checked.value.inputs.map(input => [input.key, givenAs(inputs.value[input.key])]))
  const activation = await runFlow(props.id, text.value, wanted)
  started = activation.id
  await Promise.all([router.replace({ query: { run: activation.id } }), count()])
  show('panel')
})

/* One that was just started, or picked among the others */
watch(() => route.query.run, id => {
  if (typeof id !== 'string' || id === run.activation.value?.id)
    return
  if (tab.value !== 'timeline' && tab.value !== 'log')
    tab.value = 'results'
  attempt(() => run.follow(id))
})

const pace = (step: string, wanted: Pace) => attempt(async () => {
  await paceStream(run.activation.value!.id, step, wanted)
})
const paused = computed(() => Object.keys(run.paces.value).filter(step => run.paces.value[step] === 'WAIT'))

/** Of a step that is a flow. What is typed here is kept as a draft. */
const goToFlow = (name: string) => attempt(async () => { await router.push(`/flows/${(await getFlowNamed(name)).id}`) })

const stop = () => attempt(async () => {
  const { id, stopAskedAt } = run.activation.value!
  await stopActivation(id, stopAskedAt !== null)
  await count()
})

const stopEach = () => attempt(async () => {
  await stopAll(props.id)
  await count()
})

/* Set when a flow that is always active is to start again, with what was just saved: the page shows that run as soon as it is there */
let isRestarting = false
const restarts = () => { isRestarting = isAlways.value }
watch(() => flow.value?.version, restarts)

/** The last run, whoever started it. Not known before the first look. */
let latest: string | null | undefined

async function count() {
  const [now, told, { items: [last] }] = await Promise.all([countGoing(props.id), getSchedule(props.id), listActivations({ flow: props.id }, 1, 1)])
  going.value = now
  schedule.value = told
  if (latest !== undefined && last && last.id !== latest)
    tellNew('runs')
  latest = last?.id ?? null
  if (!isRestarting || !going.value)
    return
  isRestarting = false
  const next = (await listActivations({ flow: props.id }, 1, 1)).items[0]
  if (next && next.id !== run.activation.value?.id)
    await router.replace({ query: { run: next.id } })
}

let checks = 0
let timer: ReturnType<typeof setTimeout> | undefined

async function check() {
  const mine = ++checks
  const result = await checkText(workspace.value, text.value).catch((error): Checked => (
    { definition: null, problems: [{ step: null, setting: null, message: errorText(error) }], inputs: checked.value.inputs, connections: checked.value.connections }
  ))
  if (mine === checks)
    checked.value = result
}

/* The graph follows at once, and the problems when the server tells them */
watch(text, value => {
  const read = readFlow(value)
  isReadable.value = read !== null
  definition.value = read ?? definition.value
  if (!selected.value.every(isThere))
    selected.value = selected.value.filter(isThere)
  clearTimeout(timer)
  timer = setTimeout(check, 200)
}, { flush: 'sync' })

/* ── Edits in the graph: each one changes the text, which is the flow ── */

function edit(change: (text: string) => string) {
  text.value = tried(change) ?? text.value
}

function tried<T>(change: (text: string) => T): T | undefined {
  try {
    return change(text.value)
  }
  catch (error) {
    message.value = `The text can't be changed that way: ${errorText(error)}`
  }
}

const isThere = (step: string) => Object.hasOwn(definition.value.steps ?? {}, step)
const placesOf = () => Object.fromEntries(graph.value.steps.map(step => [step.name, step.place]))
/** The others stay where they are from then on. */
const move = (places: Record<string, Place>) => arrange({ ...layout.value, ...placesOf(), ...places })

/** A step that isn't saved keeps its place too, and one that comes back with an undo finds it again. */
function forgetPlaces() {
  const there = Object.entries(layout.value).filter(([step]) => isThere(step))
  if (there.length < Object.keys(layout.value).length)
    arrange(Object.fromEntries(there))
}

function add(type: StepType) {
  const { after, at, link: loose } = adding.value!
  const { name, step } = newStep(definition.value, types.value, type, adding.value!)
  const back = loose && !loose.isOutput ? linkBack(definition.value, types.value, type, name, loose) : undefined
  const before = graph.value.steps
  adding.value = null
  edit(text => {
    const added = addStep(text, name, step)
    return back ? linkedTo(added, loose!.step, loose!.port, back) : added
  })
  const added = graph.value.steps.find(one => one.name === name)
  if (!added)
    return
  /* Without a place of its own, it goes where the order puts it, unless that was changed */
  const from = Object.keys(layout.value).length ? before.find(one => one.name === after)?.place : undefined
  const wanted = at ?? (from && { x: from.x + STEP_WIDTH + 64, y: from.y })
  if (wanted)
    move({ ...Object.fromEntries(before.map(one => [one.name, one.place])), [name]: freePlace(wanted, sizeOf(added), before.map(one => ({ ...one.place, ...sizeOf(one) }))) })
  showSide('step')
  selected.value = [name]
}

/** What can still go around the step that the menu is for. */
const offers = computed(() => {
  const after = adding.value?.after
  if (!after)
    return []
  const written = writtenAt(definition.value, after), source = sourceOf(after), step = source ? changed(source, written) : written
  return offered(step, types.value.get(step.type ?? ''), frames.value, source !== undefined)
})

/** @param path starts with `config`, `with`, or the name of another option */
const change = (at: string, path: Path, value: unknown) => edit(text => {
  const source = sourceOf(at), [first, ...rest] = path
  if (source)
    return setInside(text, at, source, path, value)
  if (first === 'config')
    return setSetting(text, at, rest, value)
  return first === 'with' ? setWith(text, at, rest, value) : setOption(text, at, first as Option, value)
})

function setFrame(at: string, id: string, isThere: boolean) {
  const branch = branchOf(id)
  if (branch !== undefined)
    return edit(text => removeBranch(text, at, branch))
  id === NON_FATAL ? change(at, [NON_FATAL], isThere || undefined) : change(at, ['with', id], isThere ? {} : undefined)
}

function putAround(id: string) {
  const step = adding.value!.after!, takes = offers.value.find(frame => frame.id === id)?.takes
  adding.value = null
  if (!takes) {
    setFrame(step, id, true)
    return showFrame(step, id, true)
  }
  const { type, onError } = definition.value.steps![step]!
  const branch = freeName('failed', name => Object.hasOwn(onError ?? {}, name) || types.value.get(type!)!.outputs.some(output => output.name === name))
  edit(text => addBranch(text, step, branch, takes))
  showFrame(step, frameOf(branch), true)
}

function showFrame(step: string, id: string, isNew = false) {
  showSide('step')
  picked.value = step
  selected.value = [step.split('/')[0]!]
  shown.value = { step, id, isNew }
}

function rename(from: string, to: string) {
  const place = layout.value[from]
  edit(text => renameStep(text, from, to))
  if (place)
    arrange({ ...layout.value, [to]: place })
  selected.value = [to]
}

/** An input that is linked has no use for the value that a setting gave it. */
function linked(text: string, step: string, index: number, ref: string) {
  const input = types.value.get(definition.value.steps![step]!.type!)?.inputs[index], next = link(text, step, index, ref)
  return ref && input?.isSetting ? setSetting(next, step, [input.name], undefined) : next
}

/** @param input one of the step, or what decides on one of its failures */
function linkedTo(text: string, step: string, input: string, ref: string) {
  const branch = decidedBy(input)
  if (branch !== undefined)
    return setBranch(text, step, branch, { if: ref })
  return linked(text, step, types.value.get(definition.value.steps![step]!.type!)!.inputs.findIndex(port => port.name === input), ref)
}

function connect(from: string, output: string, to: string, input: string) {
  const outputs = types.value.get(definition.value.steps![from]!.type!)?.outputs ?? []
  edit(text => linkedTo(text, to, input, refOf(from, output, outputs)))
}

function remove(steps: string[], links: LinkView[] = []) {
  const places = placesOf()
  edit(text => {
    const unlinked = links.reduce((before, one) => decidedBy(one.input) === undefined ? link(before, one.to, Number(one.id.slice(one.to.length + 1)), '') : linkedTo(before, one.to, one.input, ''), text)
    return steps.length ? removeSteps(unlinked, steps) : unlinked
  })
  /* The others don't jump to where they would be without them */
  arrange({ ...places, ...layout.value })
}

/** Someone who goes to the graph means its steps, and not the text that was selected before. */
const dropText = () => window.getSelection()?.removeAllRanges()

useClipboard({
  text, selected, graph, types, frames, message, tried, move, remove,
  /* The step that is picked inside isn't the one that would be copied */
  mayCopy: () => isReadable.value && !isInside.value,
  mayPaste: () => isReadable.value && flow.value !== null,
  middle: () => {
    const seen = area.value!.getBoundingClientRect()
    return canvas.value!.placeAt(pointer.value ?? { x: seen.left + seen.width / 2, y: seen.top + seen.height / 2 })
  },
})

/** A step that a panel tells of. One of a flow that a step uses comes after that step, as in `orders/checked`. */
function point(at: string) {
  picked.value = at
  return select([at.split('/')[0]!])
}

/** What is wrong in a flow that a step uses is shown in it. */
function pointOut(at: string) {
  const step = at.split('/')[0]!
  if (at !== step && !insides.value[step])
    toggle(step)
  showSide('step')
  point(at)
}

function pick(step: string, inner?: string) {
  picked.value = inner ? `${step}/${inner}` : ''
  if (inner && side.value === 'connections')
    side.value = 'step'
}

/** Where the graph is alone, a step that is touched opens its panel, and the graph around it closes it. */
async function touch(step: string, inner?: string) {
  pick(step, inner)
  if (!isSmall.value)
    return
  showSide(isOpen.side ? side.value : 'step')
  await nextTick()
  canvas.value?.center(step, area.value!.getBoundingClientRect())
}

/** What the graph had when it was last looked at. */
let room = { width: 0, height: 0 }
/** Once a panel takes half of a small window, or a phone is turned: the graph would be out of what is left. */
function keepInSight() {
  const { width, height } = area.value!.getBoundingClientRect()
  if (isSmall.value)
    canvas.value?.recenter({ width: width - room.width, height: height - room.height })
  room = { width, height }
}
watch(isOpen, () => { room = area.value!.getBoundingClientRect() })
watch(isOpen, keepInSight, { flush: 'post' })

function choose(steps: string[]) {
  select(steps)
  if (isSmall.value && !steps.length && side.value === 'step')
    isOpen.side = false
}

async function select(steps: string[]) {
  if (steps.join(' ') === selected.value.join(' '))
    return
  selected.value = steps
  if (steps.length === 1)
    await reveal(steps[0]!)
}

async function reveal(step: string) {
  await nextTick()
  if (side.value === 'yaml')
    editor.value?.reveal(step)
}

watch([side, () => isOpen.side], () => {
  if (selected.value.length === 1)
    reveal(selected.value[0]!)
})

function press(event: KeyboardEvent) {
  const isCommand = event.metaKey || event.ctrlKey, key = event.key.toLowerCase()
  if (isCommand && key === 's') {
    event.preventDefault()
    if ((isChanged.value || isNew.value) && !isBusy.value && mayChange.value)
      save()
    return
  }
  const target = event.target as HTMLElement
  if (isField(target))
    return
  if (isCommand && (key === 'z' || key === 'y')) {
    event.preventDefault()
    key === 'y' || event.shiftKey ? editor.value?.redo() : editor.value?.undo()
  }
  /* The step that is picked isn't the one that would go */
  else if (!isInside.value && (target === document.body || target.closest('.flow-canvas')))
    canvas.value?.press(event)
}

const clock = setInterval(() => { now.value = Date.now() }, 200)
/* The next look finds what this one couldn't */
const counter = setInterval(() => { if (!document.hidden) count().catch(() => {}) }, 2_000)
onMounted(() => {
  window.addEventListener('keydown', press)
  window.addEventListener('resize', keepInSight)
  load().then(() => { room = area.value?.getBoundingClientRect() ?? room })
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', press)
  window.removeEventListener('resize', keepInSight)
  clearInterval(clock)
  clearInterval(counter)
  clearTimeout(timer)
})
</script>

<template>
  <main class="flow-page">
    <div class="flow-bar">
      <h1 v-if="flow"><label :title="mayChange ? 'Rename it' : ''"><NameField maxlength="80" aria-label="Title of the flow" :value="flow.title" :disabled="isBusy || !mayChange" @change="retitle" @keydown.enter="($event.target as HTMLElement).blur()" /><AppIcon v-if="mayChange" name="edit" /></label></h1>
      <h1 v-else>Flow</h1>
      <label v-if="flow && workspaces.length > 1" class="flow-workspace">in <select aria-label="Workspace" :value="workspace" :disabled="isBusy || !mayChange" @change="moveTo(($event.target as HTMLSelectElement).value)"><option v-for="one in workspaces.filter(one => one.id === workspace || canChange(one.id))" :key="one.id" :value="one.id">{{ one.name }}</option></select></label>
      <span v-if="flow?.name && flow.title !== flow.name" class="flow-version" title="The name other flows use for it">flows.{{ flow.name }}</span>
      <span v-if="flow" class="flow-version">{{ isNew ? 'not saved yet' : isChanged ? `changed since version ${edited}, not saved` : `version ${flow.version}` }}</span>
      <button type="button" class="btn-reset" :disabled="!(isChanged || isNew) || isBusy || !mayChange" :title="mayChange ? 'Save' : WHY_NOT_CHANGE" @click="save"><AppIcon name="save" /><span class="flow-bar-word">Save</span></button>
      <button type="button" class="btn-reset" :disabled="!flow" title="Share" aria-haspopup="dialog" @click="over = 'share'"><AppIcon name="share" /><span class="flow-bar-word">Share</span></button>
      <div class="flow-go">
        <button v-if="schedule?.schedule.isOn" type="button" class="flow-schedule" :title="schedule.next[0] && `Next on ${dateText(schedule.next[0])}`" @click="runForm!.open('schedule')"><AppIcon name="clock" /><span class="flow-bar-word">{{ whenText(schedule.schedule.when) }}</span></button>
        <button v-if="endpoint?.endpoint.isOn" type="button" class="flow-schedule" :class="{ wrong: endpoint.problems.length }" :title="endpoint.problems.length ? `It can't be called: ${endpoint.problems.map(problem => problem.message).join(', ')}` : 'Programs can call this flow'" @click="runForm!.open('api')"><AppIcon name="api" />API</button>

        <RunForm ref="runForm" :inputs="checked.inputs" :values="inputs" :missing="missing" :why="whyNotRun" :turns="schedule?.schedule.isOn ? whenText(schedule.schedule.when) : 'disabled'" :api="endpoint?.endpoint.isOn ? 'enabled' : 'disabled'" :is-busy="!flow || isBusy" @set="(key, value) => inputs[key] = value" @run="start">
          <button v-if="isActive && mayRun" type="button" class="btn-stop" :title="run.activation.value?.stopAskedAt ? STOPS : 'Stop this run'" @click="stop"><AppIcon name="stop" />{{ run.activation.value?.stopAskedAt ? 'Stop now' : 'Stop' }}</button>
          <button v-if="going > 1 && mayRun" type="button" class="btn-stop" title="Stop all runs of this flow, including those waiting" @click="stopEach"><AppIcon name="stop" />Stop all {{ going }}</button>
          <template #schedule>
            <p v-if="isNew" class="setting-words">Save the flow first: scheduled runs use its last saved version.</p>
            <ScheduleView v-else :flow="id" :told="schedule" :inputs="checked.inputs" :variables="variables" :is-changed="isChanged" @changed="told => { schedule = told; restarts() }" />
          </template>
          <template #api>
            <p v-if="isNew" class="setting-words">Save the flow first: calls use its last saved version.</p>
            <EndpointView v-else :flow="id" :told="endpoint" :inputs="checked.inputs" :results="results" :is-changed="isChanged" @changed="told => endpoint = told" />
          </template>
        </RunForm>
      </div>
    </div>

    <div v-if="message || isBehind" class="flow-message" role="alert">
      <span>{{ message || `This is version ${edited} with your unsaved changes. The latest version is ${flow!.version}.` }}</span>
      <template v-if="isConflict || isBehind">
        <button type="button" class="btn-small" :disabled="!mayChange" @click="saveOver"><AppIcon name="save" />Save mine as the next version</button>
        <button type="button" class="btn-small" @click="dropMine"><AppIcon name="back" />Discard mine and load the latest version</button>
      </template>
    </div>

    <div class="flow-work">
      <div ref="area" class="flow-canvas" @pointermove="pointer = { x: $event.clientX, y: $event.clientY }" @pointerleave="pointer = null" @pointerdown.capture="dropText">
        <p v-if="!isReadable" class="canvas-stale" role="status">The YAML can't be read: the graph shows the last text that could be read, and can't be edited.</p>
        <FlowCanvas
          ref="canvas" :graph="graph" :given="run.given.value" :paces="run.paces.value" :is-running="run.activation.value?.state === 'RUNNING'" :selected="selected" :inner="isInside ? picked.split('/')[1] : undefined" :is-editable="isReadable && flow !== null" :is-moved="Object.keys(layout).length > 0" :history="history" :adding="adding"
          @select="choose" @move="move" @arrange="arrange({})" @link="connect" @remove="remove" @add="adding = $event" @undo="editor?.undo()" @redo="editor?.redo()" @toggle="toggle" @define="goToFlow"
          @pick="touch" @open="isOpen.side || showSide('step')" @open-frame="showFrame" @unframe="(step, id) => setFrame(step, id, false)" @pace="pace"
        />
      </div>
      <ResizeHandle v-if="isOpen.side && !isSmall" v-model="sideWidth" axis="x" :min="240" label="Width of the panel beside the graph" />
      <aside class="flow-side" :class="{ closed: !isOpen.side }" :style="isOpen.side && !isSmall ? { width: `${sideWidth}px` } : {}">
        <div class="flow-tabs">
          <button type="button" class="flow-tab" :aria-pressed="isOpen.side && side === 'step'" @click="showSide('step')">Step</button>
          <button type="button" class="flow-tab" :aria-pressed="isOpen.side && side === 'connections'" @click="showSide('connections')">Connections</button>
          <button type="button" class="flow-tab" :aria-pressed="isOpen.side && side === 'yaml'" @click="showSide('yaml')">YAML</button>
          <button type="button" class="flow-fold" aria-label="Panel beside the graph" :title="isOpen.side ? 'Close the panel' : 'Open the panel'" :aria-expanded="isOpen.side" @click="isOpen.side ? isOpen.side = false : show('side')"><AppIcon :name="isOpen.side ? 'after' : 'before'" /></button>
        </div>
        <CodeEditor v-if="flow" v-show="side === 'yaml'" ref="editor" v-model="text" :problems="checked.problems" @history="history = $event" />
        <div v-if="side === 'connections'" class="flow-side-body">
          <ConnectionsPanel
            owner="flow" :workspace="workspace" :own="definition.connections ?? {}" :reachable="checked.connections" :modules="modules" :is-editable="isReadable && flow !== null"
            @add="(name, type, config) => edit(text => addConnection(text, name, type, config))" @remove="name => edit(text => removeConnection(text, name))"
            @rename="(from, to) => edit(text => renameConnection(text, from, to))" @set="(name, path, value) => edit(text => setConnectionSetting(text, name, path, value))"
          />
        </div>
        <div v-if="side === 'step'" class="flow-side-body">
          <StepPanel
            v-if="selected.length === 1 && isThere(selected[0]!)" :key="current" :name="current" :source="isInside ? sourceOf(current) : undefined" :pace="run.paces.value[current]" @pace="pace(current, $event)" :definition="definition" :graph="graph" :types="types" :frames="frames" :shown="shown?.step === current ? shown : undefined" :connections="checked.connections" :run-inputs="[...checked.inputs, ...variables]" :problems="checked.problems" :is-editable="isReadable"
            @rename="rename(selected[0]!, $event)" @remove="remove(selected)" @unframe="setFrame(current, $event, false)" @frame="adding = { ...below($event), after: current, at: null, link: null, isAround: true }" @link="(input, ref) => edit(text => linked(text, selected[0]!, input, ref))"
            @set-branch="(branch, takes) => edit(text => setBranch(text, current, branch, takes))" @rename-branch="(from, to) => edit(text => renameBranch(text, current, from, to))" @move-branch="(branch, by) => edit(text => moveBranch(text, current, branch, by))"
            @set="(path, value) => change(current, ['config', ...path], value)" @set-option="(option, value) => change(current, [option], value)" @set-with="(path, value) => change(current, ['with', ...path], value)"
            @pick="inner => inner ? pointOut(`${selected[0]}/${inner}`) : pick(selected[0]!)" @put-back="inner => edit(text => putBack(text, `${selected[0]}/${inner}`))"
          />
          <div v-else-if="selected.length > 1" class="step-panel">
            <h2>{{ selected.length }} steps</h2>
            <p class="setting-words">Drag any of them to move them all.</p>
            <p v-for="step in selected" :key="step"><button type="button" class="btn-link-inline" @click="select([step])">{{ step }}</button></p>
            <button type="button" class="btn-danger" :disabled="!isReadable" @click="remove(selected)"><AppIcon name="remove" />Remove these steps</button>
          </div>
          <div v-else class="step-panel">
            <p>Select a step to edit it.</p>
            <p class="setting-words"><b>Add a step.</b> Right-click the canvas.</p>
            <p class="setting-words"><b>Link steps.</b> Drag from the right side of a step to the left side of the next one. To remove a link, click it and press Delete.</p>
            <p class="setting-words"><b>Look inside a flow.</b> When a step is itself a flow, click its arrow to open it. What you change inside applies to this step only.</p>
            <p class="setting-words"><b>Wrap a step.</b> Right-click it, for example to add a retry. Click the frame to edit it, or press Delete to remove it.</p>
            <p class="setting-words"><b>Do something with failures.</b> Wrap a step in “on error”, and drag from the right side of that frame to another step.</p>
            <p class="setting-words"><b>Select several steps.</b> Drag a box around them, or hold Cmd or Ctrl and click each one.</p>
            <p class="setting-words"><b>Copy steps.</b> Use Cmd or Ctrl with C, X and V, within a flow or between flows. Steps are copied as YAML.</p>
            <p class="setting-words"><b>Move around.</b> Scroll, or hold Space and drag. To zoom, pinch, or hold Cmd or Ctrl and scroll.</p>
          </div>
        </div>
      </aside>
    </div>

    <ResizeHandle v-if="isOpen.panel && !isSmall" v-model="panelHeight" axis="y" :min="90" label="Height of the panel" />
    <section class="flow-panel" :class="{ closed: !isOpen.panel }" :style="isOpen.panel && !isSmall ? { height: `${panelHeight}px` } : {}">
      <div class="flow-tabs">
        <button v-for="one in tabs" :key="one.id" type="button" class="flow-tab" :aria-pressed="isOpen.panel && tab === one.id" @click="showTab(one.id)">
          {{ one.name }} <span v-if="one.count" class="flow-tab-count" :class="{ wrong: one.id === 'debug' }">{{ one.count }}</span><span v-if="news.includes(one.id)" class="flow-tab-new" role="img" aria-label="new" title="New" />
        </button>
        <span v-if="run.activation.value" class="flow-state">
          <span v-if="run.yaml.value !== text" title="The numbers in the graph come from the version that ran">ran a different text</span>
          <span v-if="paused.length" class="flow-paused">{{ paused.join(', ') }} paused</span>
          {{ lasted(run.activation.value, now) }}
          <StatePill :state="run.activation.value.state" />
        </span>
        <button type="button" class="flow-fold" aria-label="Panel below the graph" :title="isOpen.panel ? 'Close the panel' : 'Open the panel'" :aria-expanded="isOpen.panel" @click="isOpen.panel ? isOpen.panel = false : show('panel')"><AppIcon :name="isOpen.panel ? 'more' : 'less'" /></button>
      </div>

      <div class="flow-panel-body">
        <template v-if="tab === 'debug'">
          <ProblemLine v-for="problem in checked.problems" :key="`${problem.step} ${problem.setting} ${problem.message}`" :problem="problem" @select="pointOut" />
          <p v-if="!checked.problems.length" class="panel-empty">{{ missing.length ? `No problem. Run asks for ${missing.join(', ')}.` : 'No problem: this flow can run.' }}</p>
        </template>
        <ActivationTable v-else-if="tab === 'runs'" :of="{ flow: id }" :shown="run.activation.value?.id" />
        <MetricsView v-else-if="tab === 'metrics'" :key="`${run.activation.value?.id} ${run.activation.value?.state}`" :flow="id" :activation="run.activation.value?.id" @select="point" />
        <p v-else-if="isNew && tab === 'versions'" class="panel-empty">Save the flow first: each save makes a version.</p>
        <VersionsView v-else-if="tab === 'versions'" :key="flow?.version" :flow="id" :text="text" @restore="yaml => edit(() => yaml)" />
        <p v-else-if="!run.activation.value" class="panel-empty">This flow never ran.</p>
        <TimelineView v-else-if="tab === 'timeline'" :activation="run.activation.value" :timings="run.timings.value" :failed="failed" @select="point" />
        <LogView v-else-if="tab === 'log'" :lines="run.lines.value" @select="point" />
        <RunResults v-else :activation="run.activation.value" :outcome="run.outcome.value" :steps="isInside ? [picked] : selected" v-model:open="openResults" @select="point" />
      </div>
    </section>

    <AddStepMenu v-if="adding" :key="`${adding.x} ${adding.y}`" :modules="adding.link ? reachable(modules, definition, types, adding.link) : modules" :frames="offers" :adding="adding" @add="add" @frame="putAround" @close="adding = null" />
    <NameFlow v-if="over === 'name'" :flow="flow!" :text="text" @saved="named" @close="over = null" />
    <ShareFlow v-if="over === 'share'" :flow="id" :title="flow!.title" :text="text" :workspace="flow!.workspace" @close="over = null" />
  </main>
</template>
