import type { Edge } from '@xyflow/vue'
import { flushPromises, mount } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import type { Step, StepType } from '@/domain/flow'
import FlowCanvas from '@/pages/flow/components/FlowCanvas.vue'
import { framesOf } from '@/pages/flow/model/around'
import { graphOf } from '@/pages/flow/model/graph'
import { insideOf } from '@/pages/flow/model/inside'

/* What only a browser that draws has */
vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} })
vi.stubGlobal('DOMMatrixReadOnly', class { m22 = 1 })

const TYPE: StepType = { type: 'x.go', description: '', kind: 'pipe', connection: null, options: [], settings: {}, inputs: [{ name: 'value', type: 'T', accepts: ['T'], isSetting: false }], outputs: [{ name: 'value', type: 'T' }] }
const graph = graphOf({ steps: { a: { type: 'x.go' }, b: { type: 'x.go', in: 'a' } } }, new Map([['x.go', TYPE]]), [])
const canvasOf = (selected: string[], isEditable = true) => mount(FlowCanvas, { attachTo: document.body, props: { graph, given: {}, paces: {}, isRunning: false, selected, isEditable, isMoved: false, history: { undo: 0, redo: 0 } } })
const press = (canvas: ReturnType<typeof canvasOf>, key: string) => (canvas.vm as unknown as { press: (event: KeyboardEvent) => void }).press(new KeyboardEvent('keydown', { key }))

it('draws the steps, and removes those that are selected', async () => {
  const canvas = canvasOf(['b'])
  await flushPromises()
  expect(canvas.findAll('.step-title b').map(step => step.text())).toEqual(['a', 'b'])
  expect(canvas.findAll('.step.selected b').map(step => step.text())).toContain('b')
  press(canvas, 'x')
  expect(canvas.emitted('remove')).toBeUndefined()
  press(canvas, 'Delete')
  expect(canvas.emitted('remove')).toEqual([[['b'], []]])
  canvas.unmount()
})

it('draws the links of the text, and one that was let go', async () => {
  const wrong = graphOf({ steps: { a: { type: 'x.go' }, b: { type: 'x.go', in: 'c' }, c: { type: 'x.go', in: 'b' } } }, new Map([['x.go', TYPE]]), [])
  const canvas = canvasOf([])
  const links = () => (canvas.findComponent({ name: 'VueFlow' }).props('edges') as Edge[]).map(edge => `${edge.source} ${edge.target}`)
  await canvas.setProps({ graph: wrong, adding: { x: 0, y: 0, after: null, at: { x: 9, y: 9 }, link: { step: 'a', port: 'value', isOutput: true } } })
  await flushPromises()
  expect(links()).toEqual(['c b', 'b c', 'a loose end'])
  await canvas.setProps({ adding: null })
  expect(links()).toEqual(['c b', 'b c'])

  /* One that is in a setting is changed there: it can't be selected, nor removed */
  const taking = graphOf({ steps: { a: { type: 'x.go' }, b: { type: 'x.go' } } }, new Map([['x.go', TYPE]]), [], {}, {}, [], [{ key: 'day', schema: {}, step: 'a', takenBy: [{ step: 'b', setting: 'first', input: null }] }])
  await canvas.setProps({ graph: taking, selected: ['b'] })
  const [edge] = canvas.findComponent({ name: 'VueFlow' }).props('edges') as Edge[]
  expect(edge).toMatchObject({ source: 'a', target: 'b', targetHandle: 'in first', class: 'for-settings near', selectable: false })
  expect(canvas.findAll('.vue-flow__handle.for-settings')).toHaveLength(1)
  /* Below the input that can be linked */
  expect(canvas.findAll('.vue-flow__node[data-id="b"] .vue-flow__handle.target').map(port => port.classes('connectable'))).toEqual([true, false])
  expect(canvas.get('.vue-flow__node[data-id="b"] .step-setting').text()).toBe('first')
  expect(canvas.get('.canvas-legend').text()).toContain('in a setting')
  canvas.unmount()
})

