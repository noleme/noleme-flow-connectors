import { computed, onBeforeUnmount, ref, watch, type Ref } from 'vue'

/** The size of what a chart is drawn in, where the pointer is in it, and where its tooltip goes: on the side that has room. */
export function useFrame(frame: Readonly<Ref<HTMLElement | null>>) {
  const width = ref(0)
  const height = ref(0)
  const pointer = ref({ x: 0, y: 0 })

  const size = new ResizeObserver(([entry]) => {
    width.value = Math.round(entry!.contentRect.width)
    height.value = Math.round(entry!.contentRect.height)
  })
  /* It may come and go: a chart that is drawn as several small ones has none */
  watch(frame, now => {
    size.disconnect()
    if (now)
      size.observe(now)
  }, { flush: 'post' })
  onBeforeUnmount(() => size.disconnect())

  const beside = (at: number, whole: number, before: string, after: string) => at > whole / 2 ? { [before]: `${whole - at + 14}px` } : { [after]: `${at + 14}px` }
  const side = computed(() => ({ ...beside(pointer.value.x, width.value, 'right', 'left'), ...beside(pointer.value.y, height.value, 'bottom', 'top') }))

  function follow(event: PointerEvent) {
    const box = frame.value!.getBoundingClientRect()
    pointer.value = { x: event.clientX - box.left, y: event.clientY - box.top }
  }

  return { width, height, pointer, side, follow }
}
