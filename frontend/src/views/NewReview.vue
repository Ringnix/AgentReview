<script setup>
import ReviewStartButton from '../components/ReviewStartButton.vue'
import LoadingLabel from '../components/LoadingLabel.vue'
import GlassSelect from '../components/GlassSelect.vue'
import ReviewFileDrop from '../components/ReviewFileDrop.vue'
import SubmissionTypePicker from '../components/SubmissionTypePicker.vue'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Braces, Check, FileArchive, FileCode2, FolderCode, Upload } from '@lucide/vue'
import { api } from '../api'
import { agents, number } from '../labels'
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
const selectedAgents = ref(Object.keys(agents))
const scope = ref('ALL')
const selectedFiles = ref([])
const busy = ref('')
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
const scopeOptions = [{ value: 'ALL', label: '全部 Java 文件' }, { value: 'FILES', label: '指定文件' }]
const modeOptions = computed(() => [
  { value: 'RULE', label: '规则评审 · PMD / Checkstyle' },
  { value: 'AI', label: `AI 评审 · ${data.value?.config.model}`, disabled: !data.value?.config.aiModeAvailable },
])
const types = [
  { key: 'snippet', label: '代码片段', icon: Braces },
  { key: 'files', label: 'Java 文件', icon: FileCode2 },
  { key: 'zip', label: 'ZIP 归档', icon: FileArchive },
]
const javaFiles = computed(() => submission.value?.fileTree.filter(file => file.isJava) || [])
const canUpload = computed(() => projectId.value && (type.value === 'snippet' ? fileName.value.trim() && code.value.trim() : uploads.value.length))
watch(type, () => { uploads.value = [] })
watch([projectId, type, fileName, code, uploads], () => {
  submission.value = null
  selectedFiles.value = []
  scope.value = 'ALL'
  actionError.value = ''
})

async function upload() {
  if (type.value === 'snippet') {
    return api('POST', '/submissions/snippet', { projectId: Number(projectId.value), fileName: fileName.value.trim(), code: code.value })
  }
  const form = new FormData()
  form.append('projectId', projectId.value)
  uploads.value.forEach(file => form.append(type.value === 'zip' ? 'file' : 'files', file))
  return api('POST', `/submissions/${type.value}`, form)
}

async function run(start) {
  if (busy.value) return
  busy.value = start ? 'start' : 'upload'
  actionError.value = ''
  try {
    if (!submission.value) submission.value = await upload()
    if (start) {
      const task = await api('POST', '/review-tasks', {
        projectId: Number(projectId.value), submissionId: submission.value.submissionId, reviewMode: mode.value,
        enabledAgents: selectedAgents.value, scopeType: type.value === 'snippet' ? 'SNIPPET' : scope.value,
        scopeFileIds: selectedFiles.value,
      })
      await router.push(`/tasks/${task.taskId}`)
    }
  } catch (failure) { actionError.value = failure.message }
  finally { busy.value = '' }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading"><div><h1>发起评审</h1><p>提交 Java 源码，选择评审模式和需要检查的维度。</p></div></header>
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" :empty="data?.projects.length === 0" message="先创建一个项目来存放评审记录" @retry="refresh">
      <template #empty><RouterLink class="button button-primary" to="/projects">前往项目管理</RouterLink></template>
      <form v-if="data" class="review-grid" @submit.prevent="run(true)">
        <fieldset class="panel form-panel" :disabled="!!busy">
          <legend class="sr-only">代码来源</legend>
          <div class="panel-heading"><div><h2>代码来源</h2><p>选择项目，再添加需要评审的代码。</p></div><FolderCode class="heading-icon" :size="25" /></div>
          <div class="stack-form">
            <GlassSelect v-model="projectId" label="所属项目" show-label required placeholder="选择项目"
              :options="data.projects.map(project => ({ value: String(project.id), label: project.name }))" />
            <SubmissionTypePicker v-model="type" :options="types" />
            <Transition name="surface-reveal" mode="out-in">
            <div v-if="type === 'snippet'" key="snippet" class="stack-form">
              <label>文件名<input v-model="fileName" required maxlength="255" placeholder="Example.java"></label>
              <label>Java 源码<textarea v-model="code" class="code-input" required rows="13" maxlength="262144" spellcheck="false" placeholder="粘贴 Java 源码"></textarea></label>
            </div>
            <ReviewFileDrop v-else :key="type" v-model="uploads" :archive="type === 'zip'" :disabled="!!busy" />
            </Transition>
            <div v-if="uploads.length > 1" class="selection-info">{{ uploads.map(file => file.name).join('、') }}</div>
            <div v-if="submission" class="inline-note"><Check :size="16" /> 已接收 {{ number(submission.javaFileCount) }} 个 Java 文件</div>
            <button v-if="type !== 'snippet' && !submission" type="button" class="button button-outline align-start" :disabled="!canUpload || !!busy" @click="run(false)"><LoadingLabel :busy="busy === 'upload'" pending-text="正在上传文件…"><Upload :size="16" /> 上传并查看文件</LoadingLabel></button>
            <template v-if="type !== 'snippet' && javaFiles.length">
              <GlassSelect v-model="scope" label="评审范围" show-label :options="scopeOptions" />
              <Transition name="surface-reveal"><div v-if="scope === 'FILES'" class="file-choices"><label v-for="file in javaFiles" :key="file.fileId" class="check-line"><input v-model="selectedFiles" type="checkbox" :value="file.fileId"><span>{{ file.path }}</span></label></div></Transition>
            </template>
          </div>
        </fieldset>
        <fieldset class="panel form-panel review-options" :disabled="!!busy">
          <legend class="sr-only">评审配置</legend>
          <div class="panel-heading"><div><h2>评审配置</h2><p>配置只应用于本次评审。</p></div></div>
          <div class="stack-form">
            <GlassSelect v-model="mode" label="评审模式" show-label required :options="modeOptions" />
            <p v-if="mode === 'AI'" class="inline-note">AI 模式会将本次选定的 Java 源码发送至 {{ data.config.provider }} 服务。</p>
            <p v-else-if="!data.config.aiModeAvailable" class="muted">{{ data.config.aiModeUnavailableReason || '当前仅支持规则评审。' }}</p>
            <div class="agent-options" aria-label="评审维度"><strong>评审维度</strong><label v-for="(label, name) in agents" :key="name" class="check-line"><input v-model="selectedAgents" type="checkbox" :value="name"><span>{{ label }}</span></label></div>
            <p v-if="actionError" class="error-text" role="alert">{{ actionError }}</p>
            <ReviewStartButton :busy="busy === 'start'" :disabled="!!busy || !canUpload || !mode || !selectedAgents.length || (scope === 'FILES' && !selectedFiles.length)" />
          </div>
        </fieldset>
      </form>
    </StateBlock>
  </div>
</template>
