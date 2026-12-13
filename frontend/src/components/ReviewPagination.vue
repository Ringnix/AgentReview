<!-- Buttons adapted from Uiverse.io by e-coders - https://uiverse.io/e-coders/new-shrimp-32 -->
<script setup>
import { computed } from 'vue'
const page = defineModel('currentPage', { type: Number, required: true })
const props = defineProps({ total: Number, pageSize: Number })
const last = computed(() => Math.max(1, Math.ceil(props.total / props.pageSize)))
const pages = computed(() => {
  const first = Math.max(1, Math.min(page.value - 2, last.value - 4))
  const nearby = Array.from({ length: Math.min(5, last.value) }, (_, index) => first + index)
  return [...new Set([1, ...nearby, last.value])]
})
</script>

<template>
  <nav class="pagination actions" aria-label="分页">
    <button class="button button-outline" :disabled="page <= 1" @click="page--">上一页</button>
    <template v-for="(number, index) in pages" :key="number">
      <span v-if="index && number > pages[index - 1] + 1" aria-hidden="true">…</span>
      <button class="button" :class="page === number ? 'button-primary' : 'button-outline'"
        :aria-current="page === number ? 'page' : undefined" :aria-label="`第 ${number} 页`" @click="page = number">{{ number }}</button>
    </template>
    <button class="button button-outline" :disabled="page >= last" @click="page++">下一页</button>
  </nav>
</template>
