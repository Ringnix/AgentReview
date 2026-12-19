<script setup>
import { onBeforeUnmount, ref, shallowRef } from 'vue'
import { api } from '../api'

const props = defineProps({
  repository: { type: String, required: true },
  base: { type: String, required: true },
  target: { type: String, required: true },
})
const report = shallowRef(null)
const error = ref('')
const pending = ref(false)
const risks = { CRITICAL: '严重', HIGH: '高', MEDIUM: '中', LOW: '低', UNDETERMINED: '待判定' }
const names = { BugAgent: '功能缺陷', SecurityAgent: '安全风险', PerformanceAgent: '性能问题', QualityAgent: '代码质量' }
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
    else error.value = result.message || '报告尚未完成，请稍后重新生成'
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
    <template v-if="report">
      <div class="risk-summary">
        <strong :data-risk="report.risk">风险等级 {{ risks[report.risk] }}</strong>
        <p>{{ report.reason }}</p>
        <p class="muted">取样 {{ report.sampled_files }} / {{ report.changed_files }} 个变更文件。{{ report.sampling_limited ? '部分变更未进入取样。' : '' }}</p>
      </div>
      <ul class="agent-status">
        <li v-for="agent in report.agents" :key="agent.name">
          {{ names[agent.name] || agent.name }} · {{ agent.status === 'SUCCESS' ? '已完成' : '分析失败' }}
        </li>
      </ul>
      <article v-for="(finding, index) in report.findings" :key="index" class="report-finding">
        <h3><span :data-risk="finding.risk">{{ risks[finding.risk] }}</span> {{ finding.title }}</h3>
        <p class="muted">{{ finding.sources.map(name => names[name] || name).join('、') }}</p>
        <p>{{ finding.reason }}</p>
        <figure v-for="(evidence, i) in finding.evidence" :key="i">
          <figcaption>
            {{ evidence.revision === 'base' ? '基准版本' : '目标版本' }}
            <code :title="evidence.commit">{{ evidence.commit.slice(0, 8) }}</code>
            <code>{{ evidence.path }}:{{ evidence.line }}</code>
            <span v-if="evidence.symbol"> · {{ evidence.symbol.name }}</span>
          </figcaption>
          <pre><code>{{ evidence.text }}</code></pre>
        </figure>
      </article>
    </template>
  </section>
</template>

<style scoped>
.report-panel { display: grid; gap: 14px; min-width: 0; padding: 20px; }
.report-panel header { display: flex; justify-content: space-between; align-items: start; flex-wrap: wrap; gap: 12px; }
.risk-summary, .report-finding { display: grid; gap: 6px; }
.report-finding { border-top: 1px solid var(--border); padding-top: 12px; overflow-wrap: anywhere; }
.agent-status { display: flex; flex-wrap: wrap; gap: 6px 18px; padding: 0; margin: 0; list-style: none; }
[data-risk="CRITICAL"], [data-risk="HIGH"] { color: var(--critical); }
[data-risk="MEDIUM"] { color: var(--medium); }
figure { margin: 0; min-width: 0; }
figcaption { display: flex; flex-wrap: wrap; gap: 6px; font-size: 13px; }
pre { margin: 4px 0 0; overflow: auto; padding: 8px; background: var(--panel-2); border-radius: 6px; }
</style>
