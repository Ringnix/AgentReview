<!--
From Uiverse.io by Yaya12085 - https://uiverse.io/Yaya12085/nasty-wolverine-41
MIT License, Copyright (c) Yaya12085 (Yaya Mohamed)
-->
<script setup>
import { computed, nextTick, ref, useId } from 'vue'
import { FileArchive, FileCode2, X } from '@lucide/vue'
import { burstRow, measureRows, reduceMotion, springRows } from '../ui-motion'

const files = defineModel({ type: Array, required: true })
const props = defineProps({ archive: Boolean, disabled: Boolean, status: String })
const emit = defineEmits(['removing'])
const list = ref(null)
const removing = ref('')
const pathOf = file => (file.webkitRelativePath || file.name).replaceAll(String.fromCharCode(92), '/')
const keyOf = file => pathOf(file).toLowerCase()
const id = useId()
const input = ref(null)
const dragDepth = ref(0)
const error = ref('')
const accept = computed(() => props.archive ? '.zip' : undefined)

function selectFiles(source) {
  if (props.disabled || removing.value) return
  const selection = Array.from(source)
  if (input.value) input.value.value = ''
  if (!selection.length) return
  const valid = (!props.archive || selection.length <= 1)
    && (!props.archive || selection.every(file => file.name.toLowerCase().endsWith('.zip')))
  if (!valid) {
    error.value = '请一次选择一个扩展名为 .zip 的文件。'
    return
  }
  const unique = new Map((props.archive ? [] : files.value).map(file => [keyOf(file), file]))
  selection.forEach(file => unique.set(keyOf(file), file))
  files.value = [...unique.values()]
  error.value = ''
}

function drop(event) {
  dragDepth.value = 0
  if (props.disabled || !event.dataTransfer.files.length) return
  selectFiles(event.dataTransfer.files)
}

async function remove(file, event) {
  if (removing.value) return
  const key = keyOf(file)
  const button = event.currentTarget
  const row = button.closest('li')
  const returnFocus = document.activeElement === button
  const reduced = reduceMotion()
  const previous = reduced ? null : measureRows(list.value)
  removing.value = key
  emit('removing', true)
  try {
    if (!reduced) {
      try { await burstRow(row) } catch { row.style.visibility = '' }
    }
    if (!row.isConnected) return
    const index = files.value.findIndex(item => keyOf(item) === key)
    files.value = files.value.filter(item => keyOf(item) !== key)
    error.value = ''
    await nextTick()
    const remaining = Array.from(list.value?.children || [])
    if (previous) springRows(list.value, previous)
    if (returnFocus) {
      const next = remaining[Math.min(index, remaining.length - 1)]
      const focusTarget = next?.querySelector('button') || input.value
      focusTarget?.focus()
    }
  } finally {
    removing.value = ''
    emit('removing', false)
  }
}
</script>

<template>
  <div class="review-file-drop">
    <strong class="file-drop-title">{{ archive ? '上传 ZIP 归档' : '上传代码文件' }}</strong>
    <label :for="id" class="file-drop-target" :class="{ 'is-dragging': dragDepth > 0 && !disabled }"
      @dragenter.prevent="dragDepth++" @dragover.prevent
      @dragleave.prevent="dragDepth = Math.max(0, dragDepth - 1)" @drop.prevent="drop">
      <span class="file-drop-prompt">将{{ archive ? '归档' : '文件' }}拖到这里</span>
      <span aria-hidden="true">或</span>
      <input :id="id" ref="input" type="file" class="sr-only" :accept="accept" :multiple="!archive" :disabled="disabled || !!removing"
        :aria-label="archive ? '选择 ZIP 归档' : '选择代码文件'"
        @change="selectFiles($event.target.files)">
      <span class="file-drop-pick" aria-hidden="true">{{ archive ? '选择 ZIP' : '选择文件' }}</span>
    </label>
    <p v-if="error" class="file-drop-error" role="alert">{{ error }}</p>
    <ul v-if="files.length" ref="list" class="uploaded-files" :aria-label="archive ? '已选 ZIP 项目' : '已选代码文件'">
      <li v-for="file in files" :key="keyOf(file)" :data-motion-key="keyOf(file)"
        class="uploaded-file" :class="{ 'is-removing': removing === keyOf(file) }">
        <button type="button" class="icon-button uploaded-delete" :aria-label="'移除 ' + pathOf(file)"
          :aria-disabled="!!removing" :disabled="disabled" @click="remove(file, $event)"><X :size="16" /></button>
        <component :is="archive ? FileArchive : FileCode2" :size="17" class="uploaded-icon" aria-hidden="true" />
        <span class="uploaded-name" :title="pathOf(file)">{{ pathOf(file) }}</span>
      </li>
    </ul>
    <p v-if="status" class="upload-status" role="status">{{ status }}</p>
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
.file-drop-pick {
  display: inline-flex; align-items: center; justify-content: center; min-height: 38px;
  padding: 7px 14px; margin-top: 3px; border-radius: 8px;
  background: var(--accent); color: var(--on-accent); font-size: 13px; font-weight: 650;
  transition: background .2s ease, transform .28s var(--motion-press);
}
.file-drop-target:hover .file-drop-pick { background: var(--accent-hover); }
.file-drop-target:active .file-drop-pick { transform: scale(.94); }
.file-drop-target:focus-within .file-drop-pick { outline: 2px solid var(--accent); outline-offset: 3px; }
.uploaded-files { list-style: none; display: grid; gap: 7px; margin: 12px 0 0; padding: 0; text-align: left; }
.uploaded-file {
  display: grid; grid-template-columns: 34px 18px minmax(0, 1fr); align-items: center; gap: 7px;
  min-height: 46px; padding: 3px 8px 3px 4px; background: var(--panel-2); border: 1px solid var(--border);
  border-radius: var(--r-sm); color: var(--ink-1);
}
.uploaded-file.is-removing { pointer-events: none; }
.uploaded-delete.icon-button { width: 34px; height: 34px; color: var(--ink-2); }
.uploaded-delete:hover { color: var(--high); }
.uploaded-name { overflow-wrap: anywhere; font-size: 13px; font-weight: 550; }
.uploaded-icon, .upload-status { color: var(--ink-3); }
.upload-status { margin-top: 9px; text-align: left; font-size: 12px; }
.file-drop-error { margin: 8px 0 0; color: var(--high); font-size: 12px; }
@media (prefers-reduced-motion: reduce) {
  .file-drop-target, .file-drop-pick { transition: none; }
}
</style>
