<script setup>
import ReviewStartButton from '../components/ReviewStartButton.vue'
import GlassSelect from '../components/GlassSelect.vue'
import ReviewFileDrop from '../components/ReviewFileDrop.vue'
import SubmissionTypePicker from '../components/SubmissionTypePicker.vue'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Braces, Check, FileArchive, FileCode2, FolderCode } from '@lucide/vue'
import { api } from '../api'
import { agents, fileKinds, ignoreReasons, languageLabel, number } from '../labels'
import { useResource } from '../useResource'
import StateBlock from '../components/StateBlock.vue'

const route = useRoute()
const router = useRouter()
const projectId = ref(typeof route.query.projectId === 'string' ? route.query.projectId : '')
const type = ref('snippet')
const fileName = ref('ReviewSample.java')
const code = ref('')
const uploads = ref([])
const submission = ref(null)
const mode = ref('')
const specialists = Object.entries(agents).filter(([name]) => name !== 'ProjectAnalysisAgent')
const selectedAgents = ref(specialists.map(([name]) => name))
const scope = ref('ALL')
const selectedFiles = ref([])
const busy = ref(false)
const removing = ref(false)
const uploadBusy = ref(false)
const uploadError = ref('')
const discarded = new Set()
let uploadVersion = 0
let scopePaths = []
const actionError = ref('')
const { data, pending, error, refresh } = useResource(async () => {
  const [first, config] = await Promise.all([
    api('GET', '/projects', null, { pageSize: 100 }),
    api('GET', '/admin/review-mode'),
  ])
  const projects = first.records.slice()
  for (let current = 2; projects.length < first.total; current++) {
    const next = await api('GET', '/projects', null, { pageSize: 100, current })
    if (!next.records.length) break
    projects.push(...next.records)
  }
  if (!mode.value) mode.value = config.aiModeAvailable ? config.defaultReviewMode : 'RULE'
  if (!projectId.value && projects.length === 1) projectId.value = String(projects[0].id)
  return { projects, config }
})
const scopeOptions = [{ value: 'ALL', label: '全部可评审文件' }, { value: 'FILES', label: '指定文件' }]
const modeOptions = computed(() => [
  { value: 'RULE', label: '规则评审 · PMD / Checkstyle' },
  { value: 'AI', label: `AI 评审 · ${data.value?.config.model}`, disabled: !data.value?.config.aiModeAvailable },
])
const types = [
  { key: 'snippet', label: '代码片段', icon: Braces },
  { key: 'files', label: '代码文件', icon: FileCode2 },
  { key: 'zip', label: 'ZIP 项目', icon: FileArchive },
]
const manifest = computed(() => submission.value?.fileTree || [])
const reviewable = file => file.reviewable ?? file.isJava
const ruleTarget = file => file.language ? file.language === 'java' : file.isJava
const selectable = file => reviewable(file) ||
  (scope.value === 'FILES' && file.ignoreReason === 'GITIGNORE' && ['SOURCE', 'TEST'].includes(file.fileKind))
const scopeFiles = computed(() => manifest.value.filter(file =>
  selectable(file) && (mode.value !== 'RULE' || ruleTarget(file))))
const coveredFiles = computed(() => scope.value === 'ALL' ? scopeFiles.value.length
  : scopeFiles.value.filter(file => selectedFiles.value.includes(file.fileId)).length)
const directories = computed(() => [...new Set(scopeFiles.value.flatMap(file => {
  const parts = file.path.split('/')
  return parts.slice(0, -1).map((_, index) => parts.slice(0, index + 1).join('/'))
}))].sort())
const languageCounts = computed(() => {
  const counts = new Map()
  for (const file of manifest.value.filter(reviewable)) {
    const label = languageLabel(file)
    counts.set(label, (counts.get(label) || 0) + 1)
  }
  return [...counts].map(([label, count]) => label + ' ' + count).join(' · ')
})
const contextualCount = computed(() => manifest.value.filter(file =>
  ['CONFIG', 'BUILD_MANIFEST', 'DOCUMENTATION'].includes(file.fileKind) && !file.ignoreReason).length)
const configCount = computed(() => manifest.value.filter(file =>
  ['CONFIG', 'BUILD_MANIFEST'].includes(file.fileKind) && !file.ignoreReason).length)
