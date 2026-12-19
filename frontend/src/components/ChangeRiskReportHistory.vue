<script setup>
import { onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { api } from '../api'
import { changeRisks as risks } from '../labels'
import ChangeRiskExportButton from './ChangeRiskExportButton.vue'
import ChangeRiskReportComparison from './ChangeRiskReportComparison.vue'
import ChangeRiskReportDetails from './ChangeRiskReportDetails.vue'

const props = defineProps({ revision: { type: Number, required: true } })
const filters = reactive({ repository: '', base: '', target: '' })
const applied = shallowRef({})
const entries = shallowRef([])
const page = ref(1)
const hasMore = ref(false)
const loading = ref(false)
const error = ref('')
const openId = ref('')
const detail = shallowRef(null)
const detailBusy = ref(false)
const detailError = ref('')
const selection = shallowRef([])
const comparison = shallowRef(null)
const comparisonBusy = ref(false)
const comparisonError = ref('')
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'medium' })
const statusLabels = { RUNNING: '生成中', FAILED: '生成失败', DONE: '已完成' }
let listRequest = 0
let detailRequest = 0
let comparisonRequest = 0

function selected(id) {
  return selection.value.some(entry => entry.id === id)
}

function canSelect(entry) {
  return selected(entry.id) || (entry.status === 'DONE' && selection.value.length < 2
    && (!selection.value.length || selection.value[0].repository === entry.repository))
}

function updateSelection(entries) {
  selection.value = entries
  comparisonRequest++
  comparison.value = null
  comparisonError.value = ''
  comparisonBusy.value = false
}

function toggle(entry) {
  if (selected(entry.id)) {
    updateSelection(selection.value.filter(item => item.id !== entry.id))
  } else if (canSelect(entry)) {
    updateSelection([...selection.value, entry])
  }
}

async function compareSelection() {
  const [baseline, other] = selection.value
  if (!other || comparisonBusy.value) return
  const request = ++comparisonRequest
  comparisonBusy.value = true
  comparisonError.value = ''
  comparison.value = null
  try {
    const result = await api('POST', '/change-impact/reports/compare', {
      baselineId: baseline.id, comparisonId: other.id,
    })
    if (request === comparisonRequest) comparison.value = result
  } catch (failure) {
    if (request === comparisonRequest) comparisonError.value = failure.message
  } finally {
    if (request === comparisonRequest) comparisonBusy.value = false
  }
}

