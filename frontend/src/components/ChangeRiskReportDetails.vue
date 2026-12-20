<script setup>
import { changeAgents as names, changeRisks as risks } from '../labels'
import ChangeRiskFindingEvidence from './ChangeRiskFindingEvidence.vue'

defineProps({ report: { type: Object, required: true } })
</script>

<template>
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
    <ChangeRiskFindingEvidence :finding="finding" />
  </article>
</template>

<style scoped>
.risk-summary, .report-finding { display: grid; gap: 6px; }
.report-finding { border-top: 1px solid var(--border); padding-top: 12px; overflow-wrap: anywhere; }
.agent-status { display: flex; flex-wrap: wrap; gap: 6px 18px; padding: 0; margin: 0; list-style: none; }
[data-risk="CRITICAL"], [data-risk="HIGH"] { color: var(--critical); }
[data-risk="MEDIUM"] { color: var(--medium); }
</style>
