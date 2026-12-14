<script setup>
import BouncingLoader from './BouncingLoader.vue'
import { CircleAlert, SearchX } from '@lucide/vue'
defineProps({ error: String, busy: Boolean, refreshing: Boolean, empty: Boolean, message: { type: String, default: '暂无记录' } })
defineEmits(['retry'])
</script>

<template>
  <div v-if="refreshing && !busy && !error" class="resource-refresh" role="status"><BouncingLoader compact />正在更新…</div>
  <div v-if="error" class="state-block state-error" role="alert">
    <CircleAlert :size="24" /><strong>{{ error }}</strong>
    <button class="button button-outline" @click="$emit('retry')">重试</button>
  </div>
  <div v-else-if="busy" class="state-block" role="status"><BouncingLoader /><span>正在加载…</span></div>
  <div v-else-if="empty" class="state-block"><SearchX :size="29" /><strong>{{ message }}</strong><slot name="empty" /></div>
  <slot v-else />
</template>

<style scoped>
.resource-refresh { display: flex; align-items: center; gap: 7px; font-size: 12px; color: var(--ink-3); }
</style>
