import { expect, it } from 'vitest'
import { ofJson, toJson } from '@/pages/flow/model/formats'

it('goes from YAML to JSON and back', () => {
  const flow = { description: 'Adds up', steps: { a: { type: 'flow.text', config: { text: 'yes', code: '012', at: '2026-01-02', many: [1, null], sql: 'select 1\nfrom x' } }, b: { type: 'flow.collect', in: 'a' } } }
  expect(JSON.parse(toJson(ofJson(JSON.stringify(flow)))!)).toEqual(flow)
  expect(ofJson('{"steps": {"a": {"text": "yes", "code": "1_000"}}}')).toBe('steps:\n  a:\n    text: "yes"\n    code: "1_000"\n')
  expect(toJson('steps: # none\n  a: { type: x }\n')).toBe('{\n  "steps": {\n    "a": {\n      "type": "x"\n    }\n  }\n}\n')
})

it('tells that a text can not be read', () => {
  expect(toJson('a: [1')).toBeNull()
  expect(() => ofJson('a: 1')).toThrow("This isn't JSON: ")
})
