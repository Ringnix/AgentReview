<script setup>
import BackLink from '../components/BackLink.vue'
import LoadingLabel from '../components/LoadingLabel.vue'
import ReviewPagination from '../components/ReviewPagination.vue'
import ProjectActionButton from '../components/ProjectActionButton.vue'
import ReviewDialog from '../components/ReviewDialog.vue'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { burstRow, measureRows, reduceMotion, springRows } from '../ui-motion'
import { useRoute, useRouter } from 'vue-router'
import { ChevronRight, FolderKanban, Plus } from '@lucide/vue'
import { ElMessage, ElMessageBox } from '../ui-feedback'
import { api } from '../api'
import { dateTime } from '../labels'
import { useResource } from '../useResource'
import StateBlock from '../components/StateBlock.vue'
import SearchField from '../components/SearchField.vue'
import TaskTable from '../components/TaskTable.vue'

const route = useRoute()
const router = useRouter()
const page = ref(1)
const search = ref('')
const keyword = ref('')
const editing = ref(false)
const busy = ref(false)
const dialog = ref(false)
const dialogOrigin = ref(null)
const formError = ref('')
const selectedProjects = ref([])
const projectRows = ref(null)
const projectDetail = ref(null)
const batchBusy = ref('')
const deleting = ref(false)
const form = reactive({ name: '', description: '', repoUrl: '', branch: '' })
const { data, pending, error, refresh } = useResource(async () => {
  const id = route.params.id
  if (!id) return { list: await api('GET', '/projects', null, { keyword: keyword.value, current: page.value, pageSize: 10 }) }
  const [project, tasks] = await Promise.all([
    api('GET', `/projects/${id}`),
    api('GET', `/projects/${id}/review-tasks`, null, { current: page.value, pageSize: 10 }),
  ])
  return { project, tasks }
}, [() => route.params.id, page, keyword])
watch(() => route.params.id, () => { page.value = 1 })

const visibleIds = computed(() => (data.value?.list?.records || []).map(project => project.id))
const pageSelected = computed(() => visibleIds.value.length > 0 && visibleIds.value.every(id => selectedProjects.value.includes(id)))
watch(keyword, () => { selectedProjects.value = [] })
watch(() => route.params.id, () => { selectedProjects.value = [] })

function togglePage(checked) {
  selectedProjects.value = checked
    ? [...new Set([...selectedProjects.value, ...visibleIds.value])]
    : selectedProjects.value.filter(id => !visibleIds.value.includes(id))
}

async function selectAllMatches() {
  const activeKeyword = keyword.value
  batchBusy.value = 'select'
  try {
    const ids = []
    for (let current = 1; ; current++) {
      const result = await api('GET', '/projects', null, { keyword: activeKeyword, current, pageSize: 100 })
      ids.push(...result.records.map(project => project.id))
      if (!result.records.length || ids.length >= result.total) break
    }
    if (keyword.value === activeKeyword && !route.params.id) selectedProjects.value = [...new Set(ids)]
  } catch (failure) { ElMessage.error(failure.message) }
  finally { batchBusy.value = '' }
}

async function removeSelected(event) {
  const ids = [...selectedProjects.value]
  if (batchBusy.value || !ids.length) return
  try {
    await ElMessageBox.confirm(`删除已选的 ${ids.length} 个项目？含评审记录的项目将保留。`, '批量删除项目', {
      destructive: true, origin: event.currentTarget.getBoundingClientRect(), confirmButtonText: '删除', cancelButtonText: '取消',
    })
  } catch { return }
  batchBusy.value = 'delete'
  const failures = new Map()
  const successful = new Set()
  const list = data.value?.list
  try {
    for (const id of ids) {
      try {
        await api('DELETE', '/projects/' + id)
        successful.add(String(id))
      }
      catch (failure) { failures.set(id, failure.message) }
    }
    selectedProjects.value = [...failures.keys()]
    if (list && list === data.value?.list) {
      const reduced = reduceMotion()
      const previous = reduced ? null : measureRows(projectRows.value)
      const deletedRows = Array.from(projectRows.value?.children || [])
        .filter(row => successful.has(row.dataset.motionKey))
      if (!reduced) await Promise.allSettled(deletedRows.map(row => burstRow(row, deletedRows.length > 3 ? 12 : 24)))
      if (list === data.value?.list) {
        const allRemoved = list.records.length && list.records.every(project => successful.has(String(project.id)))
        list.records = list.records.filter(project => !successful.has(String(project.id)))
        list.total = Math.max(0, list.total - successful.size)
        await nextTick()
        if (previous) springRows(projectRows.value, previous)
        if (allRemoved) page.value = 1
      }
    }
    await refresh()
    if (!failures.size) ElMessage.success(`已删除 ${ids.length} 个项目`)
    else ElMessage.error(`已删除 ${ids.length - failures.size} 个，${failures.size} 个未删除。${[...new Set(failures.values())].join('；')}`)
  } finally { batchBusy.value = '' }
}

