<script setup lang="ts">
import { redo, redoDepth, undo, undoDepth } from '@codemirror/commands'
import { java } from '@codemirror/lang-java'
import { yaml } from '@codemirror/lang-yaml'
import { HighlightStyle, syntaxHighlighting } from '@codemirror/language'
import { lintGutter, setDiagnostics, type Diagnostic } from '@codemirror/lint'
import { EditorState } from '@codemirror/state'
import { tags } from '@lezer/highlight'
import { basicSetup, EditorView } from 'codemirror'
import { onBeforeUnmount, onMounted, useTemplateRef, watch } from 'vue'
import { changeBetween, lineOf } from '@/components/yaml'
import type { Problem } from '@/domain/flow'

const props = withDefaults(defineProps<{ problems: Problem[]; isReadOnly?: boolean; language?: 'yaml' | 'java' }>(), { language: 'yaml' })
const text = defineModel<string>({ required: true })
const emit = defineEmits<{ history: [steps: { undo: number; redo: number }] }>()
const host = useTemplateRef<HTMLElement>('host')
let view: EditorView | undefined

/* Its colours are the theme's: it has no light or dark of its own */
const colours = HighlightStyle.define([
  { tag: tags.definition(tags.propertyName), color: 'var(--yaml-key)' },
  { tag: [tags.string, tags.special(tags.string)], color: 'var(--yaml-text)' },
  { tag: tags.content, color: 'var(--text)' },
  { tag: [tags.number, tags.bool, tags.null], color: 'var(--yaml-number)' },
  { tag: tags.comment, color: 'var(--yaml-comment)', fontStyle: 'italic' },
  { tag: [tags.separator, tags.punctuation, tags.squareBracket, tags.brace], color: 'var(--text-muted)' },
  { tag: [tags.labelName, tags.typeName, tags.keyword, tags.meta], color: 'var(--yaml-number)' },
])

onMounted(() => {
  view = new EditorView({
    parent: host.value!,
    doc: text.value,
    extensions: [
      basicSetup,
      props.language === 'java' ? java() : yaml(),
      syntaxHighlighting(colours),
      lintGutter(),
      EditorState.readOnly.of(props.isReadOnly),
      EditorView.contentAttributes.of({ 'aria-label': 'The text of the flow' }),
      EditorView.updateListener.of(update => {
        if (!update.docChanged)
          return
        text.value = update.state.doc.toString()
        emit('history', { undo: undoDepth(update.state), redo: redoDepth(update.state) })
      }),
    ],
  })
  mark()
})

/* An edit in the graph goes through here, and so has its place in the history */
watch(text, value => {
  const before = view?.state.doc.toString()
  if (before !== undefined && value !== before)
    view!.dispatch({ changes: changeBetween(before, value) })
}, { flush: 'sync' })

watch(() => props.problems, mark)

/** Each problem next to the line of its step. */
function mark() {
  if (!view)
    return
  const doc = view.state.doc
  const diagnostics = props.problems.flatMap(({ step, setting, message }): Diagnostic[] => {
    const number = step ? lineOf(doc.toString(), step) : Number(/^Line (\d+)/.exec(message)?.[1] ?? 0)
    if (!number || number > doc.lines)
      return []
    const line = doc.line(number)
    return [{ from: line.from + line.text.search(/\S|$/), to: line.to, severity: 'error', message: setting ? `${setting} ${message}` : message }]
  })
  view.dispatch(setDiagnostics(view.state, diagnostics))
}

function reveal(step: string) {
  const number = lineOf(text.value, step)
  if (view && number)
    view.dispatch({ selection: { anchor: view.state.doc.line(number).from }, effects: EditorView.scrollIntoView(view.state.doc.line(number).from, { y: 'start', yMargin: 40 }) })
}

onBeforeUnmount(() => view?.destroy())
defineExpose({ reveal, undo: () => view && undo(view), redo: () => view && redo(view) })
</script>

<template>
  <div ref="host" class="yaml-editor" />
</template>
