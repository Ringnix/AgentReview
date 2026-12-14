<!--
From Uiverse.io by pradip_1434 - https://uiverse.io/pradip_1434/hot-eel-7
MIT License, Copyright (c) dexter-st, pradip_1434 (Pradip)
-->
<script setup>
const text = 'AI 正在评审'
</script>

<template>
  <div class="thinking" role="status">
    <span class="sr-only">{{ text }}</span>
    <span class="thinking-ring" aria-hidden="true"></span>
    <span class="thinking-letters" aria-hidden="true">
      <span v-for="(letter, index) in text" :key="index" class="thinking-letter" :style="{ '--delay': index * .1 + 's' }">{{ letter }}</span>
    </span>
  </div>
</template>

<style scoped>
.thinking {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-1);
  user-select: none;
}
.thinking-ring {
  flex: none;
  width: 20px;
  height: 20px;
  aspect-ratio: 1;
  border-radius: 50%;
  background: transparent;
  animation: thinking-rotate 1.5s linear infinite;
}
.thinking-letters { display: flex; gap: 1px; }
.thinking-letter {
  display: inline-block;
  white-space: pre;
  opacity: .4;
  transform: translateY(0);
  animation: thinking-letter 2s var(--delay) infinite;
}
@keyframes thinking-rotate {
  0% {
    transform: rotate(90deg);
    box-shadow: inset 0 1px 1px #fff, inset 0 3px 5px #ff5f9f, inset 0 4px 4px #0693ff;
  }
  50% {
    transform: rotate(270deg);
    background: #7c0911;
    box-shadow: inset 0 1px 1px #fff, inset 0 3px 5px #d60a47, inset 0 4px 4px #fbef19;
  }
  100% {
    transform: rotate(450deg);
    box-shadow: inset 0 1px 1px #fff, inset 0 3px 5px #ff5f9f, inset 0 4px 4px #28a9ff;
  }
}
@keyframes thinking-letter {
  0%, 100% { opacity: .4; transform: translateY(0); }
  20% { opacity: 1; transform: scale(1.15); }
  40% { opacity: .7; transform: translateY(0); }
}
@media (prefers-reduced-motion: reduce) {
  .thinking-ring, .thinking-letter { animation: none; }
  .thinking-ring { box-shadow: inset 0 1px 1px #fff, inset 0 3px 5px #ff5f9f, inset 0 4px 4px #0693ff; }
  .thinking-letter { opacity: 1; }
}
</style>
