<!--
From Uiverse.io by mobinkakei - https://uiverse.io/mobinkakei/grumpy-turtle-41
MIT License, Copyright (c) mobinkakei (Mobeen)
-->
<script setup>
defineProps({ compact: Boolean })
</script>
<template>
  <span class="bouncing-loader" :class="{ compact }" aria-hidden="true">
    <span v-for="index in 3" :key="index" class="bounce-pair" :style="{ '--delay': [0, .2, .3][index - 1] + 's' }">
      <span class="bounce-dot"></span><span class="bounce-shadow"></span>
    </span>
  </span>
</template>
<style scoped>
.bouncing-loader { --dot: 10px; --travel: 22px; display: inline-flex; align-items: end; justify-content: center; gap: 9px; height: calc(var(--travel) + var(--dot) + 2px); color: inherit; }
.bouncing-loader.compact { --dot: 5px; --travel: 7px; gap: 4px; vertical-align: middle; }
.bounce-pair { position: relative; width: var(--dot); height: 100%; }
.bounce-dot, .bounce-shadow { position: absolute; inset: auto 0 2px; height: var(--dot); border-radius: 50%; background: currentColor; }
.bounce-dot { animation: bounce-dot .5s var(--delay) alternate infinite ease; }
.bounce-shadow { bottom: 0; height: calc(var(--dot) / 4); filter: blur(.7px); animation: bounce-shadow .5s var(--delay) alternate infinite ease; }
@keyframes bounce-dot {
  0% { transform: translateY(0) scale(1.65, .35); border-radius: 50% 50% 25% 25%; }
  40% { transform: translateY(calc(-.5 * var(--travel))) scale(1); border-radius: 50%; }
  100% { transform: translateY(calc(-1 * var(--travel))); }
}
@keyframes bounce-shadow {
  0% { transform: scaleX(1.5); opacity: .45; }
  40% { opacity: .25; }
  100% { transform: scaleX(.2); opacity: .12; }
}
@media (prefers-reduced-motion: reduce) {
  .bounce-dot, .bounce-shadow { animation: none; }
  .bounce-shadow { opacity: .2; }
}
</style>
