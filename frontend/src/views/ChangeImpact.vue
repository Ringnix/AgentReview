<script setup>
import { ref, shallowRef } from 'vue'
import { api } from '../api'

const repositoryName = ref('')
const imported = shallowRef(null)
const base = ref('')
const target = ref('')
const result = shallowRef(null)
const busy = ref(false)
const error = ref('')
const selected = ref(-1)
const diff = shallowRef(null)
const diffError = ref('')
const diffBusy = ref(false)
let fileRequest = 0

function clearComparison() {
  fileRequest++
  result.value = null
  selected.value = -1
  diff.value = null
  diffError.value = ''
  diffBusy.value = false
}

async function importRepository() {
  busy.value = true
  error.value = ''
  imported.value = null
  clearComparison()
  try {
    imported.value = await api('POST', '/change-impact/import', { repository: repositoryName.value.trim() })
    target.value = imported.value.commits[0]?.id ?? ''
    base.value = imported.value.commits[1]?.id ?? target.value
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function compare() {
  const input = { repository: imported.value.repository, base: base.value, target: target.value }
  busy.value = true
  error.value = ''
  clearComparison()
  try {
    result.value = await api('POST', '/change-impact/compare', input)
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function inspectFile(index) {
  const request = ++fileRequest
  selected.value = index
  diff.value = null
  diffError.value = ''
  diffBusy.value = true
  try {
    const snapshot = result.value
    const details = await api('POST', '/change-impact/lines', {
      repository: imported.value.repository,
      base: snapshot.base_commit,
      target: snapshot.target_commit,
      index,
    })
    if (request === fileRequest) diff.value = details
  } catch (failure) {
    if (request === fileRequest) diffError.value = failure.message
  } finally {
    if (request === fileRequest) diffBusy.value = false
  }
}

const commitLabel = commit => `${commit.id.slice(0, 8)} · ${commit.subject || '无提交说明'} · ${commit.date.slice(0, 10)}`
const fileLabel = file => file.old_path && file.new_path && file.old_path !== file.new_path
  ? `${file.old_path} → ${file.new_path}`
  : file.new_path || file.old_path
const statusLabel = status => ({ A: '新增', D: '删除', M: '修改', R: '重命名', C: '复制', T: '类型变化' }[status[0]] || status)
</script>

<template>
  <div class="page-flow">
    <header class="page-heading"><div><h1>变更影响</h1><p>比较两个 Git 提交，核对行级变更和反向依赖路径。</p></div></header>
    <section class="panel impact-panel">
      <form class="impact-form" @submit.prevent="importRepository">
        <label>仓库目录名
          <input v-model="repositoryName" required maxlength="160" placeholder="例如 AgentReview" :disabled="busy">
        </label>
        <button class="button button-primary" type="submit" :disabled="busy || !repositoryName.trim()">导入仓库</button>
      </form>
      <p class="muted">填写服务端已配置仓库目录下的直接子目录名称。</p>
      <form v-if="imported" class="impact-form" @submit.prevent="compare">
        <label>基准提交
          <select v-model="base" :disabled="busy" @change="clearComparison">
            <option v-for="commit in imported.commits" :key="commit.id" :value="commit.id">{{ commitLabel(commit) }}</option>
          </select>
        </label>
        <label>目标提交
          <select v-model="target" :disabled="busy" @change="clearComparison">
            <option v-for="commit in imported.commits" :key="commit.id" :value="commit.id">{{ commitLabel(commit) }}</option>
          </select>
        </label>
        <button class="button button-primary" type="submit" :disabled="busy || !base || !target || base === target">分析变更</button>
      </form>
      <p v-if="busy" role="status">正在读取 Git 提交或分析变更…</p>
      <p v-if="error" class="error-text" role="alert">{{ error }}</p>
    </section>
    <template v-if="result">
      <section class="panel impact-panel">
        <h2>变更文件 <span class="muted">（{{ result.changes.length }}）</span></h2>
        <p v-if="!result.changes.length">两个提交的文件内容一致。</p>
        <ul v-else class="impact-list">
          <li v-for="(file, index) in result.changes" :key="index">
            <button class="text-button impact-file" type="button" :aria-expanded="selected === index" @click="inspectFile(index)">
              <span>{{ statusLabel(file.status) }}</span> <code>{{ fileLabel(file) }}</code>
            </button>
          </li>
        </ul>
        <div v-if="selected >= 0" class="impact-diff">
          <h3>{{ fileLabel(result.changes[selected]) }}</h3>
          <p v-if="diffBusy" role="status">正在读取行级差异…</p>
          <p v-if="diffError" role="alert" class="error-text">{{ diffError }}</p>
          <template v-if="diff">
            <p v-if="diff.reason">{{ diff.reason }}</p>
            <div v-if="diff.lines.length" class="table-scroll">
              <table class="data-table diff-table">
                <thead><tr><th scope="col">原行</th><th scope="col">新行</th><th scope="col">变更内容</th></tr></thead>
                <tbody>
                  <tr v-for="(line, index) in diff.lines" :key="index" :class="line.old_line === null ? 'diff-added' : 'diff-deleted'">
                    <td>{{ line.old_line }}</td><td>{{ line.new_line }}</td>
                    <td><code>{{ line.old_line === null ? '+' : '−' }} {{ line.text }}</code></td>
                  </tr>
                </tbody>
              </table>
            </div>
            <p v-if="diff.truncated">仅展示前 600 行变更。</p>
          </template>
        </div>
      </section>
      <section v-for="side in result.impact" :key="side.revision" class="panel impact-panel">
        <h2>{{ side.revision === 'base' ? '基准版本' : '目标版本' }}影响路径</h2>
        <p class="muted">已索引 {{ side.indexed_files }} 个文件，跳过 {{ side.skipped_supported_files }} 个受支持文件。路径从变更文件指向依赖它的文件，行号位于导入方。</p>
        <details v-if="side.unindexed_changes.length">
          <summary>{{ side.unindexed_changes.length }} 个变更未进入本侧索引</summary>
          <ul><li v-for="path in side.unindexed_changes" :key="path"><code>{{ path }}</code></li></ul>
        </details>
        <p v-if="!side.candidates.length">当前索引内未找到反向依赖候选。</p>
        <ul v-else class="impact-list">
          <li v-for="candidate in side.candidates" :key="candidate.path" class="impact-path">
            <code>{{ candidate.dependency_path[0] }}</code>
            <span v-for="(path, step) in candidate.dependency_path.slice(1)" :key="path">
              → <code>{{ path }}:{{ candidate.import_lines[step] }}</code>
            </span>
          </li>
        </ul>
      </section>
    </template>
  </div>
</template>

<style scoped>
.impact-panel { display: grid; gap: 12px; padding: 20px; min-width: 0; }
.impact-form { display: flex; flex-wrap: wrap; align-items: end; gap: 12px; }
.impact-form label { display: grid; gap: 5px; flex: 1 1 225px; min-width: 0; font-weight: 650; }
.impact-form :is(input, select) { width: 100%; }
.impact-list { display: grid; gap: 6px; margin: 0; padding-left: 20px; }
.impact-file { max-width: 100%; text-align: left; overflow-wrap: anywhere; }
.impact-file[aria-expanded="true"] { text-decoration: underline; }
.impact-diff { display: grid; gap: 8px; min-width: 0; overflow-wrap: anywhere; }
.impact-path { overflow-wrap: anywhere; }
.diff-table th:nth-child(-n + 2), .diff-table td:nth-child(-n + 2) { width: 65px; text-align: right; }
.diff-table code { white-space: pre; }
.diff-added { background: var(--success-soft); }
.diff-deleted { background: var(--critical-soft); }
</style>
