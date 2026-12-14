<script setup>
import AiThinkingLoader from '../components/AiThinkingLoader.vue'
import BouncingLoader from '../components/BouncingLoader.vue'
import LoadingLabel from '../components/LoadingLabel.vue'
import { readableTaskText, taskErrorMessage } from '../friendly-errors'
import GlassSelect from '../components/GlassSelect.vue'
import ReviewPagination from '../components/ReviewPagination.vue'
import { computed, onScopeDispose, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, FileCheck2, ListChecks, Plus, RefreshCw, Square, Terminal } from '@lucide/vue'
import { ElMessage, ElMessageBox } from '../ui-feedback'
import { api } from '../api'
import { agents, agentStatus, dateTime, duration, modes, selectOptions, taskStatus, terminal } from '../labels'
import { useResource } from '../useResource'
import Pill from '../components/Pill.vue'
import StateBlock from '../components/StateBlock.vue'
import TaskTable from '../components/TaskTable.vue'

const statusOptions = selectOptions(taskStatus, '全部状态')
const modeOptions = selectOptions(modes, '全部模式')
const route = useRoute()
const page = ref(1)
const status = ref('')
const mode = ref('')
const progress = ref(null)
const pollError = ref('')
const action = ref('')
const actionTarget = ref('')
const logPage = ref(1)
const showLogs = ref(false)
const logsRequested = ref(false)
const retryAgents = ref([])
const currentId = () => route.params.id
const { data, error, pending, refresh } = useResource(() => currentId()
  ? api('GET', `/review-tasks/${currentId()}`)
  : api('GET', '/review-tasks', null, { status: status.value || undefined, reviewMode: mode.value || undefined, current: page.value, pageSize: 10 }),
[currentId, status, mode, page])
const logs = useResource(() => currentId() && logsRequested.value
  ? api('GET', `/review-tasks/${currentId()}/logs`, null, { current: logPage.value, pageSize: 10 })
  : null, [currentId, logsRequested, logPage])

function toggleLogs() {
  showLogs.value = !showLogs.value
  if (!showLogs.value) return
  if (logsRequested.value) void logs.refresh()
  else logsRequested.value = true
}

const currentStage = computed(() => progress.value?.status || data.value?.status)
const taskError = computed(() => {
  const task = data.value
  if (!task?.errorCode && !task?.errorMessage) return ''
  if (task.errorCode === 'INTERNAL_ERROR' && task.agents?.length && task.agents.every(agent => agent.status === 'SUCCESS')) {
    return '各评审维度已完成，结果汇总失败。请选择重试汇总。'
  }
  return taskErrorMessage(task.errorCode, task.errorMessage)
})
const logLevels = { INFO: '信息', WARN: '提醒', ERROR: '失败', DEBUG: '调试' }

let pollGeneration = 0
let timer
function stopPoll() { clearTimeout(timer); pollGeneration++ }
async function poll(id, generation) {
  if (id !== currentId() || generation !== pollGeneration) return
  try {
    const update = await api('GET', `/review-tasks/${id}/progress`)
    if (id !== currentId() || generation !== pollGeneration) return
    const changed = update.status !== (progress.value?.status ?? data.value?.status)
    progress.value = update
    pollError.value = ''
    if (changed || terminal.has(update.status)) {
      await refresh()
      if (showLogs.value) await logs.refresh()
    }
    if (terminal.has(update.status)) return
  } catch (failure) {
    if (id !== currentId() || generation !== pollGeneration) return
    pollError.value = failure.message
  }
  if (id === currentId() && generation === pollGeneration) timer = setTimeout(() => poll(id, generation), 1500)
}
function startPoll(id) {
  stopPoll()
  timer = setTimeout(() => poll(id, pollGeneration), 1200)
}
watch(currentId, () => {
  stopPoll()
  progress.value = null
  retryAgents.value = []
  pollError.value = ''
  logPage.value = 1
  showLogs.value = false
  logsRequested.value = false
  page.value = 1
})
watch(data, task => {
  if (currentId() && task?.taskId && !terminal.has(task.status)) startPoll(currentId())
})
onScopeDispose(stopPoll)

