import { expect, it } from 'vitest'
import { commandOf } from '@/services/tools/commands'

const BODY = { day: '2026-12-25', name: "it's me", codes: ["it's"], many: 1, file: '@home' }

it('writes a request for curl', () => {
  expect(commandOf('curl', 'http://x/f', { 'X-API-Key': 'YOUR_KEY' }, BODY).split(' \\\n  ')).toEqual([
    'curl http://x/f', '-H "X-API-Key: YOUR_KEY"', '-H "Content-Type: application/json"',
    `-d '{"day":"2026-12-25","name":"it'\\''s me","codes":["it'\\''s"],"many":1,"file":"@home"}'`,
  ])
})

it('writes a request for HTTPie, with a field for each input', () => {
  expect(commandOf('httpie', 'http://x/f', { 'X-API-Key': 'YOUR_KEY' }, BODY).split(' \\\n  ')).toEqual([
    'http POST http://x/f', 'X-API-Key:YOUR_KEY', 'day=2026-12-25', `name='it'\\''s me'`, `codes:='["it'\\''s"]'`, 'many:=1', `file:='"@home"'`,
  ])
  expect(commandOf('httpie', 'http://x/f', {}, {})).toBe('http POST http://x/f')
  expect(commandOf('httpie', 'http://x/f', {}, { 'a:b': 1 })).toBe(`http POST http://x/f \\\n  --raw '{"a:b":1}'`)
})
