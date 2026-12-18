<script setup>
import BackLink from '../components/BackLink.vue'
import MarkdownExportButton from '../components/MarkdownExportButton.vue'
import { readableTaskText } from '../friendly-errors'
import ReportDateRange from '../components/ReportDateRange.vue'
import ReviewPagination from '../components/ReviewPagination.vue'
import { reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ChevronRight, ListChecks } from '@lucide/vue'
import { ElMessage } from '../ui-feedback'
import { api, downloadReport } from '../api'
import { agents, categories, conclusions, dateTime, languages, modes, severities } from '../labels'
import { useResource } from '../useResource'
import Pill from '../components/Pill.vue'
import StateBlock from '../components/StateBlock.vue'
import SearchField from '../components/SearchField.vue'

const route = useRoute()
const page = ref(1)
const form = reactive({ keyword: '', from: '', to: '' })
const filters = ref({})
const exportState = ref('ready')
const id = () => route.params.id
const { data, pending, error, refresh } = useResource(() => id()
  ? api('GET', `/reports/${id()}`)
  : api('GET', '/reports', null, { ...filters.value, current: page.value, pageSize: 10 }),
[id, page, filters])
watch(id, () => { page.value = 1; exportState.value = 'ready' })

function filter() {
  page.value = 1
  filters.value = { keyword: form.keyword.trim() || undefined, from: form.from || undefined, to: form.to || undefined }
}
async function download() {
  if (exportState.value === 'busy') return
  const taskId = id()
  exportState.value = 'busy'
  try {
    await downloadReport(taskId)
    if (id() === taskId) exportState.value = 'done'
  } catch (failure) {
    if (id() !== taskId) return
    exportState.value = 'ready'
    ElMessage.error(failure.message)
  }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading">
      <div><BackLink v-if="id()" to="/reports">返回报告历史</BackLink>
        <h1>{{ id() ? `评审报告 #${id()}` : '报告与历史' }}</h1><p>{{ id() ? '查看评审结论、覆盖范围与问题统计。' : '按关键词或日期查询已生成的报告。' }}</p></div>
      <MarkdownExportButton v-if="id() && data" :state="exportState" @click="download" />
    </header>
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" @retry="refresh">
      <section v-if="data && !id()" class="panel table-panel">
        <form class="toolbar report-filters" role="search" aria-label="历史报告查询" @submit.prevent="filter">
          <ReportDateRange v-model:from="form.from" v-model:to="form.to" />
          <SearchField v-model="form.keyword" type="search" maxlength="200" aria-label="报告关键词" placeholder="搜索项目名称、说明或文件" submit-label="搜索" />
        </form>
        <StateBlock v-if="!data.records.length" empty message="没有符合条件的报告" />
        <div v-else class="table-scroll" tabindex="0" role="region" aria-label="评审报告列表"><table class="data-table">
          <thead><tr><th>项目与任务</th><th>模式</th><th>结论</th><th>问题数</th><th>生成时间</th><th><span class="sr-only">查看详情</span></th></tr></thead>
          <tbody><tr v-for="report in data.records" :key="report.reportId" class="linked-table-row">
            <td><RouterLink class="table-primary row-link" :to="`/reports/${report.taskId}`">{{ report.projectName || '评审报告' }}</RouterLink><span class="table-sub">任务 #{{ report.taskId }}</span></td>
            <td>{{ modes[report.reviewMode] }}</td><td><Pill :value="report.conclusion" :label="conclusions[report.conclusion]" /></td><td>{{ report.issueCount }}</td><td>{{ dateTime(report.generatedAt) }}</td><td><ChevronRight class="row-chevron" :size="18" aria-hidden="true" /></td>
          </tr></tbody>
        </table></div>
        <ReviewPagination v-if="data.total > 10" v-model:current-page="page" class="pagination" :page-size="10" :total="data.total" />
      </section>
      <div v-else-if="data" class="page-flow compact-flow">
        <section class="panel detail-panel">
          <header class="panel-heading"><div><h2>评审结论</h2><p>{{ modes[data.reviewMode] }} · {{ dateTime(data.generatedAt) }}</p></div><Pill :value="data.conclusion" :label="conclusions[data.conclusion]" /></header>
          <div class="detail-body stack-form">
            <p class="report-summary">{{ data.summary || '暂无结论摘要。' }}</p>
            <p v-if="data.coverageNote" class="warning-text" role="status">{{ readableTaskText(data.coverageNote, '部分评审维度未完成。') }}</p>
            <RouterLink class="button button-outline align-start" :to="`/results/${id()}`"><ListChecks :size="16" /> 查看问题与修复建议</RouterLink>
          </div>
        </section>
        <section class="panel detail-panel"><header class="panel-heading"><h2>问题统计</h2><strong>{{ data.statistics?.total ?? 0 }} 条问题</strong></header><div class="report-stats">
          <div><h3>严重程度</h3><dl><div v-for="(label, key) in severities" :key="key"><dt>{{ label }}</dt><dd>{{ data.statistics?.bySeverity?.[key] || 0 }}</dd></div></dl></div>
          <div><h3>问题类别</h3><dl><div v-for="(label, key) in categories" :key="key"><dt>{{ label }}</dt><dd>{{ data.statistics?.byCategory?.[key] || 0 }}</dd></div></dl></div>
          <div v-if="data.statistics?.byLanguage"><h3>评审文件</h3><p>{{ data.statistics.reviewedFiles }} / {{ data.statistics.submittedFiles }} 个文件</p><dl><div v-for="(count, language) in data.statistics.byLanguage" :key="language"><dt>{{ languages[language] || language }}</dt><dd>{{ count }}</dd></div></dl></div>
          <div><h3>评审来源</h3><dl><div v-for="(label, key) in agents" :key="key"><dt>{{ label }}</dt><dd>{{ data.statistics?.byAgent?.[key] || 0 }}</dd></div></dl></div>
        </div></section>
      </div>
    </StateBlock>
  </div>
</template>
