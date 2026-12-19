<script setup>
import { computed } from 'vue'
import { changeRisks as risks } from '../labels'
import ChangeRiskExportButton from './ChangeRiskExportButton.vue'
import ChangeRiskFindingEvidence from './ChangeRiskFindingEvidence.vue'

const props = defineProps({ result: { type: Object, required: true } })
const sides = computed(() => [
  { label: '基准报告', ...props.result.baseline },
  { label: '对比报告', ...props.result.comparison },
])
const onlyInOne = computed(() => [
  { title: '新增问题', side: '对比报告', findings: props.result.added },
  { title: '消失问题', side: '基准报告', findings: props.result.disappeared },
])
</script>

<template>
  <section class="comparison" aria-labelledby="change-comparison-title">
    <header class="comparison-heading">
      <h3 id="change-comparison-title">{{ result.baseline.summary.repository }} · 报告对比结果</h3>
      <ChangeRiskExportButton :report-id="result.baseline.summary.id" :comparison-id="result.comparison.summary.id" />
    </header>
    <p class="muted">新增与消失按两份报告的已检出问题统计。取样范围或分析状态的变化也可能影响结果。</p>
    <div class="comparison-sides">
      <div v-for="side in sides" :key="side.label">
        <h4>{{ side.label }}</h4>
        <p class="comparison-versions">提交范围 <code>{{ side.summary.base }}</code> → <code>{{ side.summary.target }}</code></p>
        <p class="muted">取样 {{ side.sampledFiles }} / {{ side.changedFiles }} 个变更文件。{{ side.samplingLimited ? '范围受限。' : '' }}{{ side.failedAgents ? `${side.failedAgents} 个分析维度未完成。` : '' }}</p>
      </div>
    </div>
    <p>风险等级未变 {{ result.unchanged }} 项</p>
    <div v-for="group in onlyInOne" :key="group.title" class="comparison-group">
      <h4>{{ group.title }}（{{ group.findings.length }}）</h4>
      <details v-for="(finding, index) in group.findings" :key="index">
        <summary>{{ finding.title }} · {{ risks[finding.risk] }}</summary>
        <h5>{{ group.side }}</h5>
        <ChangeRiskFindingEvidence :finding="finding" />
      </details>
    </div>
    <div class="comparison-group">
      <h4>风险等级变化（{{ result.riskChanges.length }}）</h4>
      <details v-for="(change, index) in result.riskChanges" :key="index">
        <summary>{{ change.after.title }} · {{ risks[change.before.risk] }} → {{ risks[change.after.risk] }}</summary>
        <div class="comparison-sides">
          <div><h5>基准报告</h5><ChangeRiskFindingEvidence :finding="change.before" show-risk /></div>
          <div><h5>对比报告</h5><ChangeRiskFindingEvidence :finding="change.after" show-risk /></div>
        </div>
      </details>
    </div>
    <div v-if="result.uncertain.length" class="comparison-group">
      <h4>待确认匹配（{{ result.uncertain.length }} 组）</h4>
      <p class="muted">以下同名问题有多个可能对应项，请根据源码证据核对。</p>
      <details v-for="(group, index) in result.uncertain" :key="index">
        <summary>{{ group.before[0].title }} · {{ group.before.length }} 项 → {{ group.after.length }} 项</summary>
        <div class="comparison-sides">
          <div>
            <h5>基准报告</h5>
            <ChangeRiskFindingEvidence v-for="(finding, i) in group.before" :key="i" :finding="finding" show-risk />
          </div>
          <div>
            <h5>对比报告</h5>
            <ChangeRiskFindingEvidence v-for="(finding, i) in group.after" :key="i" :finding="finding" show-risk />
          </div>
        </div>
      </details>
    </div>
  </section>
</template>

<style scoped>
.comparison { display: grid; gap: 12px; border-top: 1px solid var(--border); padding-top: 16px; min-width: 0; }
.comparison-heading { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: start; gap: 8px; }
.comparison-group, .comparison-sides > div { display: grid; gap: 8px; min-width: 0; }
.comparison-sides { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr)); gap: 12px; }
.comparison-versions { overflow-wrap: anywhere; }
.comparison-group details { border: 1px solid var(--border); border-radius: 10px; padding: 10px 12px; }
.comparison-group details[open] summary { margin-bottom: 10px; }
.comparison-group summary { cursor: pointer; font-weight: 650; overflow-wrap: anywhere; }
</style>
