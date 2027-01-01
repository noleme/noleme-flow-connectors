<script setup lang="ts">
import { Handle, Position, useVueFlow } from '@xyflow/vue'
import { computed, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import KindIcon from '@/components/KindIcon.vue'
import ModuleIcon from '@/components/ModuleIcon.vue'
import type { Pace } from '@/domain/activation'
import { familyOf, kindOf } from '@/domain/families'
import PaceButtons from '@/pages/flow/components/PaceButtons.vue'
import { branchOf, told, type FrameSet } from '@/pages/flow/model/around'
import { FRAME, rowsOf, widthOf, type StepView } from '@/pages/flow/model/graph'
import type { InnerView } from '@/pages/flow/model/inside'

/* Vue Flow gives a node many attributes that aren't for its element */
defineOptions({ inheritAttrs: false })
const props = defineProps<{
  data: { step: StepView; inner?: string; given: Record<string, number>; pace?: Pace; setPace: (pace: Pace) => void; isEditable: boolean; toggle: () => void; define?: () => void; frame: (event: MouseEvent) => void; openFrame: (id: string) => void; unframe: (id: string) => void }
  selected?: boolean
}>()
const step = computed(() => props.data.step)
const settingAt = (row: number) => step.value.settings[row - 1 - step.value.inputs.length]
/* A setting can take the row of another, or a wrapper have another port, and the step stays as high as it was */
const { updateNodeInternals } = useVueFlow()
watch(() => [...step.value.settings.map(one => one.name), ...step.value.around.flatMap(({ input, output }) => [input, output])].join('\n'), () => updateNodeInternals([step.value.name]), { flush: 'post' })
const depth = computed(() => step.value.around.length)
const placeOf = (index: number) => ({ top: `${index * FRAME.top}px`, left: `${index * FRAME.side}px`, right: `${index * FRAME.side}px`, bottom: `${index * FRAME.side}px` })
function isWrong({ id }: FrameSet) {
  const at = branchOf(id) === undefined ? `with.${id}` : id
  return step.value.problems.some(problem => problem.startsWith(`${at}.`) || problem.startsWith(`${at} `))
}

const titleOf = ({ title, here }: InnerView) => [title, here?.isChanged && 'Changed here', ...(here?.around ?? []).map(frame => `wrapped in ${frame.name} ${told(frame)}`), ...(here?.problems ?? [])].filter(Boolean).join('\n')

/* Not every browser gives the focus to a button that is clicked, and Delete would then be for the step */
function open(event: MouseEvent, id: string) {
  (event.currentTarget as HTMLElement).focus()
  props.data.openFrame(id)
}
</script>

<template>
  <button v-if="selected && data.isEditable && step.hasRoom" type="button" class="frame-add nodrag" title="For example, retry it or continue when it fails" @click.stop="data.frame($event)"><AppIcon name="add" />Wrap it</button>
  <div v-for="(frame, index) in step.around" :key="frame.id" class="frame" :class="{ wrong: isWrong(frame), loose: frame.id === 'nonFatal', 'of-failure': frame.output }" :style="placeOf(index)">
    <Handle v-if="frame.input" :id="frame.input" class="of-failure" type="target" :position="Position.Left" />
    <Handle v-if="frame.output" :id="frame.output" class="of-failure" type="source" :position="Position.Right" />
    <button type="button" :title="[frame.name, told(frame), frame.description].filter(Boolean).join('\n')" @click="open($event, frame.id)" @keydown.delete.stop="data.unframe(frame.id)"><ModuleIcon :path="frame.pictogram" /><b>{{ frame.name }}</b> <span class="frame-told">{{ told(frame) }}</span><span v-if="frame.output" class="frame-output">{{ frame.output }} <b v-if="data.given[frame.output]" class="step-given" title="How many values it took">{{ data.given[frame.output] }}</b></span></button>
  </div>
  <div class="step" :style="{ width: `${widthOf(step)}px`, margin: `${depth * FRAME.top}px ${depth * FRAME.side}px ${depth * FRAME.side}px` }" :class="[`of-${familyOf(step.type?.kind)}`, { wrong: step.problems.length, selected }]" :title="step.problems.join('\n') || step.type?.description">
    <button v-if="step.type?.kind === 'slice'" type="button" class="step-open nodrag" :aria-expanded="step.inside !== undefined" :aria-label="`What is in ${step.name}`" :title="step.inside ? 'Collapse' : 'Show what is inside'" @click.stop="data.toggle()"><AppIcon :name="step.inside ? 'less' : 'more'" /></button>
    <button v-if="step.inside && data.define" type="button" class="step-define nodrag" :title="`Go to the flow ${step.typeName}, to edit it`" @click.stop="data.define"><AppIcon name="goTo" />Open flow</button>
    <PaceButtons v-if="data.pace" class="nodrag" :step="step.name" :pace="data.pace" @pace="data.setPace" @dblclick.stop />
    <div class="step-title">
      <span class="step-kind" :title="`It ${kindOf(step.type?.kind).does}`"><KindIcon :kind="step.type?.kind" /></span>
      <b>{{ step.name }}</b>
      <span>{{ step.typeName }}<template v-if="step.connection">, {{ step.connection }}</template></span>
    </div>
    <div v-for="row in rowsOf(step)" :key="row" class="step-ports">
      <span class="step-port">
        <template v-if="step.inputs[row - 1]">
          <Handle :id="step.inputs[row - 1]!.name" type="target" :position="Position.Left" />{{ step.inputs[row - 1]!.label }}
        </template>
        <template v-else-if="settingAt(row)">
          <Handle :id="settingAt(row)!.name" class="for-settings" type="target" :position="Position.Left" :is-connectable="false" /><span class="step-setting" :title="settingAt(row)!.label">{{ settingAt(row)!.label }}</span>
        </template>
      </span>
      <span class="step-port out">
        <template v-if="step.outputs[row - 1]">
          {{ step.outputs[row - 1]!.label }} <b v-if="data.given[step.outputs[row - 1]!.name]" class="step-given" title="How many values it gave">{{ data.given[step.outputs[row - 1]!.name] }}</b>
          <Handle :id="step.outputs[row - 1]!.name" type="source" :position="Position.Right" />
        </template>
      </span>
    </div>
    <div v-if="step.inside" class="step-inside" :style="{ height: `${step.inside.height}px` }">
      <svg :width="step.inside.width" :height="step.inside.height" aria-hidden="true"><path v-for="line in step.inside.lines" :key="line" :d="line" /><path v-for="line in step.inside.settings" :key="line" class="for-settings" :d="line" /></svg>
      <component
        :is="node.step ? 'button' : 'span'" v-for="node in step.inside.nodes" :key="node.id" :type="node.step && 'button'" :data-inner="node.step && node.label" :title="titleOf(node)"
        :class="node.kind ? ['inner', `of-${familyOf(node.kind)}`, { changed: node.here?.isChanged, wrong: node.here?.problems.length, selected: selected && data.inner === node.label }] : 'inner-port'"
        :style="{ left: `${node.x}px`, top: `${node.y}px`, width: `${node.width}px`, height: `${node.height}px` }"
      >
        <KindIcon v-if="node.kind" :kind="node.kind" /><b>{{ node.label }}</b><ModuleIcon v-for="frame in node.here?.around" :key="frame.id" :path="frame.pictogram" />
      </component>
    </div>
  </div>
</template>
