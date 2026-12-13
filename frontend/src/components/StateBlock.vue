<script setup>
import { CircleAlert, SearchX } from '@lucide/vue'
defineProps({ error: String, busy: Boolean, empty: Boolean, message: { type: String, default: '暂无记录' } })
defineEmits(['retry'])
</script>

<template>
  <div v-if="error" class="state-block state-error" role="alert">
    <CircleAlert :size="24" /><strong>{{ error }}</strong>
    <button class="button button-outline" @click="$emit('retry')">重试</button>
  </div>
  <div v-else-if="busy" class="state-block" role="status">正在加载…</div>
  <div v-else-if="empty" class="state-block"><SearchX :size="29" /><strong>{{ message }}</strong><slot name="empty" /></div>
  <slot v-else />
</template>
