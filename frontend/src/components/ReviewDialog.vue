<!-- Visual panel adapted from Uiverse.io by abdinejad - https://uiverse.io/abdinejad/tall-stingray-83 -->
<script setup>
import { nextTick, ref, watch } from 'vue'

const open = defineModel({ type: Boolean })
const props = defineProps({ title: String, width: String, size: String, closeOnClickModal: { type: Boolean, default: true } })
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
    <dialog ref="dialog" class="review-dialog panel" :class="{ 'review-dialog-side': !!size }"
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
.review-dialog-side { margin: 0 0 0 auto; height: 100dvh; max-height: 100dvh; }
</style>
