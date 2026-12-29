import { describe, expect, it } from 'vitest'
import type { Step } from '@/domain/flow'
import { changed, problemsOf, setInside, writtenAt } from '@/pages/flow/model/changes'
import { putBack, readFlow, renameConnection } from '@/pages/flow/model/edit'

const TEXT = `steps:
  few:
    type: flows.orders # some of them
  many: { type: flows.orders }
`
const SOURCE: Step = { type: 'shop.check', connection: 'store', in: 'orders', config: { least: 10, words: [{ of: 'a', count: 1 }] }, with: { 'x.retry': { attempts: 2 } }, nonFatal: true }
const inside = (text: string, step = 'few') => readFlow(text)!.steps![step]!.inside

describe('a change inside a flow', () => {
  it('is only what differs', () => {
    let text = setInside(TEXT, 'few/checked', SOURCE, ['config', 'least'], 20)
    expect(text).toBe('steps:\n  few:\n    type: flows.orders # some of them\n    inside:\n      checked:\n        config: { least: 20 }\n  many: { type: flows.orders }\n')
    text = setInside(text, 'few/checked', SOURCE, ['connection'], 'mine')
    text = setInside(text, 'few/other', { type: 'shop.other' }, ['maxParallelism'], 4)
    expect(inside(text)).toEqual({ checked: { connection: 'mine', config: { least: 20 } }, other: { maxParallelism: 4 } })
    expect(changed(SOURCE, writtenAt(readFlow(text)!, 'few/checked'))).toEqual({ ...SOURCE, connection: 'mine', config: { ...SOURCE.config, least: 20 } })

    text = setInside(text, 'few/checked', SOURCE, ['config', 'least'], 10)
    text = setInside(text, 'few/checked', SOURCE, ['connection'], undefined)
    expect(inside(text)).toEqual({ other: { maxParallelism: 4 } })
    expect(setInside(text, 'few/other', { type: 'shop.other' }, ['maxParallelism'], undefined)).toBe(TEXT)
    expect(inside(setInside(TEXT, 'many/checked', SOURCE, ['config', 'least'], 20), 'many')).toEqual({ checked: { config: { least: 20 } } })
  })

  it('has the whole of a list', () => {
    const text = setInside(TEXT, 'few/checked', SOURCE, ['config', 'words', 0, 'count'], 3)
    expect(inside(text)).toEqual({ checked: { config: { words: [{ of: 'a', count: 3 }] } } })
    expect(inside(setInside(text, 'few/checked', SOURCE, ['config', 'words', 0, 'of'], undefined))).toEqual({ checked: { config: { words: [{ count: 3 }] } } })
    expect(setInside(text, 'few/checked', SOURCE, ['config', 'words', 0, 'count'], 1)).toBe(TEXT)
  })

  it('has all that goes around the step, even if it is nothing', () => {
    let text = setInside(TEXT, 'few/checked', SOURCE, ['with', 'x.limit'], {})
    expect(inside(text)).toEqual({ checked: { with: { 'x.retry': { attempts: 2 }, 'x.limit': {} } } })
    text = setInside(text, 'few/checked', SOURCE, ['with', 'x.limit'], undefined)
    expect(text).toBe(TEXT)
    text = setInside(text, 'few/checked', SOURCE, ['with', 'x.retry'], undefined)
    text = setInside(text, 'few/checked', SOURCE, ['nonFatal'], undefined)
    expect(inside(text)).toEqual({ checked: { with: {}, nonFatal: false } })
    expect(putBack(text, 'few/checked')).toBe(TEXT)
  })

  it('follows the name of a connection', () => {
    const text = 'connections: { a: { type: x } }\nsteps:\n  few: { type: f, inside: { one: { connection: a, inside: { two: { connection: a } } }, none: } }\n'
    expect(renameConnection(text, 'a', 'b')).toBe(text.replaceAll('a:', 'b:').replaceAll('connection: a', 'connection: b'))
  })

  it('has the problems of its step', () => {
    const of = (setting: string | null) => ({ step: 'few', setting, message: 'is wrong' })
    const problems = [of('inside.checked.least'), of('inside.checked'), of('inside.checked-again.least'), of('orders'), of(null), { ...of('inside.checked'), step: 'many' }]
    expect(problemsOf(problems, 'few/checked').map(problem => problem.setting)).toEqual(['least', null])
    expect(problemsOf(problems, 'few')).toHaveLength(5)
  })

  it('can’t be read when it isn’t one', () => {
    expect(readFlow('steps: { a: { inside: [] } }')).toBeNull()
    expect(readFlow('steps: { a: { inside: { b: 3 } } }')).toBeNull()
    expect(readFlow('steps: { a: { inside: { b: } } }')).not.toBeNull()
  })
})
