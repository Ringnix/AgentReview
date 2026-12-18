<!--
From Uiverse.io by AlimurtuzaCodes - https://uiverse.io/AlimurtuzaCodes/average-liger-0
MIT License, Copyright (c) AlimurtuzaCodes (Alimurtuza)
-->
<script setup>
import LoadingLabel from './LoadingLabel.vue'
defineProps({ disabled: Boolean, busy: Boolean })
</script>
<template>
  <button class="review-start" type="submit" :disabled="disabled || busy" :aria-busy="busy">
    <LoadingLabel :busy="busy" pending-text="正在提交评审…">
      <svg class="review-sparkle" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true"><path d="M10,21.236,6.755,14.745.264,11.5,6.755,8.255,10,1.764l3.245,6.491L19.736,11.5l-6.491,3.245ZM18,21l1.5,3L21,21l3-1.5L21,18l-1.5-3L18,18l-3,1.5ZM19.333,4.667,20.5,7l1.167-2.333L24,3.5,21.667,2.333,20.5,0,19.333,2.333,17,3.5Z" /></svg>
      <span>开始评审</span>
    </LoadingLabel>
  </button>
</template>
<style scoped>
.review-start { position: relative; display: flex; min-height: 46px; align-items: center; justify-content: center; gap: 9px; border: 0; border-radius: 999px; padding: 10px 18px; background: #1c1a1c; color: #e0dae6; font-weight: 650; isolation: isolate; transition: transform .34s var(--motion-press), box-shadow .45s ease, color .45s ease; }
.review-start::before { content: ''; position: absolute; inset: 0; z-index: -1; opacity: 0; border-radius: inherit; background: linear-gradient(0deg, #8d62d8, #6039d6); transition: opacity .45s ease; }
.review-sparkle { fill: currentColor; transition: transform .8s ease; }
.review-start:not(:disabled):is(:hover, :focus-visible) { color: white; transform: translateY(-2px); box-shadow: inset 0 1px #fff6, inset 0 -3px #0003, 0 0 0 4px #a47cf326, 0 8px 40px #9917ff55; }
.review-start:not(:disabled):is(:hover, :focus-visible)::before { opacity: 1; }
.review-start:not(:disabled):is(:hover, :focus-visible) .review-sparkle { transform: scale(1.2); }
@media (prefers-reduced-motion: reduce) { .review-start, .review-start::before, .review-sparkle { transition: none; transform: none !important; } }
</style>
