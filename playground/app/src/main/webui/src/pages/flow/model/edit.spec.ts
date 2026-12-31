import { describe, expect, it } from 'vitest'
import { addBranch, addConnection, addStep, copySteps, link, moveBranch, pasteSteps, readFlow, removeBranch, removeConnection, removeSteps, renameBranch, renameConnection, renameStep, setBranch, setConnectionSetting, setOption, setSetting, setWith } from '@/pages/flow/model/edit'

const FLOW = `# The orders of a day
description: Orders   # why

steps:
  # Given by each run
  how-many: { type: flow.input-string, config: { key: orders } } # a number

  orders:
    type: shop.make-orders # made up
    in: how-many # how many
    config: { seed: 7 }

  checked:
    type: shop.check-orders
    in: orders
  convert:
    type: shop.convert
    in: [checked.valid, rates] # two
  rates:
`

describe('a graph edit', () => {
  it('adds a step like those that are there', () => {
    const text = addStep(FLOW, 'report', { type: 'flow.collect', in: ['convert'], config: { name: 'report' } })
    expect(text).toContain('  report:\n    type: flow.collect\n    in: convert\n    config: { name: report }\n')
    expect(addStep(FLOW, 'x', { type: 'a.b', in: ['', 'rates'], config: {} })).toContain('  x:\n    type: a.b\n    in: [ "", rates ]\n')
  })

  it('leaves a line before a step if the others do', () => {
    const count = { type: 'flow.count', in: ['b'], config: {} }
    expect(addStep('steps:\n  a: { type: x.y }\n\n  b: { type: x.y }\n', 'c', count)).toContain('b: { type: x.y }\n\n  c:\n')
    expect(addStep('steps:\n  a: { type: x.y }\n  b: { type: x.y }\n', 'c', count)).toContain('b: { type: x.y }\n  c:\n')
  })

  it.each(['', '# mine\n', 'steps:\n', 'steps: {}\n', 'description: x\n'])('starts from %j', text => {
    const added = addStep(text, 'a', { type: 'flow.input-string', in: [], config: {} })
    expect(added).toContain('steps:\n  a:\n    type: flow.input-string\n')
    expect(readFlow(added)!.steps).toEqual({ a: { type: 'flow.input-string' } })
  })

  it('keeps the comments, and the order', () => {
    let text = renameStep(FLOW, 'how-many', 'count')
    text = setSetting(text, 'orders', ['seed'], 8)
    text = link(text, 'convert', 1, 'orders')
    for (const comment of ['# The orders of a day', '# why', '# Given by each run', '# a number', '# made up', '# how many', '# two'])
      expect(text).toContain(comment)
    expect(Object.keys(readFlow(text)!.steps!)).toEqual(['count', 'orders', 'checked', 'convert', 'rates'])
    expect(readFlow(text)!.steps!.orders).toEqual({ type: 'shop.make-orders', in: 'count', config: { seed: 8 } })
  })

  it('unlinks what followed a step that goes, and keeps the other inputs in their place', () => {
    const { steps } = readFlow(removeSteps(FLOW, ['checked', 'how-many']))!
    expect(Object.keys(steps!)).toEqual(['orders', 'convert', 'rates'])
    expect(steps!.orders).toEqual({ type: 'shop.make-orders', config: { seed: 7 } })
    expect(steps!.convert!.in).toEqual(['', 'rates'])
  })

  it('renames the outputs that others name', () => {
    const { steps } = readFlow(renameStep(FLOW, 'checked', 'reviewed'))!
    expect(steps!.convert!.in).toEqual(['reviewed.valid', 'rates'])
    expect(readFlow(renameStep('steps:\n  1: { type: a.b }\n  c: { in: 1 }\n', '1', 'one'))!.steps).toEqual({ one: { type: 'a.b' }, c: { in: 'one' } })
  })

  it('links and unlinks', () => {
    expect(readFlow(link(FLOW, 'rates', 1, 'orders'))!.steps!.rates).toEqual({ in: ['', 'orders'] })
    expect(readFlow(link(FLOW, 'convert', 1, ''))!.steps!.convert!.in).toEqual(['checked.valid'])
    expect(readFlow(link(FLOW, 'orders', 0, ''))!.steps!.orders).not.toHaveProperty('in')
  })

  it('changes a setting at any depth', () => {
    const orders = (text: string) => readFlow(text)!.steps!.orders!.config
    let text = setSetting(FLOW, 'orders', ['limits'], { most: [] })
    text = setSetting(text, 'orders', ['limits', 'most', 0], { of: 'a' })
    text = setSetting(text, 'orders', ['limits', 'most', 0, 'count'], 3)
    expect(orders(text)).toEqual({ seed: 7, limits: { most: [{ of: 'a', count: 3 }] } })
    expect(orders(setSetting(text, 'orders', ['limits'], undefined))).toEqual({ seed: 7 })
    expect(orders(setSetting(FLOW, 'orders', ['seed'], undefined))).toBeUndefined()
    expect(orders(setSetting(FLOW, 'rates', ['on'], '2026'))).toEqual({ seed: 7 })
    expect(setSetting(FLOW, 'rates', ['on'], '2026')).toContain('config: { on: "2026" }')
    expect(readFlow(setOption(FLOW, 'orders', 'maxParallelism', 4))!.steps!.orders!.maxParallelism).toBe(4)
    const once = setOption(FLOW, 'orders', 'nonFatal', true)
    expect(readFlow(once)!.steps!.orders!.nonFatal).toBe(true)
    expect(readFlow(setOption(once, 'orders', 'nonFatal', undefined))).toEqual(readFlow(FLOW))
  })

  it('calls a step through something, with or without settings', () => {
    let text = setWith(FLOW, 'orders', ['resilience.retry'], {})
    expect(text).toContain('with: { resilience.retry: {} }')
    text = setWith(text, 'orders', ['resilience.retry', 'attempts'], 5)
    expect(readFlow(text)!.steps!.orders!.with).toEqual({ 'resilience.retry': { attempts: 5 } })
    text = setWith(text, 'orders', ['resilience.retry', 'attempts'], undefined)
    expect(readFlow(text)!.steps!.orders!.with).toEqual({ 'resilience.retry': {} })
    expect(readFlow(setWith(text, 'orders', ['resilience.retry'], undefined))).toEqual(readFlow(FLOW))
    /* Written by hand, with nothing after it */
    expect(readFlow(setWith('steps:\n  a:\n    with:\n      x.y:\n', 'a', ['x.y', 'z'], 1))!.steps!.a!.with).toEqual({ 'x.y': { z: 1 } })
  })

  it('sends the failures of a step to others', () => {
    const branches = (text: string) => Object.entries(readFlow(text)!.steps!.checked!.onError ?? {})
    let text = addBranch(FLOW, 'checked', 'other', {})
    expect(text).toContain('    in: orders\n    onError: { other: {} }\n')
    /* Before the one that would leave it nothing */
    text = addBranch(text, 'checked', 'gone', { matching: '' })
    text = addBranch(text, 'checked', 'late', { if: '' })
    text = setBranch(text, 'checked', 'gone', { matching: 'HTTP 404' })
    text = setBranch(text, 'checked', 'late', { if: 'rates' })
    text = link(text, 'convert', 1, 'checked.gone')
    expect(branches(text)).toEqual([['gone', { matching: 'HTTP 404' }], ['late', { if: 'rates' }], ['other', {}]])

    expect(branches(moveBranch(text, 'checked', 'late', -1)).map(([name]) => name)).toEqual(['late', 'gone', 'other'])
    expect(branches(moveBranch(text, 'checked', 'gone', 1)).map(([name]) => name)).toEqual(['late', 'gone', 'other'])
    expect(moveBranch(text, 'checked', 'gone', -1)).toBe(text)
    expect(branches(setBranch(text, 'checked', 'late', { matching: '' }))[1]).toEqual(['late', { matching: '' }])
    expect(branches(addBranch(setBranch(text, 'checked', 'late', { type: 'IOException' }), 'checked', 'more', { type: '' })).slice(1)).toEqual([['late', { type: 'IOException' }], ['more', { type: '' }], ['other', {}]])

    const renamed = readFlow(renameBranch(text, 'checked', 'gone', 'unknown'))!.steps!
    expect([Object.keys(renamed.checked!.onError!), renamed.convert!.in]).toEqual([['unknown', 'late', 'other'], ['checked.valid', 'checked.unknown']])
    text = removeBranch(text, 'checked', 'gone')
    expect(readFlow(text)!.steps!.convert!.in).toEqual(['checked.valid'])
    text = removeBranch(removeBranch(text, 'checked', 'late'), 'checked', 'other')
    expect(readFlow(text)!.steps!.checked).toEqual({ type: 'shop.check-orders', in: 'orders' })
  })

  it('follows what decides on a failure', () => {
    const text = 'steps:\n  a: { type: x.y } # first\n  b:\n    type: x.y\n    onError:\n      404: { if: a.out } # gone\n      other:\n  c: { type: x.z, in: b.404 }\n'
    const decides = (text: string, step = 'b') => readFlow(text)!.steps![step]!.onError!['404']
    expect(renameStep(text, 'a', 'z')).toBe(text.replace('  a:', '  z:').replace('a.out', 'z.out'))
    expect(decides(removeSteps(text, ['a']))).toEqual({ if: '' })
    expect(decides(copySteps(text, ['b', 'c']))).toEqual({ if: '' })
    expect(decides(pasteSteps(text, text, () => false).text, 'b-2')).toEqual({ if: 'a-2.out' })
    expect(renameBranch(text, 'b', '404', 'gone')).toContain('gone: { if: a.out } # gone')
    expect(readFlow('steps:\n  a: { onError: 3 }')).toBeNull()
    expect(readFlow('steps:\n  a: { onError: { b: text } }')).toBeNull()
  })

  it('puts the connections of a flow before its steps', () => {
    let text = addConnection(FLOW, 'mine', 's3', {})
    expect(text).toContain('# why\n\nconnections:\n  mine:\n    type: s3\n\nsteps:\n  # Given by each run\n')
    text = setConnectionSetting(text, 'mine', ['accessKey', 'secret'], 'KEY')
    text = setConnectionSetting(text, 'mine', ['region'], 'eu-west-3')
    text = setOption(text, 'orders', 'connection', 'mine')
    expect(text).toContain('type: shop.make-orders # made up\n    connection: mine\n    in: how-many')
    text = renameConnection(text, 'mine', 'store')
    expect(readFlow(text)!.connections).toEqual({ store: { type: 's3', config: { accessKey: { secret: 'KEY' }, region: 'eu-west-3' } } })
    expect(readFlow(text)!.steps!.orders!.connection).toBe('store')

    /* What is left out leaves no empty record behind it */
    text = setConnectionSetting(text, 'store', ['accessKey', 'secret'], undefined)
    expect(readFlow(text)!.connections!.store!.config).toEqual({ region: 'eu-west-3' })
    text = setOption(removeConnection(text, 'store'), 'orders', 'connection', undefined)
    expect(readFlow(text)).toEqual(readFlow(FLOW))
    expect(text).not.toContain('connections')
    expect(readFlow(addConnection('', 'a', 'http', { base: 'x' }))!.connections).toEqual({ a: { type: 'http', config: { base: 'x' } } })
  })

  it('copies steps with the links between them, and the connections that they name', () => {
    const text = 'description: x\nconnections:\n  one: { type: http }\n  two: { type: s3 }\nsteps:\n  a: { type: x.y } # first\n  b: { type: x.y, connection: two, in: [a, c.out] }\n  c: { type: x.z, in: b, inside: { d: { connection: one } } }\n'
    expect(copySteps(text, ['b', 'c'])).toBe('connections:\n  one: { type: http }\n  two: { type: s3 }\nsteps:\n  b: { type: x.y, connection: two, in: [ "", c.out ] }\n  c: { type: x.z, in: b, inside: { d: { connection: one } } }\n')
    expect(copySteps(text, ['a'])).toBe('steps:\n  a: { type: x.y } # first\n')
    expect(copySteps(text, ['b'])).toBe('connections:\n  two: { type: s3 }\nsteps:\n  b: { type: x.y, connection: two }\n')
  })

  it('pastes steps under names that are free', () => {
    const copied = 'connections:\n  one: { type: http }\n  two: { type: s3 }\nsteps:\n  a: { type: x.y } # first\n  a-2: { type: x.y, connection: two, in: [a.out, other] }\n'
    const { text, names } = pasteSteps('connections:\n  one: { type: jdbc }\n\nsteps:\n  a: { type: x.y }\n', copied, () => false)
    expect(text).toBe('connections:\n  one: { type: jdbc }\n  two: { type: s3 }\n\nsteps:\n  a: { type: x.y }\n  a-2: { type: x.y } # first\n  a-3: { type: x.y, connection: two, in: [ a-2.out, other ] }\n')
    expect([...names]).toEqual([['a', 'a-2'], ['a-2', 'a-3']])
    expect(pasteSteps('', 'steps:\n  a: { type: x.y }\n', () => false).text).toBe('steps:\n  a: { type: x.y }\n')
    expect(pasteSteps('steps:\n  a: { type: x.y }\n\n  b: { type: x.y }\n', 'steps:\n  c: { type: x.y }\n', () => false).text).toContain('b: { type: x.y }\n\n  c:')
  })

  it('gives a free name to what has to be named', () => {
    const { text } = pasteSteps('steps:\n  a: { type: x.show, config: { name: seen } }\n', 'steps:\n  b: { type: x.show, config: { name: seen, first: 2 } }\n  c: { type: x.show, config: { name: seen-2 } }\n  d: { type: x.go, config: { name: seen } }\n', type => type === 'x.show')
    expect(text).toBe('steps:\n  a: { type: x.show, config: { name: seen } }\n  b: { type: x.show, config: { name: seen-2, first: 2 } }\n  c: { type: x.show, config: { name: seen-3 } }\n  d: { type: x.go, config: { name: seen } }\n')
  })

  it('changes nothing else the second time', () => {
    const once = setSetting(FLOW, 'orders', ['seed'], 8)
    expect(setSetting(once, 'orders', ['seed'], 9)).toBe(once.replace('seed: 8', 'seed: 9'))
  })
})

describe('readFlow', () => {
  it.each(['steps:\n  a: {', 'a: 1\na: 2', 'steps: 3', '- a', 'steps:\n  a: text', 'steps:\n  a: { config: 3 }', 'connections: 3', 'connections:\n  a: text'])('can’t draw %j', text => {
    expect(readFlow(text)).toBeNull()
  })

  it('reads what is being written', () => {
    expect(readFlow('')).toEqual({ connections: {}, steps: {} })
    expect(readFlow('connections:\n  a:\n')!.connections).toEqual({ a: {} })
    expect(readFlow('steps:\n  a:\n  b: { in: [null] }')!.steps).toEqual({ a: {}, b: { in: [null] } })
  })
})