async function changeTask(operation, agentNames = retryAgents.value, aggregateOnly = false, target = '', origin) {
  if (action.value) return
  if (operation === 'cancel') {
    try { await ElMessageBox.confirm('停止当前评审并保留任务记录？', '取消评审', { type: 'warning', origin, confirmButtonText: '取消评审', cancelButtonText: '继续评审' }) }
    catch { return }
  }
  const id = currentId()
  action.value = operation
  actionTarget.value = target
  try {
    await api('POST', `/review-tasks/${id}/${operation}`, operation === 'retry' ? { agentNames, aggregateOnly } : undefined)
    if (id !== currentId()) return
    stopPoll()
    progress.value = null
    retryAgents.value = []
    await refresh()
    if (showLogs.value) await logs.refresh()
    ElMessage.success(operation === 'cancel' ? '任务已取消' : '任务已重新排队')
  } catch (failure) { ElMessage.error(failure.message) }
  finally { action.value = ''; actionTarget.value = '' }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading">
      <div><RouterLink v-if="currentId()" to="/tasks" class="back-link"><ArrowLeft :size="15" /> 返回任务中心</RouterLink>
        <h1>{{ currentId() ? `评审任务 #${currentId()}` : '任务中心' }}</h1><p>{{ currentId() ? '查看执行进度、覆盖情况和任务日志。' : '跟踪近期待处理、运行中和已完成的评审。' }}</p></div>
      <RouterLink v-if="!currentId()" class="button button-primary" to="/review"><Plus :size="17" /> 发起评审</RouterLink>
    </header>
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" @retry="refresh">
      <section v-if="!currentId() && data" class="panel table-panel">
        <div class="toolbar">
          <GlassSelect v-model="status" label="任务状态" :options="statusOptions" @change="page = 1" />
          <GlassSelect v-model="mode" label="评审模式" :options="modeOptions" @change="page = 1" />
        </div>
        <TaskTable v-if="data.records.length" :tasks="data.records" />
        <StateBlock v-else empty message="没有符合条件的评审任务" />
        <ReviewPagination v-if="data.total > 10" v-model:current-page="page" class="pagination" :page-size="10" :total="data.total" />
      </section>
      <template v-else-if="data?.taskId">
        <section class="panel detail-panel">
          <div class="panel-heading">
            <div><h2>执行进度</h2><p>{{ modes[data.reviewMode] }} · {{ dateTime(data.createdAt) }}</p></div>
            <Pill :value="progress?.status || data.status" :label="taskStatus[progress?.status || data.status]" />
          </div>
          <div class="detail-body">
            <AiThinkingLoader v-if="data.reviewMode === 'AI' && currentStage === 'REVIEWING'" />
            <div v-else-if="!terminal.has(currentStage)" class="task-loading" role="status">
              <BouncingLoader compact />{{ taskStatus[currentStage] || '正在准备评审' }}
            </div>
            <progress v-if="!terminal.has(currentStage)" class="review-progress" aria-label="评审进度" :value="progress?.progressPercent ?? 0" max="100" />
            <dl class="facts"><div><dt>评审文件</dt><dd>{{ data.totalFiles ?? '—' }}</dd></div><div><dt>问题</dt><dd>{{ data.issueCount ?? '—' }}</dd></div><div><dt>耗时</dt><dd>{{ duration(data.durationMs) }}</dd></div></dl>
            <p v-if="taskError" class="error-text" role="alert">{{ taskError }}</p>
            <p v-if="data.coverageNote" class="warning-text">{{ readableTaskText(data.coverageNote, '部分评审维度未完成，请查看下方的原因。') }}</p>
            <p v-if="pollError" class="warning-text">进度刷新失败，正在重试。{{ pollError }}</p>
            <div class="actions">
              <RouterLink v-if="data.status === 'COMPLETED'" :to="`/results/${data.taskId}`" class="button button-primary"><ListChecks :size="16" /> 查看问题</RouterLink>
              <RouterLink v-if="data.status === 'COMPLETED'" :to="`/reports/${data.taskId}`" class="button button-outline"><FileCheck2 :size="16" /> 查看报告</RouterLink>
              <button v-if="['PENDING', 'PREPROCESSING', 'REVIEWING'].includes(data.status)" class="button button-outline" :disabled="!!action" @click="changeTask('cancel', undefined, false, '', $event.currentTarget.getBoundingClientRect())"><LoadingLabel :busy="action === 'cancel'" pending-text="正在取消评审…"><Square :size="15" /> 取消评审</LoadingLabel></button>
              <button v-if="data.status === 'FAILED' && data.agents.length && data.agents.every(agent => agent.status === 'SUCCESS')" class="button button-outline" :disabled="!!action" @click="changeTask('retry', [], true, 'summary')"><LoadingLabel :busy="actionTarget === 'summary'" pending-text="正在重新排队…">重试汇总</LoadingLabel></button>
              <button v-if="['FAILED', 'CANCELLED'].includes(data.status) || (data.status === 'COMPLETED' && data.agents.some(agent => agent.status === 'FAILED'))" class="button button-outline" :disabled="!!action" @click="changeTask('retry')"><LoadingLabel :busy="action === 'retry' && !actionTarget" pending-text="正在重新排队…"><RefreshCw :size="15" /> {{ retryAgents.length ? '重试选定维度' : '重试整个任务' }}</LoadingLabel></button>
            </div>
          </div>
        </section>
        <section class="panel table-panel">
          <div class="panel-heading"><h2>评审维度</h2></div>
          <div class="table-scroll" tabindex="0" role="region" aria-label="评审维度列表"><table class="data-table">
            <thead><tr><th>维度</th><th>检测器</th><th>状态</th><th>耗时</th><th>备注</th></tr></thead>
            <tbody><tr v-for="agent in progress?.agents || data.agents" :key="agent.agentName">
              <td class="strong-cell">{{ agents[agent.agentName] || agent.agentName }}</td><td>{{ agent.detectorType }}</td>
              <td><Pill :value="agent.status" :label="agentStatus[agent.status]" /></td><td>{{ duration(agent.durationMs) }}</td>
              <td>
                <label v-if="agent.status === 'FAILED' && terminal.has(data.status)" class="check-line"><input v-model="retryAgents" type="checkbox" :value="agent.agentName"> 仅重试此维度</label>
                <span v-if="agent.errorMessage || agent.errorCode" class="table-sub">{{ taskErrorMessage(agent.errorCode, agent.errorMessage) }}</span>
                <button v-if="agent.status === 'FAILED' && terminal.has(data.status)" type="button" class="text-button" :disabled="!!action" @click="changeTask('retry', [agent.agentName], false, agent.agentName)"><LoadingLabel :busy="actionTarget === agent.agentName" pending-text="正在重新排队…">重试此维度</LoadingLabel></button>
              </td>
            </tr></tbody>
          </table></div>
        </section>
        <section class="panel table-panel">
          <header class="panel-heading"><h2 id="task-log-title">执行日志</h2><button class="button button-outline" type="button" :aria-expanded="showLogs" aria-controls="task-log-content" @click="toggleLogs"><Terminal :size="16" /> {{ showLogs ? '收起日志' : '展开日志' }}</button></header>
          <div id="task-log-content" class="task-log-collapse" role="region" aria-labelledby="task-log-title"
            :class="{ 'is-open': showLogs }" :inert="!showLogs">
            <div class="task-log-inner">
          <StateBlock v-if="logsRequested" :error="logs.error.value" :busy="logs.pending.value && !logs.data.value" :refreshing="logs.pending.value && !!logs.data.value" :empty="logs.data.value?.records.length === 0" message="暂无执行日志" @retry="logs.refresh">
            <template v-if="logs.data.value">
              <ul class="log-list"><li v-for="(entry, index) in logs.data.value.records" :key="index"><time>{{ dateTime(entry.createdAt) }}</time><span>{{ logLevels[entry.level] || '记录' }}</span><span>{{ readableTaskText(entry.message, '这条记录暂无可显示的说明。') }}</span></li></ul>
              <ReviewPagination v-if="logs.data.value.total > 10" v-model:current-page="logPage" class="pagination" :page-size="10" :total="logs.data.value.total" />
            </template>
          </StateBlock>
            </div>
          </div>
        </section>
      </template>
    </StateBlock>
  </div>
</template>

<style scoped>
.task-log-collapse {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  visibility: hidden;
  transition: grid-template-rows .28s ease, opacity .22s ease, visibility 0s linear .28s;
}
.task-log-collapse.is-open { grid-template-rows: 1fr; opacity: 1; visibility: visible; transition-delay: 0s; }
.task-log-inner { min-height: 0; min-width: 0; overflow: hidden; }
@media (prefers-reduced-motion: reduce) { .task-log-collapse { transition: none; } }
</style>
