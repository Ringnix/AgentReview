<script setup>
import { onBeforeUnmount, ref, shallowRef } from 'vue'
import { api } from '../api'
import ChangeRiskReportDetails from './ChangeRiskReportDetails.vue'

const props = defineProps({
  repository: { type: String, required: true },
  base: { type: String, required: true },
  target: { type: String, required: true },
})
const emit = defineEmits(['settled'])
const report = shallowRef(null)
const error = ref('')
const pending = ref(false)
let mounted = true
let timer

function stopPolling() {
  mounted = false
  clearTimeout(timer)
}
onBeforeUnmount(stopPolling)

async function poll(job, deadline) {
  try {
    const result = await api('POST', '/change-impact/report-status', { job })
    if (!mounted) return
    if (result.status === 'RUNNING' && Date.now() < deadline) {
      timer = setTimeout(() => poll(job, deadline), 1200)
      return
    }
    if (result.status === 'DONE') report.value = result.report
    else error.value = result.message || '报告仍在生成，可稍后在历史报告中查看进度。'
    emit('settled')
  } catch (failure) {
    if (mounted) error.value = failure.message
  }
  if (mounted) pending.value = false
}

async function generate() {
  pending.value = true
  error.value = ''
  report.value = null
  try {
    const { job } = await api('POST', '/change-impact/report', {
      repository: props.repository, base: props.base, target: props.target,
    })
    if (mounted) await poll(job, Date.now() + 300_000)
  } catch (failure) {
    if (mounted) {
      error.value = failure.message
      pending.value = false
    }
  }
}
</script>

<template>
  <section class="panel report-panel" aria-labelledby="change-report-title">
    <header>
      <div><h2 id="change-report-title">变更风险报告</h2><p class="muted">生成报告会将取样的变更源码和依赖上下文发送给系统设置中的模型提供方。</p></div>
      <button type="button" class="button button-primary" :disabled="pending" @click="generate">生成风险报告</button>
    </header>
    <p v-if="pending" role="status">四个评审维度正在分析取样证据…</p>
    <p v-if="error" role="alert" class="error-text">{{ error }}</p>
    <ChangeRiskReportDetails v-if="report" :report="report" />
  </section>
</template>

<style scoped>
.report-panel { display: grid; gap: 14px; min-width: 0; padding: 20px; }
.report-panel header { display: flex; justify-content: space-between; align-items: start; flex-wrap: wrap; gap: 12px; }
</style>
