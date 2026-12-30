import { expect, it } from 'vitest'
import { readable } from '@/services/format/failure'

const JAVA = "in module java.base of loader 'bootstrap'"

/* As the JVM and the libraries word them */
it.each([
  ['java.lang.IllegalArgumentException: missing columns [lat, lon] in []', 'missing columns [lat, lon] in []'],
  ['com.noleme.flow.connect.commons.FlowHttp$HttpStatusException: GET http://x/y returned 500: {"error":"boom"}', 'GET http://x/y returned 500: {"error":"boom"}'],
  [`java.lang.RuntimeException: java.util.concurrent.ExecutionException: java.lang.ClassCastException, because of java.lang.ClassCastException: class java.lang.Long cannot be cast to class java.lang.Integer (java.lang.Long and java.lang.Integer are ${JAVA})`, 'expected Integer, got Long'],
  [`java.lang.ClassCastException: class java.lang.String cannot be cast to class java.util.Map$Entry (java.lang.String and java.util.Map$Entry are ${JAVA})`, 'expected Map.Entry, got String'],
  ['java.lang.RuntimeException: java.util.concurrent.ExecutionException: java.lang.IllegalArgumentException: java.lang.IllegalArgumentException: Value \'line\' is not present in the Index', 'Value \'line\' is not present in the Index'],
  ['tools.jackson.core.exc.JacksonIOException: closed\n at [No location information], because of java.net.http.HttpTimeoutException: request timed out', 'JacksonIOException: closed: request timed out'],
  ['java.lang.NumberFormatException, because of java.lang.ArrayIndexOutOfBoundsException: Index 0 out of bounds for length 0', 'NumberFormatException: Index 0 out of bounds for length 0'],
  ['java.net.ConnectException, because of java.nio.channels.UnresolvedAddressException', 'ConnectException: UnresolvedAddressException'],
  ['java.nio.file.NoSuchFileException: /tmp/no such/file.csv', 'NoSuchFileException: /tmp/no such/file.csv'],
  ['java.net.UnknownHostException: nowhere.invalid', 'UnknownHostException: nowhere.invalid'],
  ['java.lang.NullPointerException', 'NullPointerException'],
])('tells %s', (raw, words) => expect(readable(raw)).toBe(words))

/* Those of a module that someone wrote */
it.each([
  ['com.acme.Refused: cannot load the orders, because of java.io.IOException: Broken pipe', 'cannot load the orders: Broken pipe'],
  ['com.acme.Refused: The orders can\'t be read., because of java.io.IOException: Broken pipe', 'The orders can\'t be read. Broken pipe'],
  ['com.acme.Refused: ', 'Refused'],
  ['com.acme.Refused: it is late, because of the snow', 'it is late, because of the snow'],
  ['com.acme.Refused: the topic com.acme.Orders has no partition', 'the topic com.acme.Orders has no partition'],
  ['com.acme.Refused: com.acme.Orders: the topic has no partition', 'com.acme.Orders: the topic has no partition'],
  ['com.acme.Refused: missing:\n - lat\n - lon', 'missing:\n - lat\n - lon'],
])('keeps the words of %s', (raw, words) => expect(readable(raw)).toBe(words))

it('says why, even after a value that is too long', () => {
  expect(readable(`com.acme.Refused: cannot write ${'x'.repeat(100_000)}, because of java.io.IOException: No space left`)).toMatch(/^cannot write x{287}…: No space left$/)
})

it.each([
  'is missing', '', 'It was stopped', 'Line 3: Cannot deserialize value of type `java.lang.String`',
  /* One that has its own toString */
  'Quota: no more calls, because of java.io.IOException: 402 from the server',
])('leaves “%s” as it is', raw => expect(readable(raw)).toBe(raw))

it.each([
  /* The same class, loaded twice: its short name would say nothing */
  'class com.acme.Order cannot be cast to class com.acme.Order (com.acme.Order is in unnamed module of loader a.B @75b84c92; com.acme.Order is in unnamed module of loader \'app\')',
  `class [B cannot be cast to class java.lang.String ([B and java.lang.String are ${JAVA})`,
])('leaves a cast that has no better words', raw => expect(readable(`java.lang.ClassCastException: ${raw}`)).toBe(raw))
