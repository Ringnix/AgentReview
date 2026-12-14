<!--
From Uiverse.io by hoshikawamaki - https://uiverse.io/hoshikawamaki/young-fox-92
MIT License, Copyright (c) hoshikawamaki (Haruhi Yunona), hoshikawamaki (Haruhi Yunona)
From Uiverse.io by hoshikawamaki - https://uiverse.io/hoshikawamaki/warm-snail-77
MIT License, Copyright (c) hoshikawamaki (Haruhi Yunona)
From Uiverse.io by hoshikawamaki - https://uiverse.io/hoshikawamaki/weak-cheetah-93
MIT License, Copyright (c) hoshikawamaki (Haruhi Yunona), hoshikawamaki (Haruhi Yunona)
-->
<script setup>
import { computed } from 'vue'
import { Check, TriangleAlert, X } from '@lucide/vue'
const props = defineProps({ value: String, label: String })
const good = computed(() => ['COMPLETED', 'SUCCESS', 'PASS'].includes(props.value))
const bad = computed(() => ['FAILED', 'FAIL'].includes(props.value))
const warn = computed(() => ['WARN', 'WARNING'].includes(props.value))
</script>

<template>
  <span class="pill" :class="{ 'result-pill': (good || bad || warn) && !$slots.icon }" :data-value="value">
    <slot name="icon">
      <template v-if="good || bad || warn">
        <svg class="result-wave" viewBox="0 0 8 32" preserveAspectRatio="none" aria-hidden="true"><path d="M7 0Q2 4 7 8T7 16T7 24T7 32H0V0Z" /></svg>
        <component :is="warn ? TriangleAlert : good ? Check : X" :size="13" aria-hidden="true" />
      </template>
      <span v-else class="pill-dot" aria-hidden="true" />
    </slot>
    {{ label || value || '—' }}
  </span>
</template>

<style scoped>
.pill { pointer-events: none; user-select: none; }
.result-pill { position: relative; overflow: hidden; isolation: isolate; padding: 5px 9px 5px 13px; border-radius: 8px; background: var(--bg); box-shadow: 0 1px 4px var(--signal-soft); }
.result-wave { position: absolute; inset: 0 auto 0 0; width: 7px; height: 100%; fill: var(--signal); }
</style>
