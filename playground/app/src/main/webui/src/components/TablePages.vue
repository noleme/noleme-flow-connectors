<script setup lang="ts">
import { computed, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { PAGE_SIZES, pageSize } from '@/services/tools/pages'

/** Goes under a table. It isn't there as long as the smallest page has all the rows. */
const props = defineProps<{ total: number }>()
const page = defineModel<number>({ required: true })

const last = computed(() => Math.max(1, Math.ceil(props.total / pageSize.value)))
const first = computed(() => (page.value - 1) * pageSize.value + 1)

/* The row that was the first one stays in view */
watch(pageSize, (size, former) => { page.value = Math.floor((page.value - 1) * former / size) + 1 })
/* The last page may be gone, with its rows */
watch([last, page], () => { page.value = Math.min(page.value, last.value) })
</script>

<template>
  <nav v-if="total > PAGE_SIZES[0]!" class="table-pages" aria-label="Pages of the table">
    <span role="status">{{ first.toLocaleString() }} to {{ Math.min(total, first + pageSize - 1).toLocaleString() }} of {{ total.toLocaleString() }}</span>
    <button type="button" class="btn-small" :disabled="page === 1" @click="page--"><AppIcon name="before" />Previous</button>
    <button type="button" class="btn-small" :disabled="page === last" @click="page++"><AppIcon name="after" />Next</button>
    <label>Rows <select v-model="pageSize"><option v-for="size in PAGE_SIZES" :key="size" :value="size">{{ size }}</option></select></label>
  </nav>
</template>
