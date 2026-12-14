<!--
From Uiverse.io by vinodjangid07 - https://uiverse.io/vinodjangid07/brave-elephant-94
MIT License, Copyright (c) vinodjangid07 (Vinod Jangid)
-->
<!-- Visual panel adapted from Uiverse.io by abdinejad - https://uiverse.io/abdinejad/tall-stingray-83 -->
<script setup>
import { nextTick, ref, watch } from 'vue'

const open = defineModel({ type: Boolean })
const props = defineProps({ title: String, destructive: Boolean, width: String, size: String, closeOnClickModal: { type: Boolean, default: true } })
const emit = defineEmits(['closed'])
const dialog = ref()
watch(open, async value => {
  await nextTick()
  if (!dialog.value) return
  if (value && !dialog.value.open) dialog.value.showModal()
  if (!value && dialog.value.open) dialog.value.close()
}, { immediate: true })
function closed() {
  open.value = false
  emit('closed')
}
</script>

<template>
  <Teleport to="body">
    <dialog ref="dialog" class="review-dialog panel" :class="{ 'review-dialog-side': !!size, 'delete-dialog': destructive }"
      :style="{ '--dialog-width': size || width }" :aria-label="title"
      @close="closed" @click.self="props.closeOnClickModal && (open = false)">
      <div class="review-dialog-content">
        <header class="panel-heading">
          <h2>{{ title }}</h2>
          <button type="button" class="icon-button" aria-label="关闭此对话框" @click="open = false">×</button>
        </header>
        <div class="detail-body"><slot /></div>
      </div>
    </dialog>
  </Teleport>
</template>

<style scoped>
.review-dialog { width: var(--dialog-width, min(92vw, 480px)); max-width: 100vw; max-height: 92dvh; padding: 0; color: var(--ink-1); }
.review-dialog::backdrop { background: #12121266; }
.delete-dialog { width: min(360px, calc(100vw - 32px)); border-radius: 20px; box-shadow: 20px 20px 30px #0002; }
.delete-dialog .review-dialog-content { position: relative; padding: 24px; }
.delete-dialog .panel-heading { padding: 0 30px 5px 0; border: 0; }
.delete-dialog .panel-heading h2 { font-size: 20px; }
.delete-dialog .icon-button { position: absolute; inset: 12px 12px auto auto; }
.delete-dialog .detail-body { padding: 0; gap: 20px; color: var(--ink-2); overflow-wrap: anywhere; }
.delete-dialog :deep(.actions) { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.delete-dialog :deep(.button-outline) { background: var(--panel-2); border-color: transparent; }
.delete-dialog :deep(.button-primary) { background: var(--high); border-color: transparent; }
.delete-dialog :deep(.button-primary:hover) { background: color-mix(in srgb, var(--high) 86%, black); }
.review-dialog-side { margin: 0 0 0 auto; height: 100dvh; max-height: 100dvh; }
</style>
