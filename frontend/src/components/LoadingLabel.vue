<script setup>
import BouncingLoader from './BouncingLoader.vue'
defineProps({ busy: Boolean, pendingText: { type: String, default: '请稍候…' } })
</script>
<template>
  <span v-if="busy" class="loading-label" role="status"><BouncingLoader compact />{{ pendingText }}</span>
  <slot v-else />
</template>
<style scoped>
.loading-label { display: inline-flex; align-items: center; justify-content: center; gap: 7px; }
</style>
