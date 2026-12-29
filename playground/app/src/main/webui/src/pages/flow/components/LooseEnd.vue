<script setup lang="ts">
import { Handle, Position } from '@xyflow/vue'

/** Where a link was let go, until there is a step. */
defineOptions({ inheritAttrs: false })
defineProps<{ data: { isTarget: boolean } }>()
</script>

<template>
  <div class="loose-end"><Handle id="end" :type="data.isTarget ? 'target' : 'source'" :position="data.isTarget ? Position.Left : Position.Right" :is-connectable="false" /></div>
</template>
