<script setup lang="ts">
/** Goes before the words of a button, which tell what it does. */
defineProps<{ name: keyof typeof SHAPES }>()
</script>

<script lang="ts">
const SHAPES = {
  add: 'M12 5v14M5 12h14',
  after: 'm9 6 6 6-6 6',
  api: 'M8 3.5H7A2.5 2.5 0 0 0 4.5 6v3.5L2 12l2.5 2.5V18A2.5 2.5 0 0 0 7 20.5h1M19 3.5h1A2.5 2.5 0 0 1 22.5 6v3.5L25 12l-2.5 2.5V18a2.5 2.5 0 0 1-2.5 2.5h-1M9.5 12a.5.5 0 1 1-1 0 .5.5 0 0 1 1 0zM14 12a.5.5 0 1 1-1 0 .5.5 0 0 1 1 0zM18.5 12a.5.5 0 1 1-1 0 .5.5 0 0 1 1 0z',
  around: 'M3 5h18v14H3zM8 10h8v4H8z',
  back: 'M9 14 4 9l5-5M4 9h10.5a5.5 5.5 0 0 1 0 11H11',
  before: 'm15 6-6 6 6 6',
  chat: 'M4 4h16v12H11l-5 4v-4H4zM8 8.5h8M8 11.5h5',
  clock: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0zM12 7v5l3 2',
  close: 'M6 6l12 12M18 6 6 18',
  cog: 'M10.4 5.2L10.6 2.3L13.4 2.3L13.6 5.2L15.7 6.1L17.9 4.2L19.8 6.1L17.9 8.3L18.8 10.4L21.7 10.6L21.7 13.4L18.8 13.6L17.9 15.7L19.8 17.9L17.9 19.8L15.7 17.9L13.6 18.8L13.4 21.7L10.6 21.7L10.4 18.8L8.3 17.9L6.1 19.8L4.2 17.9L6.1 15.7L5.2 13.6L2.3 13.4L2.3 10.6L5.2 10.4L6.1 8.3L4.2 6.1L6.1 4.2L8.3 6.1zM15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0z',
  copy: 'M9 9h11v11H9zM5 15H4V4h11v1',
  download: 'M12 4v11m-5-5 5 5 5-5M4 20h16',
  end: 'M5 4v16l10-8zM19 5v14',
  edit: 'M4 20h4L19 9l-4-4L4 16zM13 7l4 4',
  forth: 'm15 14 5-5-5-5M20 9H9.5a5.5 5.5 0 0 0 0 11H13',
  goTo: 'M14 4h6v6M20 4l-9 9M18 14v6H4V6h6',
  key: 'M12 8a4.5 4.5 0 1 1-9 0 4.5 4.5 0 0 1 9 0zM10.7 11.2 20 20.5M16.5 17l2.5-2.5M13.5 14l2-2',
  larger: 'M14 4h6v6M20 4l-7 7M10 20H4v-6M4 20l7-7',
  leave: 'M10 4H4v16h6M9 12h11m-5-5 5 5-5 5',
  less: 'M6 14l6-6 6 6',
  lock: 'M5 11h14v10H5zM8 11V7a4 4 0 0 1 8 0v4',
  look: 'M17 10.5a6.5 6.5 0 1 1-13 0 6.5 6.5 0 0 1 13 0zM15.2 15.2 20.5 20.5',
  menu: 'M4 6h16M4 12h16M4 18h16',
  more: 'M6 9l6 6 6-6',
  moon: 'M21 12.8A9 9 0 1 1 11.2 3 7 7 0 0 0 21 12.8z',
  order: 'M3 5h6v5H3zM15 3h6v5h-6zM15 16h6v5h-6zM9 7.5h3m3-2h-3v13h3',
  pause: 'M8 5v14M16 5v14',
  plug: 'M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0zM12 17v4',
  remove: 'M3 6h18M8 6V3h8v3M6 6l1 15h10l1-15M10 11v6M14 11v6',
  run: 'M6 4v16l14-8z',
  save: 'M4 4h12l4 4v12H4zM8 4v5h7V4M8 20v-6h8v6',
  send: 'M4 4l17 8-17 8 3-8zM7 12h6',
  settings: 'M4 7h9M19 7h1M4 17h1M11 17h9M16 4v6M8 14v6',
  share: 'M12 15V3m-4 4 4-4 4 4M7 11H5v10h14V11h-2',
  stop: 'M5 5h14v14H5z',
  person: 'M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0zM4 21a8 8 0 0 1 16 0',
  people: 'M12 8.5a3.5 3.5 0 1 1-7 0 3.5 3.5 0 0 1 7 0zM2 20a6.5 6.5 0 0 1 13 0M15.5 5.3a3.5 3.5 0 0 1 0 6.4M17.5 14a6.5 6.5 0 0 1 4.5 6',
  picture: 'M3 5h18v14H3zM3 16l5-5 4 4 3-3 6 6M15.5 9h.01',
  table: 'M3 5h18v14H3zM3 10h18M3 14.5h18M9 5v14',
  sun: 'M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4',
}
/** Too small to be read as an outline. */
const FILLED = ['run', 'stop']
/** Wider than it is high. */
const WIDE = ['api']
</script>

<template>
  <svg class="icon" :class="{ filled: FILLED.includes(name), wide: WIDE.includes(name) }" :viewBox="WIDE.includes(name) ? '0 0 27 24' : '0 0 24 24'" aria-hidden="true"><path :d="SHAPES[name]" /></svg>
</template>
