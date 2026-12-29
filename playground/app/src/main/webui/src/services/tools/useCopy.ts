import { ref } from 'vue'

/** Copies a text, and tells in a few words what became of it. */
export function useCopy() {
  const copied = ref('')
  async function copy(text: string) {
    try {
      await navigator.clipboard.writeText(text)
      copied.value = 'Copied'
    }
    catch {
      copied.value = "The browser doesn't let this page copy: select the text and copy it yourself"
    }
  }
  return { copied, copy }
}
