<script setup>
defineProps({ report: { type: Object, required: true } })

const risks = { CRITICAL: '严重', HIGH: '高', MEDIUM: '中', LOW: '低', UNDETERMINED: '待判定' }
const names = { BugAgent: '功能缺陷', SecurityAgent: '安全风险', PerformanceAgent: '性能问题', QualityAgent: '代码质量' }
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

<style scoped>
.risk-summary, .report-finding { display: grid; gap: 6px; }
.report-finding { border-top: 1px solid var(--border); padding-top: 12px; overflow-wrap: anywhere; }
.agent-status { display: flex; flex-wrap: wrap; gap: 6px 18px; padding: 0; margin: 0; list-style: none; }
[data-risk="CRITICAL"], [data-risk="HIGH"] { color: var(--critical); }
[data-risk="MEDIUM"] { color: var(--medium); }
figure { margin: 0; min-width: 0; }
figcaption { display: flex; flex-wrap: wrap; gap: 6px; font-size: 13px; }
pre { margin: 4px 0 0; overflow: auto; padding: 8px; background: var(--panel-2); border-radius: 6px; }
</style>
