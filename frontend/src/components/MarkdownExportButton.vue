<!--
From Uiverse.io by nazar-gavrylyk - https://uiverse.io/nazar-gavrylyk/evil-dragon-24
MIT License, Copyright (c) nazar-gavrylyk (Nazar)
-->
<script setup>
import { nextTick, ref, watch } from 'vue'

const props = defineProps({ state: { type: String, default: 'ready' } })
const emit = defineEmits(['click'])
const button = ref(null)
const active = ref(false)
const finished = ref(false)
const finishDelay = ref(3500)
const finishStart = 3500
let startedAt = 0

async function start() {
  if (active.value && !finished.value) return
  if (finished.value) {
    active.value = false
    await nextTick()
    // Commit the reset before applying the same keyframes for a second export.
    void button.value?.offsetWidth
  }
  finished.value = false
  startedAt = performance.now()
  active.value = true
  emit('click')
}

watch(() => props.state, state => {
  if (state === 'done') {
    const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches
    finishDelay.value = reduced ? 0 : Math.max(0, finishStart - (performance.now() - startedAt))
  } else if (state === 'ready') {
    active.value = false
    finished.value = false
  }
})

function finish() {
  if (props.state === 'done') finished.value = true
}
</script>

<template>
  <span class="export-slot">
    <button ref="button" type="button" class="export-button" :data-active="active" :data-finish="state === 'done'"
      :style="{ '--finish-delay': finishDelay + 'ms' }" :disabled="active && !finished"
      :aria-busy="active && !finished" :aria-label="active && !finished ? '正在导出Markdown' : '导出Markdown'"
      @click="start">
      <span class="export-circle" aria-hidden="true">
        <svg class="export-icon" viewBox="0 0 24 24" fill="none">
          <path stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5"
            d="M12 19V5m0 14-4-4m4 4 4-4" />
        </svg>
        <span class="export-square"></span>
      </span>
      <span class="export-title" aria-hidden="true">导出Markdown</span>
      <span class="export-title export-title-done" aria-hidden="true" @animationend.self="finish">已导出</span>
      <span class="sr-only" role="status">{{ finished ? '已发起下载' : (active ? '正在导出Markdown' : '') }}</span>
    </button>
  </span>
</template>

<style scoped>
.export-slot {
  --export-width: 144px;
  --export-disc-size: 35px;
  --export-padding: 4px;
  --export-border: 2px;
  display: flex;
  justify-content: center;
  align-items: center;
  width: var(--export-width);
}
.export-button {
  position: relative;
  display: flex;
  align-items: center;
  flex: none;
  width: var(--export-width);
  padding: var(--export-padding);
  border: var(--export-border) solid var(--accent);
  border-radius: 50px;
  background: transparent;
  cursor: pointer;
  transition: all .4s ease;
}
.export-button:disabled { opacity: 1; cursor: wait; }
.export-button::before {
  content: "";
  position: absolute;
  inset: 0;
  width: 6px;
  height: 6px;
  margin: auto;
  border-radius: 100%;
  background: var(--ink-1);
  transition: all .4s ease;
  opacity: 0;
  visibility: hidden;
}
.export-title {
  position: absolute;
  right: 9px;
  bottom: calc((var(--export-disc-size) + 2 * var(--export-padding) - 20px) / 2);
  color: var(--ink-1);
  font-size: 13px;
  line-height: 20px;
  text-align: center;
  white-space: nowrap;
  transition: all .4s ease;
}
.export-title-done { opacity: 0; visibility: hidden; color: var(--success); }
.export-circle {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: var(--export-disc-size);
  height: var(--export-disc-size);
  overflow: hidden;
  border-radius: 50%;
  background: var(--accent);
  box-shadow: 0 0 0 0 var(--accent-soft);
  transition: all .4s ease;
}
.export-icon, .export-square {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  transition: all .4s ease;
}
.export-icon { width: 24px; color: var(--on-accent); }
.export-square {
  width: 12px;
  aspect-ratio: 1;
  border-radius: 2px;
  background: var(--on-accent);
  opacity: 0;
  visibility: hidden;
}
.export-circle::before {
  content: "";
  position: absolute;
  left: 0;
  top: 0;
  width: 100%;
  height: 0;
  background: var(--ink-1);
  transition: all .4s ease;
}
.export-button[data-active="true"] { width: calc(var(--export-disc-size) + 2 * (var(--export-padding) + var(--export-border))); }
.export-button[data-active="true"]::before { animation: export-rotate 3s ease-in-out .4s forwards; }
.export-button[data-active="true"] .export-circle { rotate: 180deg; animation: export-pulse 1s forwards; }
.export-button[data-active="true"] .export-circle::before { animation: export-installing 3s ease-in-out forwards; }
.export-button[data-active="true"] :is(.export-icon, .export-title) { opacity: 0; visibility: hidden; }
.export-button[data-active="true"] .export-square { opacity: 1; visibility: visible; }
.export-button[data-finish="true"] { animation: export-installed .4s ease var(--finish-delay) forwards; }
.export-button[data-finish="true"] .export-circle { animation: export-pulse 1s forwards, export-circle-delete .2s ease var(--finish-delay) forwards; }
.export-button[data-finish="true"] .export-title-done { animation: export-show-message .4s ease var(--finish-delay) forwards; }
@keyframes export-pulse {
  0% { scale: .95; box-shadow: 0 0 0 0 var(--accent-soft); }
  70% { scale: 1; box-shadow: 0 0 0 13px transparent; }
  100% { scale: .95; box-shadow: 0 0 0 0 transparent; }
}
@keyframes export-installing { from { height: 0; } to { height: 100%; } }
@keyframes export-rotate {
  0% { transform: rotate(-90deg) translate(22px) rotate(0); opacity: 1; visibility: visible; }
  99% { transform: rotate(270deg) translate(22px) rotate(270deg); opacity: 1; visibility: visible; }
  100% { opacity: 0; visibility: hidden; }
}
@keyframes export-installed { to { width: 134px; border-color: var(--success); } }
@keyframes export-circle-delete { to { opacity: 0; visibility: hidden; } }
@keyframes export-show-message { to { opacity: 1; visibility: visible; right: 44px; } }
@media (prefers-reduced-motion: reduce) {
  .export-button, .export-button::before, .export-button .export-circle, .export-button .export-circle::before,
  .export-button .export-icon, .export-button .export-square, .export-button .export-title {
    transition-duration: 0s !important;
    animation-duration: 1ms !important;
    animation-delay: 0s !important;
  }
}
</style>