function selectDirectory(path, checked) {
  const ids = scopeFiles.value.filter(file => file.path.startsWith(path + '/')).map(file => file.fileId)
  selectedFiles.value = checked ? [...new Set([...selectedFiles.value, ...ids])]
    : selectedFiles.value.filter(id => !ids.includes(id))
}
function directorySelected(path) {
  return scopeFiles.value.filter(file => file.path.startsWith(path + '/'))
    .every(file => selectedFiles.value.includes(file.fileId))
}
const canStart = computed(() => !!projectId.value && (type.value === 'snippet'
  ? !!(fileName.value.trim() && code.value.trim())
  : !!submission.value && coveredFiles.value > 0))
const uploadStatus = computed(() => uploadBusy.value
  ? uploads.value.length ? '正在上传并识别文件…' : '正在移除上传内容…'
  : submission.value && type.value !== 'snippet' ? '上传成功' : uploads.value.length && !projectId.value ? '选择所属项目后自动上传' : '')

watch(type, () => { uploads.value = [] })
watch(mode, () => {
  selectedFiles.value = selectedFiles.value.filter(id => scopeFiles.value.some(file => file.fileId === id))
})
watch([fileName, code], () => {
  if (type.value === 'snippet') submission.value = null
  actionError.value = ''
})
watch([projectId, type, uploads], ([project, source], [previousProject, previousSource]) => {
  uploadVersion++
  if (project !== previousProject || source !== previousSource) {
    scope.value = 'ALL'
    scopePaths = []
  } else if (submission.value) {
    scopePaths = manifest.value.filter(file => selectedFiles.value.includes(file.fileId)).map(file => file.path)
  }
  if (submission.value && previousSource !== 'snippet') discarded.add(submission.value.submissionId)
  submission.value = null
  selectedFiles.value = []
  actionError.value = ''
  uploadError.value = ''
  syncUploads()
})

async function syncUploads() {
  if (uploadBusy.value) return
  let version = uploadVersion
  if (!discarded.size && (type.value === 'snippet' || !projectId.value || !uploads.value.length)) return
  uploadBusy.value = true
  uploadError.value = ''
  try {
    do {
      version = uploadVersion
      for (const id of discarded) {
        await api('DELETE', '/submissions/' + id)
        discarded.delete(id)
      }
      if (version !== uploadVersion) continue
      if (type.value === 'snippet' || !projectId.value || !uploads.value.length) break

      const form = new FormData()
      form.append('projectId', projectId.value)
      uploads.value.forEach(file => form.append(type.value === 'zip' ? 'file' : 'files',
        file, file.webkitRelativePath || file.name))
      const result = await api('POST', '/submissions/' + type.value, form)
      if (version === uploadVersion) {
        submission.value = result
        selectedFiles.value = scopeFiles.value.filter(file => scopePaths.includes(file.path)).map(file => file.fileId)
      } else {
        discarded.add(result.submissionId)
      }
    } while (version !== uploadVersion || discarded.size)
  } catch (failure) {
    if (version === uploadVersion) uploadError.value = failure.message
  } finally {
    uploadBusy.value = false
    if (version !== uploadVersion) syncUploads()
  }
}