it('puts something around the step that is selected, and takes it off', async () => {
  const frames = framesOf([{ name: 'x', description: '', pictogram: null, connection: null, types: [], wrappers: [{ wrapper: 'x.retry', description: '', settings: {} }] }])
  const type = { ...TYPE, options: ['nonFatal', 'with'] }
  const canvas = canvasOf(['b'])
  await canvas.setProps({ graph: graphOf({ steps: { a: { type: 'x.go' }, b: { type: 'x.go', in: 'a', with: { 'x.retry': {} } } } }, new Map([['x.go', type]]), [], {}, {}, frames) })
  await flushPromises()
  expect(canvas.findAll('.frame-add')).toHaveLength(1)
  await canvas.find('.frame-add').trigger('click')
  expect(canvas.emitted('add')).toMatchObject([[{ after: 'b', isAround: true }]])
  await canvas.find('.frame button').trigger('click')
  expect(canvas.emitted('openFrame')).toEqual([['b', 'x.retry']])
  await canvas.find('.frame button').trigger('keydown', { key: 'Delete' })
  expect(canvas.emitted('unframe')).toEqual([['b', 'x.retry']])
  await canvas.setProps({ isEditable: false })
  expect(canvas.findAll('.frame-add')).toHaveLength(0)
  canvas.unmount()
})

it('has ports on what goes on when a step fails', async () => {
  const canvas = canvasOf([])
  const failing = (onError: Step['onError']) => graphOf({ steps: { a: { type: 'x.go' }, b: { type: 'x.go', onError }, c: { type: 'x.go', in: 'b.late' } } }, new Map([['x.go', TYPE]]), [{ step: 'b', setting: 'onError.other', message: 'is wrong' }])
  await canvas.setProps({ graph: failing({ late: { if: 'a' }, other: {} }), given: { b: { late: 3 } } })
  await flushPromises()
  const ports = () => canvas.findAll('.frame .vue-flow__handle').map(port => [port.attributes('data-handleid'), port.classes('target')])
  expect(ports()).toEqual([['other', false], ['if late', true], ['late', false]])
  expect(canvas.findAll('.frame-output').map(one => one.text())).toEqual(['other', 'late 3'])
  expect(canvas.findAll('.frame.wrong')).toHaveLength(1)
  /* What decides is a value like any other */
  expect((canvas.findComponent({ name: 'VueFlow' }).props('edges') as Edge[]).map(edge => [edge.id, edge.class])).toEqual([['c/0', 'of-failure '], ['b/if late', '']])
  expect(canvas.get('.canvas-legend').text()).toContain('on error')
  await canvas.setProps({ graph: failing({ late: { matching: 'x' }, other: {} }) })
  expect(ports()).toEqual([['other', false], ['late', false]])
  canvas.unmount()
})

it('opens the panel of a step that is clicked twice, and shows what is inside a slice', async () => {
  const types = new Map([['x.go', TYPE], ['x.all', { ...TYPE, type: 'x.all', kind: 'slice' }]])
  const inside = insideOf({ inputs: { value: 'in0' }, nodes: [{ id: 'n0', kind: 'pipe', label: 'go', at: 'x.go', slices: [], from: ['in0'], settings: [], step: { type: 'x.go' } }], outputs: { value: 'n0' } })
  const canvas = canvasOf([])
  await canvas.setProps({ graph: graphOf({ steps: { a: { type: 'x.go' }, b: { type: 'x.all', in: 'a' } } }, types, [], {}, { b: inside }), paces: { a: 'GO_ON' } })
  await flushPromises()
  const counts = () => [canvas.emitted('open')?.length ?? 0, canvas.emitted('toggle')?.length ?? 0]
  await canvas.get('[data-id="a"] .step-title').trigger('dblclick')
  expect(counts()).toEqual([1, 0])
  await canvas.get('[data-id="b"] .step-title').trigger('dblclick')
  expect(counts()).toEqual([2, 1])
  /* The slice stays open for a step inside it */
  await canvas.get('[data-inner="go"]').trigger('dblclick')
  expect(counts()).toEqual([3, 1])
  /* Someone who pauses and goes on at once doesn't ask for the panel */
  await canvas.get('.pace button').trigger('dblclick')
  expect(counts()).toEqual([3, 1])
  canvas.unmount()
})

it('changes nothing in a text that can’t be read', async () => {
  const canvas = canvasOf(['b'], false)
  await flushPromises()
  press(canvas, 'Delete')
  await canvas.findAll('button').find(button => button.text() === 'Add a step')!.trigger('click')
  expect(canvas.emitted()).not.toHaveProperty('remove')
  expect(canvas.emitted()).not.toHaveProperty('add')
  canvas.unmount()
})
