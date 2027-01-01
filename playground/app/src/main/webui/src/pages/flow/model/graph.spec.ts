import { describe, expect, it } from 'vitest'
import type { StepType } from '@/domain/flow'
import { graphOf, rowsOf } from '@/pages/flow/model/graph'

const type = (name: string, inputs: string[], outputs: string[]): StepType => ({
  type: name, description: '', kind: 'pipe', connection: null, options: [], settings: {},
  inputs: inputs.map(one => ({ name: one, type: 'java.lang.Object', accepts: ['java.lang.Object'], isSetting: false })), outputs: outputs.map(one => ({ name: one, type: 'java.lang.Object' })),
})
const TYPES = new Map([type('start', [], ['value']), type('split', ['value'], ['left', 'right']), type('join', ['a', 'b'], ['value'])].map(one => [one.type, one]))

describe('graphOf', () => {
  it('links the outputs that are named', () => {
    const { links } = graphOf({ steps: { s: { type: 'start' }, two: { type: 'split', in: 's' }, one: { type: 'join', in: ['two.right', 's'] } } }, TYPES, [])
    expect(links).toEqual([
      { id: 'two/0', from: 's', output: 'value', to: 'two', input: 'value' },
      { id: 'one/0', from: 'two', output: 'right', to: 'one', input: 'a' },
      { id: 'one/1', from: 's', output: 'value', to: 'one', input: 'b' },
    ])
  })

  it('draws a flow that is being written', () => {
    const graph = graphOf({ steps: { a: {}, b: { type: 'nope', in: ['a', 'gone', ''] }, c: { type: 'split', in: 'b' }, d: { type: 'start', in: 'c.nope' } } }, TYPES, [{ step: 'a', setting: null, message: 'has no type' }])
    expect(graph.steps.map(step => step.name)).toEqual(['a', 'b', 'c', 'd'])
    expect(graph.steps[0]!.problems).toEqual(['has no type'])
    expect(graph.links.map(link => link.id)).toEqual(['b/0', 'c/0'])
  })

  it('puts an input before the steps that have it in their settings', () => {
    const input = { key: 'day', schema: {}, step: 's', takenBy: [{ step: 'two', setting: 'with.retry.times', input: null }, { step: 'gone', setting: 'x', input: null }] }
    const { steps, links, settings } = graphOf({ steps: { two: { type: 'split' }, s: { type: 'start' } } }, TYPES, [], {}, {}, [], [input, { ...input, step: 'gone' }])
    expect([links, settings]).toEqual([[], [{ id: 's in two with.retry.times', from: 's', output: 'value', to: 'two', setting: 'with.retry.times', input: 'in with.retry.times' }]])
    expect(steps[1]!.place.x).toBeLessThan(steps[0]!.place.x)
    /* One row for its input, and one for the setting, beside its two outputs */
    expect(steps.map(step => [step.settings, rowsOf(step)])).toEqual([[[{ name: 'in with.retry.times', label: 'retry.times' }], 2], [[], 1]])
  })

  it('has a row for each setting that takes an input, unless it is an input of the step', () => {
    const takers = (setting: string, input: string | null = null) => ({ step: 'two', setting, input })
    const input = { key: 'day', schema: {}, step: 's', takenBy: [takers('first'), takers('name'), takers('value', 'value')] }
    const { steps, settings } = graphOf({ steps: { s: { type: 'start' }, t: { type: 'start' }, two: { type: 'split' } } }, TYPES, [], {}, {}, [], [input, { ...input, key: 'other', step: 't', takenBy: [takers('name')] }])
    expect(settings.map(one => one.input)).toEqual(['in first', 'in name', 'value', 'in name'])
    expect(steps[2]!.settings.map(one => one.label)).toEqual(['first', 'name'])
    expect(rowsOf(steps[2]!)).toBe(3)
  })

  it('links the failures of a step, and what decides on them', () => {
    const steps = { s: { type: 'start' }, two: { type: 'split', in: 's', onError: { late: { if: 's' }, lost: { if: 'gone' }, other: null } }, one: { type: 'join', in: ['two.other', 'two.right'] } }
    const { steps: views, links } = graphOf({ steps }, TYPES, [])
    expect(links).toEqual([
      { id: 'two/0', from: 's', output: 'value', to: 'two', input: 'value' },
      { id: 'one/0', from: 'two', output: 'other', to: 'one', input: 'a', isFailure: true },
      { id: 'one/1', from: 'two', output: 'right', to: 'one', input: 'b' },
      { id: 'two/if late', from: 's', output: 'value', to: 'two', input: 'if late' },
    ])
    expect(views[1]!.around.map(frame => frame.output)).toEqual(['other', 'lost', 'late'])
  })

  it('orders the steps by the ports that they are linked to', () => {
    const steps = { a: { type: 'start' }, b: { type: 'start' }, c: { type: 'join', in: ['b', 'a'] } }
    const [a, b] = graphOf({ steps }, TYPES, []).steps
    expect(b!.place.y).toBeLessThan(a!.place.y)
  })

  it('orders what follows the failures of a step as the frames that they leave from', () => {
    const steps = { s: { type: 'start' }, two: { type: 'split', in: 's', onError: { gone: { matching: '404' }, other: {} } }, main: { type: 'split', in: 'two' }, gone: { type: 'split', in: 'two.gone' }, other: { type: 'split', in: 'two.other' } }
    const { steps: views } = graphOf({ steps }, TYPES, [])
    const after = views.slice(2).sort((one, other) => one.place.y - other.place.y)
    /* The one that is tried last is the outermost, and the result leaves from below them all */
    expect(after.map(step => step.name)).toEqual(['other', 'gone', 'main'])
  })

  it('draws nothing from nothing', () => {
    expect(graphOf({}, TYPES, [])).toEqual({ steps: [], links: [], settings: [] })
  })
})
