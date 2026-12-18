<script setup>
import BackLink from '../components/BackLink.vue'
import LoadingLabel from '../components/LoadingLabel.vue'
import GlassSelect from '../components/GlassSelect.vue'
import ReviewPagination from '../components/ReviewPagination.vue'
import ReviewDialog from '../components/ReviewDialog.vue'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ChevronRight, CodeXml, FileCheck2 } from '@lucide/vue'
import { ElMessage } from '../ui-feedback'
import { api } from '../api'
import { agents, categories, issueStatus, languageLabel, selectOptions, severities } from '../labels'
import { useResource } from '../useResource'
import Pill from '../components/Pill.vue'
import StateBlock from '../components/StateBlock.vue'
import SearchField from '../components/SearchField.vue'

const severityOptions = selectOptions(severities, '全部等级')
const categoryOptions = selectOptions(categories, '全部类别')
const statusFilters = selectOptions(issueStatus, '全部状态')
const statusOptions = selectOptions(issueStatus)
const route = useRoute()
const page = ref(1)
const searchTerm = ref('')
const filters = reactive({ severity: '', category: '', status: '', keyword: '' })
const issueId = ref(null)
const drawer = ref(false)
const drawerOrigin = ref(null)
const selectedStatus = ref('')
const saving = ref(false)
const fileId = ref(null)
const codePanel = ref(null)
const taskId = () => route.params.id
const { data, error, pending, refresh } = useResource(() => taskId()
  ? api('GET', `/review-tasks/${taskId()}/issues`, null, {
    ...Object.fromEntries(Object.entries(filters).filter(([, value]) => value)),
    current: page.value, pageSize: 10,
  })
  : api('GET', '/review-tasks', null, { status: 'COMPLETED', current: page.value, pageSize: 10 }),
[taskId, filters, page])
const issue = useResource(() => issueId.value ? api('GET', `/issues/${issueId.value}`) : null, [issueId])
const submission = useResource(async () => {
  if (!taskId()) return null
  const task = await api('GET', `/review-tasks/${taskId()}`)
  return api('GET', `/submissions/${task.submissionId}`)
}, [taskId])
const source = useResource(() => fileId.value && submission.data.value
  ? api('GET', `/submissions/${submission.data.value.submissionId}/files/${fileId.value}`) : null,
[fileId, submission.data])

const lineEntries = computed(() => (source.data.value?.content || '').split(/\r?\n/))
const fileIndex = computed(() => new Map(submission.data.value?.fileTree.map(file => [file.path, file]) || []))
const sourceFile = computed(() => fileIndex.value.get(issue.data.value?.filePath))
const needsReview = value => value.verifyFlag !== 'VERIFIED' || (value.confidence != null && value.confidence < 0.7) || value.conflictFlag === 1
watch(taskId, () => {
  drawer.value = false
  issueId.value = null
  page.value = 1
  searchTerm.value = ''
  filters.keyword = ''
})
watch(issue.data, value => { selectedStatus.value = value?.status || ''; fileId.value = null })
watch(source.data, async value => {
  if (!value) return
  await nextTick()
  const current = codePanel.value?.querySelector('[data-current="true"]')
  if (current && codePanel.value) codePanel.value.scrollTop = Math.max(0, current.offsetTop - 60)
})

