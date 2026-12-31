import { expect, it } from 'vitest'
import { commandOf } from '@/services/tools/commands'

const BODY = { day: '2026-12-25', name: "it's me", codes: ["it's"], many: 1, file: '@home' }

it('writes a request for curl', () => {
  expect(commandOf('curl', 'POST', 'http://x/f', { 'X-API-Key': 'YOUR_KEY' }, BODY).split(' \\\n  ')).toEqual([
    'curl http://x/f', '-H "X-API-Key: YOUR_KEY"', '-H "Content-Type: application/json"',
    `-d '{"day":"2026-12-25","name":"it'\\''s me","codes":["it'\\''s"],"many":1,"file":"@home"}'`,
  ])
})

it('writes a request for HTTPie, with a field for each input', () => {
  expect(commandOf('httpie', 'POST', 'http://x/f', { 'X-API-Key': 'YOUR_KEY' }, BODY).split(' \\\n  ')).toEqual([
    'http POST http://x/f', 'X-API-Key:YOUR_KEY', 'day=2026-12-25', `name='it'\\''s me'`, `codes:='["it'\\''s"]'`, 'many:=1', `file:='"@home"'`,
  ])
  expect(commandOf('httpie', 'POST', 'http://x/f', {}, {})).toBe('http POST http://x/f')
  expect(commandOf('httpie', 'POST', 'http://x/f', {}, { 'a:b': 1 })).toBe(`http POST http://x/f \\\n  --raw '{"a:b":1}'`)
})

it('sends the inputs of a DELETE in the address', () => {
  const query = 'day=2026-12-25&name=it%27s+me&codes=a&codes=b&order=%7B%22id%22%3A1%7D'
  const inputs = { day: '2026-12-25', name: "it's me", codes: ['a', 'b'], order: { id: 1 } }
  expect(commandOf('curl', 'DELETE', 'http://x/f', { 'X-API-Key': 'YOUR_KEY' }, inputs)).toBe(`curl -X DELETE 'http://x/f?${query}' \\\n  -H "X-API-Key: YOUR_KEY"`)
  expect(commandOf('curl', 'DELETE', 'http://x/f', {}, {})).toBe('curl -X DELETE http://x/f')
  expect(commandOf('httpie', 'DELETE', 'http://x/f', { 'X-API-Key': 'YOUR_KEY' }, inputs)).toBe(`http DELETE 'http://x/f?${query}' \\\n  X-API-Key:YOUR_KEY`)
})

it('names the verb of a body', () => {
  expect(commandOf('curl', 'PUT', 'http://x/f', {}, {})).toContain('curl -X PUT http://x/f')
  expect(commandOf('httpie', 'PATCH', 'http://x/f', {}, { many: 1 })).toBe('http PATCH http://x/f \\\n  many:=1')
})
