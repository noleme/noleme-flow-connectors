import { mount } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import CodeEditor from '@/components/CodeEditor.vue'

it('gives colours to keys, texts and comments, and others to numbers and booleans', async () => {
  const editor = mount(CodeEditor, { props: { problems: [], modelValue: 'a: 12\nb: { c: true, d: "4", e: x5 } # 6\nf: [-1.5, null]\n' }, attachTo: document.body })
  /* The editor reads the text for 20 ms, then goes on in the background: on a busy machine, some colours come later */
  const colourOf = await vi.waitFor(() => {
    const colours = Object.fromEntries(editor.findAll('.cm-line span').map(one => [one.text(), one.classes().join(' ')]))
    expect(Object.keys(colours)).toEqual(expect.arrayContaining(['a', '12', 'true', '"4"', 'x5', '# 6', '-1.5', 'null']))
    return colours
  }, { timeout: 4000 })
  expect(new Set(['12', 'true', '-1.5', 'null'].map(one => colourOf[one])).size).toBe(1)
  expect(new Set(['a', '12', '"4"', 'x5', '# 6'].map(one => colourOf[one])).size).toBe(5)
  editor.unmount()
})