async function run() {
  if (busy.value || removing.value || uploadBusy.value || uploadError.value || !canStart.value) return
  busy.value = true
  actionError.value = ''
  try {
    if (type.value === 'snippet' && !submission.value) {
      submission.value = await api('POST', '/submissions/snippet', {
        projectId: Number(projectId.value), fileName: fileName.value.trim(), code: code.value,
      })
    }
    if (!coveredFiles.value) throw new Error('当前模式和范围内没有可评审文件。')
    const task = await api('POST', '/review-tasks', {
      projectId: Number(projectId.value), submissionId: submission.value.submissionId, reviewMode: mode.value,
      enabledAgents: selectedAgents.value, scopeType: type.value === 'snippet' ? 'SNIPPET' : scope.value,
      scopeFileIds: scope.value === 'FILES' ? selectedFiles.value : [],
    })
    await router.push('/tasks/' + task.taskId)
  } catch (failure) { actionError.value = failure.message }
  finally { busy.value = false }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading"><div><h1>发起评审</h1><p>提交多语言源码或 ZIP 项目，选择评审范围和维度。</p></div></header>
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" :empty="data?.projects.length === 0" message="先创建一个项目来存放评审记录" @retry="refresh">
      <template #empty><RouterLink class="button button-primary" to="/projects">前往项目管理</RouterLink></template>
      <form v-if="data" class="review-grid" @submit.prevent="run">
        <fieldset class="panel form-panel" :disabled="busy">
          <legend class="sr-only">代码来源</legend>
          <div class="panel-heading"><div><h2>代码来源</h2></div><FolderCode class="heading-icon" :size="25" /></div>
          <div class="stack-form">
            <GlassSelect v-model="projectId" label="所属项目" show-label required :disabled="removing" placeholder="选择项目"
              :options="data.projects.map(project => ({ value: String(project.id), label: project.name }))" />
            <SubmissionTypePicker v-model="type" :options="types" :disabled="removing" />
            <Transition name="surface-reveal" mode="out-in">
            <div v-if="type === 'snippet'" key="snippet" class="stack-form">
              <label>文件名<input v-model="fileName" required maxlength="255" placeholder="Example.java"></label>
              <label>源代码<textarea v-model="code" class="code-input" required rows="13" maxlength="262144" spellcheck="false" placeholder="粘贴源代码"></textarea></label>
            </div>
            <ReviewFileDrop v-else :key="type" v-model="uploads" :archive="type === 'zip'" :disabled="busy" :status="uploadStatus"
              @removing="removing = $event" />
            </Transition>
            <div v-if="uploadError" class="inline-note">
              <span class="error-text" role="alert">{{ uploadError }}</span>
              <button type="button" class="text-button" @click="syncUploads">重试</button>
            </div>
            <div v-if="submission">
              <p class="inline-note"><Check :size="16" /> {{ number(submission.fileCount) }} 个文件 · {{ number(submission.reviewableFileCount ?? submission.javaFileCount) }} 个可评审 · {{ configCount }} 个配置或构建文件 · {{ manifest.filter(file => !reviewable(file)).length - contextualCount }} 个排除</p>
              <p v-if="languageCounts" class="muted">{{ languageCounts }}</p>
              <details v-if="manifest.length">
                <summary>查看文件清单</summary>
                <ul class="file-choices" style="list-style: none">
                  <li v-for="file in manifest" :key="file.fileId"><code>{{ file.path }}</code>
                    <span class="table-sub">{{ languageLabel(file) }} · {{ fileKinds[file.fileKind] || '源代码' }}
                      {{ file.ignoreReason ? ' · ' + (ignoreReasons[file.ignoreReason] || file.ignoreReason) : mode === 'RULE' && reviewable(file) && !ruleTarget(file) ? ' · 未配置规则' : '' }}</span>
                  </li>
                </ul>
              </details>
            </div>
            <template v-if="type !== 'snippet' && manifest.some(file => reviewable(file) || file.ignoreReason === 'GITIGNORE')">
              <GlassSelect v-model="scope" label="评审范围" show-label :options="scopeOptions" />
              <Transition name="surface-reveal">
                <div v-if="scope === 'FILES'" class="file-choices">
                  <label v-for="path in directories" :key="path" class="check-line"><input type="checkbox" :checked="directorySelected(path)" @change="selectDirectory(path, $event.target.checked)"><span>{{ path }}/ 下的文件</span></label>
                  <label v-for="file in scopeFiles" :key="file.fileId" class="check-line"><input v-model="selectedFiles" type="checkbox" :value="file.fileId"><span>{{ file.path }} · {{ languageLabel(file) }}{{ file.ignoreReason === 'GITIGNORE' ? ' · 显式纳入' : '' }}</span></label>
                </div>
              </Transition>
            </template>
          </div>
        </fieldset>
        <fieldset class="panel form-panel review-options" :disabled="!!busy">
          <legend class="sr-only">评审配置</legend>
          <div class="panel-heading"><div><h2>评审配置</h2></div></div>
          <div class="stack-form">
            <GlassSelect v-model="mode" label="评审模式" show-label required :options="modeOptions" />
            <p v-if="mode === 'AI'" class="inline-note">AI 模式会将本次选定的源代码发送至 {{ data.config.provider }} 服务。</p>
            <p v-if="mode === 'RULE'" class="muted">PMD / Checkstyle 只覆盖 Java。其他语言请选择 AI 评审。</p>
            <p v-if="submission" :class="coveredFiles ? 'muted' : 'warning-text'">本次范围覆盖 {{ coveredFiles }} 个源文件。</p>
            <p v-if="!data.config.aiModeAvailable" class="muted">{{ data.config.aiModeUnavailableReason || '当前仅支持规则评审。' }}</p>
            <div class="agent-options" aria-label="评审维度"><strong>评审维度</strong><label v-for="[name, label] in specialists" :key="name" class="check-line"><input v-model="selectedAgents" type="checkbox" :value="name"><span>{{ label }}</span></label></div>
            <p v-if="actionError" class="error-text" role="alert">{{ actionError }}</p>
            <ReviewStartButton :busy="busy" :disabled="busy || removing || uploadBusy || !!uploadError || !canStart || !mode || !selectedAgents.length || (submission && !coveredFiles)" />
          </div>
        </fieldset>
      </form>
    </StateBlock>
  </div>
</template>
