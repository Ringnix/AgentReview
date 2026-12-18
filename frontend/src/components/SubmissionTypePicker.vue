<!--
From Uiverse.io by chase2k25 - https://uiverse.io/chase2k25/slimy-chipmunk-97
MIT License, Copyright (c) chase2k25 (chandu.exe)
-->
<script setup>
import { computed, useId } from 'vue'

const selected = defineModel(String)
const props = defineProps({ options: { type: Array, required: true }, disabled: Boolean })
const id = useId()
const activeIndex = computed(() => props.options.findIndex(option => option.key === selected.value))
</script>

<template>
  <div class="submission-picker" role="radiogroup" aria-label="代码提交方式"
    :style="{ '--option-count': options.length, '--selected-index': activeIndex }">
    <template v-for="option in options" :key="option.key">
      <input :id="`${id}-${option.key}`" v-model="selected" class="sr-only" type="radio"
        :name="id" :value="option.key" :disabled="disabled">
      <label :for="`${id}-${option.key}`">
        <component :is="option.icon" :size="15" aria-hidden="true" />
        <span>{{ option.label }}</span>
      </label>
    </template>
    <span class="submission-glider" aria-hidden="true"></span>
  </div>
</template>

<style scoped>
.submission-picker {
  --track-inset: 4px;
  position: relative;
  isolation: isolate;
  display: grid;
  grid-template-columns: repeat(var(--option-count), minmax(0, 1fr));
  padding: var(--track-inset);
  overflow: hidden;
  border-radius: 14px;
  background: var(--panel-2);
  backdrop-filter: blur(12px);
  box-shadow: inset 0 1px 4px var(--focus-ring), inset 0 -1px 2px var(--border);
}
.submission-picker label {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 40px;
  padding: 6px 4px;
  border-radius: 10px;
  color: var(--ink-1);
  cursor: pointer;
  font-size: 12px;
  font-weight: 650;
  white-space: nowrap;
}
.submission-picker input:focus-visible + label { outline: 2px solid var(--ink-3); outline-offset: -3px; }
.submission-picker input:disabled + label { cursor: not-allowed; opacity: .55; }
.submission-glider {
  position: absolute;
  z-index: -1;
  inset: var(--track-inset) auto var(--track-inset) var(--track-inset);
  width: calc((100% - var(--track-inset) * 2) / var(--option-count));
  border: 1px solid var(--border);
  border-radius: 10px;
  background: linear-gradient(135deg, var(--bg), color-mix(in srgb, var(--bg) 77%, var(--panel-2)));
  box-shadow: 0 2px 7px var(--focus-ring), inset 0 1px var(--bg);
  transform: translateX(calc(var(--selected-index) * 100%));
  transition: transform .4s var(--motion-spring);
  pointer-events: none;
}
@media (max-width: 405px) {
  .submission-picker label { gap: 4px; }
  .submission-picker label svg { width: 12px; }
}
@media (prefers-reduced-motion: reduce) { .submission-glider { transition: none; } }
</style>
