<!--
From Uiverse.io by Yaya12085 - https://uiverse.io/Yaya12085/nasty-wolverine-41
MIT License, Copyright (c) Yaya12085 (Yaya Mohamed)
-->
<script setup>
import { computed, ref, useId } from 'vue'

const files = defineModel({ type: Array, required: true })
const props = defineProps({ archive: Boolean, disabled: Boolean })
const id = useId()
const input = ref(null)
const dragDepth = ref(0)
const error = ref('')
const instruction = computed(() => props.archive ? '仅支持一个 .zip 归档' : '选择一个或多个 UTF-8 源代码文件，由服务端识别语言')
const accept = computed(() => props.archive ? '.zip' : undefined)

function selectFiles(list, fromDrop = false) {
  const selection = Array.from(list)
  const valid = (!props.archive || selection.length <= 1)
    && (!props.archive || selection.every(file => file.name.toLowerCase().endsWith('.zip')))
  if (!valid) {
    input.value.value = ''
    files.value = []
    error.value = instruction.value
    return
  }
  if (fromDrop) input.value.files = list
  files.value = selection
  error.value = ''
}

function drop(event) {
  dragDepth.value = 0
  if (props.disabled || !event.dataTransfer.files.length) return
  selectFiles(event.dataTransfer.files, true)
}
</script>

<template>
  <div class="review-file-drop">
    <strong class="file-drop-title">{{ archive ? '上传 ZIP 归档' : '上传代码文件' }}</strong>
    <p :id="`${id}-help`" class="file-drop-help">{{ instruction }}</p>
    <label :for="id" class="file-drop-target" :class="{ 'is-dragging': dragDepth > 0 && !disabled }"
      @dragenter.prevent="dragDepth++" @dragover.prevent
      @dragleave.prevent="dragDepth = Math.max(0, dragDepth - 1)" @drop.prevent="drop">
      <span class="file-drop-prompt">将{{ archive ? '归档' : '文件' }}拖到这里</span>
      <span aria-hidden="true">或</span>
      <input :id="id" ref="input" type="file" :accept="accept" :multiple="!archive" :disabled="disabled"
        :aria-label="archive ? '选择 ZIP 归档' : '选择代码文件'" :aria-describedby="`${id}-help`"
        @change="selectFiles($event.target.files)">
    </label>
    <p v-if="error" class="file-drop-error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.review-file-drop {
  min-width: 0;
  padding: 23px 12px 12px;
  border: 1px solid var(--border);
  border-radius: 20px;
  background: var(--bg);
  box-shadow: 0 10px 28px var(--accent-soft);
  text-align: center;
}
.file-drop-title { color: var(--ink-1); font-size: 21px; font-weight: 650; }
.file-drop-help { margin-top: 4px; color: var(--ink-3); font-size: 12px; }
.file-drop-target {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  margin-top: 18px;
  padding: 15px 10px 12px;
  border: 2px dashed var(--focus-ring);
  border-radius: var(--r-sm);
  color: var(--ink-2);
  background: var(--bg);
  cursor: pointer;
  transition: background .2s ease, border-color .2s ease;
}
.file-drop-target:has(input:enabled):is(:hover, .is-dragging, :focus-within) {
  border-color: var(--ink-3);
  background: var(--panel-2);
}
.file-drop-target:has(input:disabled) { cursor: not-allowed; opacity: .55; }
.file-drop-prompt { font-size: 16px; font-weight: 700; color: var(--ink-1); }
.file-drop-target input {
  width: min(100%, 350px);
  min-width: 0;
  padding: 2px;
  border-color: var(--focus-ring);
  color: var(--ink-2);
  font-size: 12px;
  text-align: start;
}
.file-drop-target input::file-selector-button {
  margin-inline-end: 10px;
  padding: 8px 12px;
  border: 0;
  border-radius: 7px;
  background: var(--accent);
  color: var(--on-accent);
  font: inherit;
  cursor: pointer;
  transition: background .2s ease;
}
.file-drop-target input:enabled::file-selector-button:hover { background: var(--accent-hover); }
.file-drop-error { margin: 8px 0 0; color: var(--high); font-size: 12px; }
@media (prefers-reduced-motion: reduce) {
  .file-drop-target, .file-drop-target input::file-selector-button { transition: none; }
}
</style>