function edit(project, event) {
  dialogOrigin.value = event.currentTarget.getBoundingClientRect()
  editing.value = Boolean(project)
  Object.keys(form).forEach(key => { form[key] = project?.[key] ?? '' })
  formError.value = ''
  dialog.value = true
}
async function save() {
  busy.value = true
  formError.value = ''
  try {
    const project = await api(editing.value ? 'PUT' : 'POST',
      editing.value ? `/projects/${route.params.id}` : '/projects', { ...form, name: form.name.trim() })
    dialog.value = false
    ElMessage.success(editing.value ? '项目已更新' : '项目已创建')
    if (editing.value) await refresh()
    else await router.push(`/projects/${project.id}`)
  } catch (failure) { formError.value = failure.message }
  finally { busy.value = false }
}
async function remove(project, event) {
  try {
    await ElMessageBox.confirm(`删除「${project.name}」？`, '删除项目', {
      destructive: true, origin: event.currentTarget.getBoundingClientRect(), confirmButtonText: '删除', cancelButtonText: '取消',
    })
  } catch { return }
  deleting.value = true
  try {
    await api('DELETE', `/projects/${project.id}`)
    if (projectDetail.value && !reduceMotion()) await Promise.allSettled([burstRow(projectDetail.value)])
    ElMessage.success('项目已删除')
    await router.push('/projects')
  } catch (failure) { ElMessage.error(failure.message) }
  finally { deleting.value = false }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading">
      <div>
        <BackLink v-if="route.params.id" to="/projects">项目列表</BackLink>
        <h1>{{ data?.project?.name || (route.params.id ? '项目详情' : '项目管理') }}</h1>
        <p>{{ data?.project?.description || (route.params.id ? '查看项目资料和评审记录。' : '组织 Java 项目、代码提交与评审记录。') }}</p>
      </div>
      <button v-if="!route.params.id" class="button button-primary" @click="edit(null, $event)"><Plus :size="17" /> 新建项目</button>
      <RouterLink v-else-if="data?.project" class="button button-primary" :to="{ name: 'review', query: { projectId: data.project.id } }"><Plus :size="17" /> 评审此项目</RouterLink>
    </header>
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" @retry="refresh">
      <template v-if="data?.list">
        <section class="panel table-panel">
          <form class="toolbar project-toolbar" role="search" aria-label="项目搜索" @submit.prevent="page = 1; keyword = search.trim()">
            <SearchField v-model="search" type="search" aria-label="搜索项目" placeholder="按项目名称搜索" submit-label="搜索" />
            <button v-if="data.list.total > data.list.records.length && data.list.total > 10" type="button" class="button button-outline"
              :disabled="!!batchBusy" @click="selectAllMatches"><LoadingLabel :busy="batchBusy === 'select'" pending-text="正在选择项目…">选择全部匹配项目</LoadingLabel></button>
            <div v-if="data.list.records.length || selectedProjects.length" class="project-batch-action">
              <LoadingLabel :busy="batchBusy === 'delete'" pending-text="正在删除项目…">
                <ProjectActionButton destructive :label="`批量删除（${selectedProjects.length}）`"
                  :disabled="!selectedProjects.length || !!batchBusy" @click="removeSelected" />
              </LoadingLabel>
            </div>
          </form>
          <StateBlock v-if="!data.list.records.length" empty :message="keyword ? '没有符合条件的项目' : '还没有代码项目'"><template #empty><button v-if="!keyword" class="text-button" @click="edit(null, $event)">创建项目</button></template></StateBlock>
          <div v-else class="table-scroll" tabindex="0" role="region" aria-label="项目列表">
            <table class="data-table">
              <thead><tr><th class="row-selection-cell"><input type="checkbox" aria-label="全选本页项目" title="全选本页项目" :disabled="!!batchBusy"
                :checked="pageSelected" :indeterminate.prop="!pageSelected && visibleIds.some(id => selectedProjects.includes(id))"
                @change="togglePage($event.target.checked)"></th>
                <th>项目</th><th>分支</th><th>评审次数</th><th>最近评审</th><th><span class="sr-only">查看详情</span></th></tr></thead>
              <tbody ref="projectRows"><tr v-for="project in data.list.records" :key="project.id" :data-motion-key="project.id" class="linked-table-row">
                <td class="row-selection-cell"><input v-model="selectedProjects" type="checkbox" class="row-selection" :value="project.id" :aria-label="`选择项目 ${project.name}`" :disabled="!!batchBusy"></td>
                <td><RouterLink class="table-primary project-link row-link" :to="`/projects/${project.id}`"><FolderKanban :size="17" />{{ project.name }}</RouterLink><span v-if="project.description" class="table-sub">{{ project.description }}</span></td>
                <td>{{ project.branch || '—' }}</td><td>{{ project.taskCount ?? '—' }}</td><td>{{ dateTime(project.lastTaskAt) }}</td><td><ChevronRight class="row-chevron" :size="18" aria-hidden="true" /></td>
              </tr></tbody>
            </table>
          </div>
          <ReviewPagination v-if="data.list.total > 10" v-model:current-page="page" class="pagination" :page-size="10" :total="data.list.total" />
        </section>
      </template>
      <div v-else-if="data?.project" class="page-flow compact-flow">
        <section ref="projectDetail" class="panel detail-panel">
          <div class="panel-heading">
            <h2>项目资料</h2>
            <div class="actions project-actions">
              <ProjectActionButton @click="edit(data.project, $event)" />
              <LoadingLabel :busy="deleting" pending-text="正在删除项目…"><ProjectActionButton destructive @click="remove(data.project, $event)" /></LoadingLabel>
            </div>
          </div>
          <dl class="facts"><div><dt>仓库地址</dt><dd>{{ data.project.repoUrl || '—' }}</dd></div><div><dt>分支</dt><dd>{{ data.project.branch || '—' }}</dd></div><div><dt>创建时间</dt><dd>{{ dateTime(data.project.createdAt) }}</dd></div></dl>
        </section>
        <section class="panel table-panel">
          <header class="panel-heading"><h2>评审历史</h2></header>
          <TaskTable v-if="data.tasks.records.length" :tasks="data.tasks.records" />
          <StateBlock v-else empty message="这个项目还没有评审记录" />
          <ReviewPagination v-if="data.tasks.total > 10" v-model:current-page="page" class="pagination" :page-size="10" :total="data.tasks.total" />
        </section>
      </div>
    </StateBlock>

    <ReviewDialog v-model="dialog" :origin="dialogOrigin" :title="editing ? '编辑项目' : '新建项目'" width="min(92vw, 500px)" :close-on-click-modal="!busy">
      <form class="stack-form" @submit.prevent="save">
        <label>项目名称<input v-model="form.name" required maxlength="100" placeholder="例如 订单服务"></label>
        <label>项目说明<textarea v-model="form.description" maxlength="500" rows="3" placeholder="简要说明项目用途"></textarea></label>
        <label>仓库地址<input v-model="form.repoUrl" maxlength="255" placeholder="https://…"></label>
        <label>分支<input v-model="form.branch" maxlength="100" placeholder="例如 main"></label>
        <p v-if="formError" class="error-text" role="alert">{{ formError }}</p>
        <div class="actions form-actions"><button type="button" class="button button-outline" :disabled="busy" @click="dialog = false">取消</button><button class="button button-primary" :disabled="busy"><LoadingLabel :busy="busy" pending-text="正在保存项目…">保存项目</LoadingLabel></button></div>
      </form>
    </ReviewDialog>
  </div>
</template>

<style scoped>
.project-toolbar { --project-action-height: var(--search-control-height); }
.project-batch-action {
  display: flex;
  align-items: center;
  min-height: var(--search-control-height);
  margin-inline-start: auto;
}
.project-toolbar > .button { min-height: var(--search-control-height); }
.project-actions { flex-wrap: nowrap; }
</style>
