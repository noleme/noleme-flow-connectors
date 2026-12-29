<script setup lang="ts">
import { computed, nextTick, onMounted, ref, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MarkdownText from '@/components/MarkdownText.vue'
import type { Ask } from '@/domain/chat'
import { someExamples } from '@/layout/examples'
import { getFlow } from '@/services/api/flows'
import { chat, reply, say, startOver, stopAnswer } from '@/services/tools/chat'
import { currentWorkspace } from '@/services/tools/workspace'

const route = useRoute()
const router = useRouter()
const text = ref('')
const field = useTemplateRef('field')
const body = useTemplateRef('body')
/** The titles of the flows that a call tells by their id. */
const titles = ref<Record<string, string>>({})

const STATES = { going: 'going', done: 'done', refused: 'refused, or it failed' }
/** The flow that the page shows. */
const flow = computed(() => route.matched[0]?.path === '/flows/:id' ? String(route.params.id) : undefined)
const isNew = computed(() => !chat.lines.length)
/** Others each time that a chat starts. */
const examples = computed(() => isNew.value ? someExamples(flow.value !== undefined) : [])

function send(words = text.value) {
  if (!words.trim() || chat.isAnswering)
    return
  text.value = ''
  say(words.trim(), { workspace: currentWorkspace.value, flow: flow.value })
}

/* The Enter that ends a word in some scripts isn't for the message */
function press(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing)
    return
  event.preventDefault()
  send()
}

const wordsOf = (tool: string) => tool.replace(/([a-z])([A-Z])/g, '$1 $2').replaceAll('_', ' ').toLowerCase()
const valueOf = (value: unknown) => typeof value === 'string' ? value : JSON.stringify(value, null, 2)
/** Enough to know what a call is about. */
const shortOf = (given: Record<string, unknown>) => Object.values(given).map(value => valueOf(value).split('\n')[0]!).join(' ').slice(0, 120)

/** Only a link to one of its own pages changes the page. */
function follow(event: MouseEvent) {
  const link = (event.target as Element).closest('a')
  if (!link || event.metaKey || event.ctrlKey || event.shiftKey)
    return
  event.preventDefault()
  const to = link.pathname + link.search
  /* The server has other things than pages, such as the files of the samples */
  if (link.origin === location.origin && !router.resolve(to).matched[0]?.redirect)
    router.push(to)
  else
    window.open(link.href, '_blank', 'noopener,noreferrer')
}

/* An id doesn't tell someone what they agree to */
async function nameFlows(ask: Ask) {
  for (const value of Object.values(ask.arguments))
    if (typeof value === 'string' && /^[\w-]{1,64}$/.test(value) && !titles.value[value])
      await getFlow(value).then(flow => { titles.value[value] = flow.title }, () => {})
}

/* It follows what comes, unless someone went up to read */
watch(() => chat.lines, async () => {
  const at = body.value!, isLow = at.scrollHeight - at.scrollTop - at.clientHeight < 60
  const last = chat.lines.at(-1)
  if (last?.kind === 'ask')
    nameFlows(last)
  await nextTick()
  if (isLow || last?.kind === 'mine' || last?.kind === 'ask')
    at.scrollTop = at.scrollHeight
}, { deep: true })

onMounted(() => {
  body.value!.scrollTop = body.value!.scrollHeight
  field.value!.focus()
})
</script>

<template>
  <aside class="chat" aria-label="Assistant">
    <div class="chat-head">
      <h2>Assistant</h2>
      <button type="button" class="btn-small" :disabled="isNew" @click="startOver"><AppIcon name="add" />New chat</button>
      <button type="button" class="chat-close" aria-label="Close the assistant" title="Close" @click="chat.isOpen = false"><AppIcon name="close" /></button>
    </div>

    <div ref="body" class="chat-body" role="log" @click="follow">
      <div v-if="isNew" class="chat-start">
        <p>It reads, writes and runs flows, and looks for data on the web. It asks you before it changes or runs anything.</p>
        <button v-for="example in examples" :key="example" type="button" @click="send(example)">{{ example }}</button>
      </div>
      <template v-for="(line, at) in chat.lines" :key="at">
        <p v-if="line.kind === 'mine'" class="chat-mine">{{ line.text }}</p>
        <MarkdownText v-else-if="line.kind === 'text'" class="chat-text" :text="line.text" />
        <p v-else-if="line.kind === 'failed'" class="form-error" role="alert">{{ line.message }}</p>
        <details v-else-if="line.kind === 'call'" class="chat-call" :class="`is-${line.state}`">
          <summary><b>{{ wordsOf(line.tool) }}</b> <span>{{ shortOf(line.arguments) }}</span><span class="sr-only">{{ STATES[line.state] }}</span></summary>
          <pre>{{ valueOf(line.arguments) }}</pre>
        </details>
        <section v-else class="chat-ask" role="alertdialog" :aria-label="`Allow ${wordsOf(line.tool)}?`">
          <h3>Allow <b>{{ wordsOf(line.tool) }}</b>?</h3>
          <dl>
            <template v-for="(value, name) in line.arguments" :key="name"><dt>{{ name }}</dt><dd><a v-if="titles[String(value)]" :href="`/flows/${value}`">{{ titles[String(value)] }}</a><pre v-else>{{ valueOf(value) }}</pre></dd></template>
          </dl>
          <div class="chat-replies">
            <button type="button" class="btn-apply" @click="reply(line.id, 'YES')">Allow</button>
            <button type="button" class="btn-reset" title="Allow this until you start a new chat" @click="reply(line.id, 'ALWAYS')">Allow all in this chat</button>
            <button type="button" class="btn-reset" @click="reply(line.id, 'NO')">Refuse</button>
          </div>
        </section>
      </template>
      <p v-if="chat.isAnswering && chat.lines.at(-1)?.kind !== 'ask'" class="chat-busy" role="status">Working</p>
    </div>

    <form class="chat-form" @submit.prevent="send()">
      <textarea ref="field" v-model="text" rows="3" aria-label="Message to the assistant" placeholder="Ask about this page, or for a flow" @keydown="press" />
      <button v-if="chat.isAnswering" type="button" class="btn-stop" @click="stopAnswer"><AppIcon name="stop" />Stop</button>
      <button v-else type="submit" class="btn-apply" :disabled="!text.trim()"><AppIcon name="send" />Send</button>
    </form>
  </aside>
</template>
