<script setup>
import { reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, Download, ListChecks, Search } from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { api, downloadReport } from '../api'
import { agents, categories, conclusions, dateTime, modes, severities } from '../labels'
import { useResource } from '../useResource'
import Pill from '../components/Pill.vue'
import StateBlock from '../components/StateBlock.vue'

const route = useRoute()
const page = ref(1)
const form = reactive({ taskId: '', projectId: '', from: '', to: '' })
const filters = ref({})
const downloading = ref(false)
const id = () => route.params.id
const { data, pending, error, refresh } = useResource(() => id()
  ? api('GET', `/reports/${id()}`)
  : api('GET', '/reports', null, { ...filters.value, current: page.value, pageSize: 10 }),
[id, page, filters])
watch(id, () => { page.value = 1 })

function filter() {
  page.value = 1
  filters.value = Object.fromEntries(Object.entries(form).filter(([, value]) => value !== ''))
}
async function download() {
  downloading.value = true
  try { await downloadReport(id()) }
  catch (failure) { ElMessage.error(failure.message) }
  finally { downloading.value = false }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading">
      <div><RouterLink v-if="id()" to="/reports" class="back-link"><ArrowLeft :size="15" /> 返回报告历史</RouterLink>
        <h1>{{ id() ? `评审报告 #${id()}` : '报告与历史' }}</h1><p>{{ id() ? '查看评审结论、覆盖范围与问题统计。' : '按项目、任务或日期查询已生成的报告。' }}</p></div>
      <button v-if="id() && data" class="button button-primary" :disabled="downloading" @click="download"><Download :size="17" /> {{ downloading ? '正在导出…' : '导出 Markdown' }}</button>
    </header>
    <StateBlock :error="error" :busy="pending && !data" @retry="refresh">
      <section v-if="data && !id()" class="panel table-panel">
        <form class="toolbar report-filters" @submit.prevent="filter">
          <input v-model="form.projectId" type="number" min="1" aria-label="项目 ID" placeholder="项目 ID">
          <input v-model="form.taskId" type="number" min="1" aria-label="任务 ID" placeholder="任务 ID">
          <label>开始日期<input v-model="form.from" type="date" :max="form.to || undefined"></label>
          <label>结束日期<input v-model="form.to" type="date" :min="form.from || undefined"></label>
          <button class="button button-outline"><Search :size="16" /> 查询</button>
        </form>
        <StateBlock v-if="!data.records.length" empty message="没有符合条件的报告" />
        <div v-else class="table-scroll"><table class="data-table">
          <thead><tr><th>项目与任务</th><th>模式</th><th>结论</th><th>问题数</th><th>生成时间</th></tr></thead>
          <tbody><tr v-for="report in data.records" :key="report.reportId">
            <td><RouterLink class="table-primary" :to="`/reports/${report.taskId}`">{{ report.projectName || '评审报告' }}</RouterLink><span class="table-sub">任务 #{{ report.taskId }}</span></td>
            <td>{{ modes[report.reviewMode] }}</td><td><Pill :value="report.conclusion" :label="conclusions[report.conclusion]" /></td><td>{{ report.issueCount }}</td><td>{{ dateTime(report.generatedAt) }}</td>
          </tr></tbody>
        </table></div>
        <el-pagination v-if="data.total > 10" v-model:current-page="page" class="pagination" layout="prev, pager, next" :page-size="10" :total="data.total" />
      </section>
      <div v-else-if="data" class="page-flow compact-flow">
        <section class="panel detail-panel">
          <header class="panel-heading"><div><h2>评审结论</h2><p>{{ modes[data.reviewMode] }} · {{ dateTime(data.generatedAt) }}</p></div><Pill :value="data.conclusion" :label="conclusions[data.conclusion]" /></header>
          <div class="detail-body stack-form">
            <p class="report-summary">{{ data.summary || '暂无结论摘要。' }}</p>
            <p v-if="data.coverageNote" class="warning-text" role="status">{{ data.coverageNote }}</p>
            <RouterLink class="button button-outline align-start" :to="`/results/${id()}`"><ListChecks :size="16" /> 查看问题与修复建议</RouterLink>
          </div>
        </section>
        <section class="panel detail-panel"><header class="panel-heading"><h2>问题统计</h2><strong>{{ data.statistics?.total ?? 0 }} 条问题</strong></header><div class="report-stats">
          <div><h3>严重程度</h3><dl><div v-for="(label, key) in severities" :key="key"><dt>{{ label }}</dt><dd>{{ data.statistics?.bySeverity?.[key] || 0 }}</dd></div></dl></div>
          <div><h3>问题类别</h3><dl><div v-for="(label, key) in categories" :key="key"><dt>{{ label }}</dt><dd>{{ data.statistics?.byCategory?.[key] || 0 }}</dd></div></dl></div>
          <div><h3>评审来源</h3><dl><div v-for="(label, key) in agents" :key="key"><dt>{{ label }}</dt><dd>{{ data.statistics?.byAgent?.[key] || 0 }}</dd></div></dl></div>
        </div></section>
      </div>
    </StateBlock>
  </div>
</template>