function inspect(id, event) {
  drawerOrigin.value = event.currentTarget.getBoundingClientRect()
  issueId.value = id
  drawer.value = true
}
async function saveStatus() {
  if (!issueId.value) return
  saving.value = true
  try {
    await api('PATCH', `/issues/${issueId.value}/status`, { status: selectedStatus.value })
    await issue.refresh()
    await refresh()
    ElMessage.success('问题状态已更新')
  } catch (failure) { ElMessage.error(failure.message) }
  finally { saving.value = false }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading">
      <div><BackLink v-if="taskId()" to="/results">返回评审结果</BackLink>
        <h1>{{ taskId() ? `评审结果 #${taskId()}` : '评审结果' }}</h1><p>{{ taskId() ? '按问题名、文件名、严重程度和处理状态定位问题。' : '选择一个已完成的任务，查看其问题与证据。' }}</p></div>
      <RouterLink v-if="taskId()" class="button button-outline" :to="`/reports/${taskId()}`"><FileCheck2 :size="16" /> 查看报告</RouterLink>
    </header>
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" @retry="refresh">
      <section v-if="data" class="panel table-panel">
        <form v-if="taskId()" class="toolbar" role="search" aria-label="评审问题搜索" @submit.prevent="page = 1; filters.keyword = searchTerm.trim()">
          <GlassSelect v-model="filters.severity" label="严重程度" :options="severityOptions" @change="page = 1" />
          <GlassSelect v-model="filters.category" label="问题类别" :options="categoryOptions" @change="page = 1" />
          <GlassSelect v-model="filters.status" label="问题状态" :options="statusFilters" @change="page = 1" />
          <SearchField v-model="searchTerm" type="search" aria-label="问题名或文件名" placeholder="搜索问题名或文件名" submit-label="搜索" />
        </form>
        <StateBlock v-if="!data.records.length" empty :message="taskId() ? '没有符合条件的问题' : '还没有已完成的任务'" />
        <div v-else class="table-scroll" tabindex="0" role="region" :aria-label="taskId() ? '评审问题列表' : '已完成评审列表'">
          <table class="data-table" v-if="taskId()">
            <thead><tr><th>问题</th><th>类别</th><th>严重程度</th><th>状态</th><th>证据</th></tr></thead>
            <tbody><tr v-for="item in data.records" :key="item.issueId" class="linked-table-row">
              <td><button type="button" class="table-primary issue-row-button row-link" @click="inspect(item.issueId, $event)">{{ item.title }}</button><code class="table-sub">{{ item.filePath }}:{{ item.startLine }} · {{ languageLabel(fileIndex.get(item.filePath)) }}</code><span v-if="item.sourceAgents?.includes('ProjectAnalysisAgent')" class="table-sub">项目级 · 跨文件</span></td>
              <td>{{ categories[item.category] || item.category }}</td><td><Pill :value="item.severity" :label="severities[item.severity]" /></td><td>{{ issueStatus[item.status] || item.status }}</td>
              <td><Pill v-if="needsReview(item)" value="WARNING" label="待人工确认" /><span v-else class="muted">已核验</span></td>
            </tr></tbody>
          </table>
          <table class="data-table" v-else>
            <thead><tr><th>任务</th><th>问题数</th><th>操作</th><th><span class="sr-only">查看详情</span></th></tr></thead>
            <tbody><tr v-for="task in data.records" :key="task.taskId" class="linked-table-row"><td>{{ task.projectName || '评审任务' }} #{{ task.taskId }}</td><td>{{ task.issueCount }}</td><td><RouterLink class="table-primary row-link" :to="`/results/${task.taskId}`">查看问题</RouterLink></td><td><ChevronRight class="row-chevron" :size="18" aria-hidden="true" /></td></tr></tbody>
          </table>
        </div>
        <ReviewPagination v-if="data.total > 10" v-model:current-page="page" class="pagination" :page-size="10" :total="data.total" />
      </section>
    </StateBlock>
    <ReviewDialog v-model="drawer" :origin="drawerOrigin" title="问题详情" size="min(100vw, 720px)" @closed="issueId = null">
      <StateBlock :error="issue.error.value" :busy="issue.pending.value && !issue.data.value" :refreshing="issue.pending.value && !!issue.data.value" @retry="issue.refresh">
        <div v-if="issue.data.value" class="issue-detail stack-form">
          <div class="actions"><Pill :value="issue.data.value.severity" :label="severities[issue.data.value.severity]" /><Pill v-if="needsReview(issue.data.value)" value="WARNING" label="待人工确认" /></div>
          <h2>{{ issue.data.value.title }}</h2>
          <code class="path-tag">{{ issue.data.value.filePath }}:{{ issue.data.value.startLine }}–{{ issue.data.value.endLine }} · {{ languageLabel(sourceFile) }}</code>
          <p>{{ issue.data.value.description }}</p>
          <p v-if="issue.data.value.conflictFlag === 1" class="warning-text">不同 Agent 对该问题的判断存在差异。</p>
          <section><h3>证据</h3><pre class="evidence" v-if="issue.data.value.evidence">{{ issue.data.value.evidence }}</pre><p v-else class="muted">该问题未提供代码证据。</p></section>
          <button v-if="sourceFile" class="button button-outline align-start" @click="fileId = sourceFile.fileId"><CodeXml :size="17" /> 定位源码行</button>
          <p v-else-if="submission.error.value" class="warning-text">{{ submission.error.value }} <button class="text-button" @click="submission.refresh">重新加载源码目录</button></p>
          <Transition name="surface-reveal"><div v-if="fileId">
          <StateBlock :error="source.error.value" :busy="source.pending.value && !source.data.value" :refreshing="source.pending.value && !!source.data.value" @retry="source.refresh">
            <div v-if="source.data.value" class="source-view">
              <div ref="codePanel" class="code-scroll" tabindex="0" aria-label="源码">
                <div v-for="(line, index) in lineEntries" :key="index" class="code-line" :data-current="index + 1 === issue.data.value.startLine" :class="{ highlight: index + 1 >= issue.data.value.startLine && index + 1 <= issue.data.value.endLine }"><span>{{ index + 1 }}</span><code>{{ line || ' ' }}</code></div>
              </div>
              <p v-if="source.data.value.contentTruncated" class="muted">仅展示服务端返回的源码预览。</p>
            </div>
          </StateBlock>
          </div></Transition>
          <section><h3>修改建议</h3><p>{{ issue.data.value.suggestion || '暂无修改建议。' }}</p></section>
          <section><h3>评审来源</h3><p>{{ issue.data.value.sources.map(item => agents[item.agentName] || item.agentName).join('、') || '—' }}<span v-if="issue.data.value.confidence != null">　置信度 {{ Math.round(issue.data.value.confidence * 100) }}%</span></p></section>
          <form class="inline-form" @submit.prevent="saveStatus"><GlassSelect v-model="selectedStatus" label="处理状态" show-label :options="statusOptions" :disabled="saving" /><button class="button button-primary" :disabled="saving || selectedStatus === issue.data.value.status"><LoadingLabel :busy="saving" pending-text="正在保存状态…">保存状态</LoadingLabel></button></form>
        </div>
      </StateBlock>
    </ReviewDialog>
  </div>
</template>

<style scoped>
.issue-row-button { background: transparent; border: 0; padding: 0; text-align: start; }
</style>
