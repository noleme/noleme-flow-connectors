<script setup lang="ts">
import { computed } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import type { Sort } from '@/services/tools/filters'

/** The head of a column that sorts its table. A second click turns the order around. */
const props = defineProps<{ by: string; first: Sort['order'] }>()
const sort = defineModel<Sort>({ required: true })

const order = computed(() => sort.value.sort === props.by ? sort.value.order : undefined)
const turn = () => { sort.value = { sort: props.by, order: !order.value ? props.first : order.value === 'ASC' ? 'DESC' : 'ASC' } }
</script>

<template>
  <th scope="col" :aria-sort="order && (order === 'ASC' ? 'ascending' : 'descending')"><button type="button" class="table-sort" @click="turn"><slot /><AppIcon :name="(order ?? first) === 'ASC' ? 'less' : 'more'" /></button></th>
</template>
