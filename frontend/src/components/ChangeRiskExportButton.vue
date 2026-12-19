<script setup>
import { ref } from 'vue'
import { downloadChangeRiskReport } from '../api'

const props = defineProps({
  reportId: { type: String, required: true },
  comparisonId: { type: String, default: '' },
})
const busy = ref(false)
const error = ref('')

async function download() {
  busy.value = true
  error.value = ''
  try {
    await downloadChangeRiskReport(props.reportId, props.comparisonId)
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="export-action">
    <button type="button" class="button button-outline" :disabled="busy" @click="download">
      {{ busy ? '正在导出…' : comparisonId ? '导出对比结果' : '导出报告' }}
    </button>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.export-action { display: grid; justify-items: start; gap: 6px; }
</style>