async function load(nextPage) {
  const request = ++listRequest
  loading.value = true
  error.value = ''
  try {
    const response = await api('GET', '/change-impact/reports', undefined, { ...applied.value, page: nextPage })
    if (request !== listRequest) return
    entries.value = response.items
    page.value = nextPage
    hasMore.value = response.hasMore
  } catch (failure) {
    if (request === listRequest) error.value = failure.message
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function search() {
  closeDetail()
  applied.value = Object.fromEntries(
    Object.entries(filters).map(([key, value]) => [key, value.trim()]).filter(([, value]) => value),
  )
  load(1)
}

function changePage(nextPage) {
  closeDetail()
  load(nextPage)
}

function closeDetail() {
  detailRequest++
  openId.value = ''
  detail.value = null
  detailError.value = ''
  detailBusy.value = false
}

async function show(id) {
  const request = ++detailRequest
  openId.value = id
  detail.value = null
  detailError.value = ''
  detailBusy.value = true
  try {
    const response = await api('GET', `/change-impact/reports/${id}`)
    if (request === detailRequest) detail.value = response
  } catch (failure) {
    if (request === detailRequest) detailError.value = failure.message
  } finally {
    if (request === detailRequest) detailBusy.value = false
  }
}

onMounted(() => load(1))
watch(() => props.revision, () => load(page.value))
</script>

<template>
  <section id="change-report-history" class="panel history-panel" aria-labelledby="change-report-history-title">
    <h2 id="change-report-history-title">变更风险报告历史</h2>
    <form class="history-filters" @submit.prevent="search">
      <label>历史仓库
        <input v-model="filters.repository" maxlength="160" placeholder="仓库目录名">
      </label>
      <label>历史基准提交
        <input v-model.trim="filters.base" maxlength="64" pattern="[0-9a-fA-F]{4,64}" placeholder="提交哈希或前缀">
      </label>
      <label>历史目标提交
        <input v-model.trim="filters.target" maxlength="64" pattern="[0-9a-fA-F]{4,64}" placeholder="提交哈希或前缀">
      </label>
      <button class="button button-primary" type="submit" :disabled="loading">查询历史</button>
    </form>
    <p v-if="loading" role="status">正在查询历史报告…</p>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
    <p v-else-if="!loading && !entries.length">没有符合条件的历史报告。</p>
    <div v-if="entries.length" class="table-scroll">
      <table class="data-table history-table">
        <thead><tr><th scope="col">选择</th><th scope="col">仓库</th><th scope="col">基准版本</th><th scope="col">目标版本</th><th scope="col">创建时间</th><th scope="col">状态 / 风险</th><th scope="col">报告</th></tr></thead>
        <tbody>
          <tr v-for="entry in entries" :key="entry.id">
            <td>
              <input type="checkbox" :checked="selected(entry.id)" :disabled="!canSelect(entry)"
                :aria-label="`选择报告 ${entry.repository} ${entry.target.slice(0, 12)} ${dateFormat.format(new Date(entry.createdAt))}`"
                @change="toggle(entry)">
            </td>
            <td>{{ entry.repository }}</td>
            <td><code :title="entry.base">{{ entry.base.slice(0, 12) }}</code></td>
            <td><code :title="entry.target">{{ entry.target.slice(0, 12) }}</code></td>
            <td><time :datetime="entry.createdAt">{{ dateFormat.format(new Date(entry.createdAt)) }}</time></td>
            <td>{{ entry.risk ? risks[entry.risk] : statusLabels[entry.status] }}</td>
            <td>
              <button class="text-button" type="button" :aria-expanded="openId === entry.id"
                @click="openId === entry.id ? closeDetail() : show(entry.id)">
                {{ openId === entry.id ? '收起报告' : '查看报告' }}
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <nav v-if="page > 1 || hasMore" class="history-pages" aria-label="变更报告分页">
      <button class="text-button" type="button" :disabled="page <= 1 || loading" @click="changePage(page - 1)">上一页</button>
      <span>第 {{ page }} 页</span>
      <button class="text-button" type="button" :disabled="!hasMore || loading" @click="changePage(page + 1)">下一页</button>
    </nav>
    <div v-if="entries.length || selection.length" class="history-selection">
      <p class="muted">依次勾选同一仓库的两份已完成报告。第一份为基准，第二份为对比。</p>
      <ul v-if="selection.length">
        <li v-for="(entry, index) in selection" :key="entry.id">
          {{ index === 0 ? '基准报告' : '对比报告' }} · {{ entry.repository }} ·
          <code :title="entry.base">{{ entry.base.slice(0, 12) }}</code> →
          <code :title="entry.target">{{ entry.target.slice(0, 12) }}</code> ·
          <time :datetime="entry.createdAt">{{ dateFormat.format(new Date(entry.createdAt)) }}</time>
        </li>
      </ul>
      <div v-if="selection.length" class="history-pages">
        <button class="button button-primary" type="button" :disabled="selection.length !== 2 || comparisonBusy"
          @click="compareSelection">对比报告</button>
        <button v-if="selection.length === 2" class="text-button" type="button"
          @click="updateSelection([...selection].reverse())">交换顺序</button>
        <button class="text-button" type="button" @click="updateSelection([])">清除选择</button>
      </div>
      <p v-if="comparisonBusy" role="status">正在对比报告…</p>
      <p v-if="comparisonError" class="error-text" role="alert">{{ comparisonError }}</p>
    </div>
    <ChangeRiskReportComparison v-if="comparison" :result="comparison" />
    <div v-if="openId" class="history-detail" aria-live="polite">
      <p v-if="detailBusy" role="status">正在读取报告…</p>
      <p v-if="detailError" class="error-text" role="alert">{{ detailError }}</p>
      <template v-if="detail">
        <div class="history-detail-heading">
          <h3>{{ detail.repository }} · 历史报告</h3>
          <ChangeRiskExportButton v-if="detail.report && detail.status === 'DONE'" :key="detail.id" :report-id="detail.id" />
        </div>
        <p class="history-versions">基准 <code>{{ detail.base }}</code> → 目标 <code>{{ detail.target }}</code></p>
        <ChangeRiskReportDetails v-if="detail.report" :report="detail.report" />
        <p v-else>{{ detail.message || statusLabels[detail.status] }}</p>
        <button v-if="detail.status === 'RUNNING'" class="text-button" type="button"
          @click="show(openId); load(page)">刷新报告状态</button>
      </template>
    </div>
  </section>
</template>

<style scoped>
.history-panel { display: grid; gap: 12px; padding: 20px; min-width: 0; scroll-margin-top: 84px; }
.history-filters, .history-pages { display: flex; flex-wrap: wrap; align-items: end; gap: 12px; }
.history-filters label { display: grid; gap: 5px; flex: 1 1 150px; min-width: 0; font-weight: 650; }
.history-filters input { width: 100%; }
.history-table :is(code, time, button) { white-space: nowrap; }
.history-table input[type="checkbox"] { width: 16px; height: 16px; accent-color: var(--accent); }
.history-selection { display: grid; gap: 8px; min-width: 0; }
.history-selection ul { margin: 0; padding-left: 20px; overflow-wrap: anywhere; }
.history-detail { display: grid; gap: 12px; border-top: 1px solid var(--border); padding-top: 16px; min-width: 0; }
.history-detail-heading { display: flex; align-items: start; justify-content: space-between; flex-wrap: wrap; gap: 8px; }
.history-detail > button { justify-self: start; }
.history-versions { overflow-wrap: anywhere; }
</style>
