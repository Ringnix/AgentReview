<script setup>
import ReviewPagination from '../components/ReviewPagination.vue'
import ReviewDialog from '../components/ReviewDialog.vue'
import { reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, FolderKanban, Pencil, Plus, Trash2 } from '@lucide/vue'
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
const formError = ref('')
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

function edit(project) {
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
async function remove(project) {
  try {
    await ElMessageBox.confirm(`删除「${project.name}」？`, '删除项目', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
    })
  } catch { return }
  try {
    await api('DELETE', `/projects/${project.id}`)
    ElMessage.success('项目已删除')
    await router.push('/projects')
  } catch (failure) { ElMessage.error(failure.message) }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading">
      <div>
        <RouterLink v-if="route.params.id" class="back-link" to="/projects"><ArrowLeft :size="15" /> 项目列表</RouterLink>
        <h1>{{ data?.project?.name || (route.params.id ? '项目详情' : '项目管理') }}</h1>
        <p>{{ data?.project?.description || (route.params.id ? '查看项目资料和评审记录。' : '组织 Java 项目、代码提交与评审记录。') }}</p>
      </div>
      <button v-if="!route.params.id" class="button button-primary" @click="edit()"><Plus :size="17" /> 新建项目</button>
      <RouterLink v-else-if="data?.project" class="button button-primary" :to="{ name: 'review', query: { projectId: data.project.id } }"><Plus :size="17" /> 评审此项目</RouterLink>
    </header>
    <StateBlock :error="error" :busy="pending && !data" @retry="refresh">
      <template v-if="data?.list">
        <section class="panel table-panel">
          <form class="toolbar" role="search" aria-label="项目搜索" @submit.prevent="page = 1; keyword = search.trim()">
            <SearchField v-model="search" type="search" aria-label="搜索项目" placeholder="按项目名称搜索" submit-label="搜索" />
          </form>
          <StateBlock v-if="!data.list.records.length" empty :message="keyword ? '没有符合条件的项目' : '还没有代码项目'"><template #empty><button v-if="!keyword" class="text-button" @click="edit()">创建项目</button></template></StateBlock>
          <div v-else class="table-scroll">
            <table class="data-table">
              <thead><tr><th>项目</th><th>分支</th><th>评审次数</th><th>最近评审</th></tr></thead>
              <tbody><tr v-for="project in data.list.records" :key="project.id">
                <td><RouterLink class="table-primary project-link" :to="`/projects/${project.id}`"><FolderKanban :size="17" />{{ project.name }}</RouterLink><span v-if="project.description" class="table-sub">{{ project.description }}</span></td>
                <td>{{ project.branch || '—' }}</td><td>{{ project.taskCount ?? '—' }}</td><td>{{ dateTime(project.lastTaskAt) }}</td>
              </tr></tbody>
            </table>
          </div>
          <ReviewPagination v-if="data.list.total > 10" v-model:current-page="page" class="pagination" :page-size="10" :total="data.list.total" />
        </section>
      </template>
      <div v-else-if="data?.project" class="page-flow compact-flow">
        <section class="panel detail-panel">
          <div class="panel-heading"><h2>项目资料</h2><div class="actions"><button class="button button-outline" @click="edit(data.project)"><Pencil :size="15" /> 编辑</button><button class="button button-outline danger-text" @click="remove(data.project)"><Trash2 :size="15" /> 删除</button></div></div>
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

    <ReviewDialog v-model="dialog" :title="editing ? '编辑项目' : '新建项目'" width="min(92vw, 500px)" :close-on-click-modal="!busy">
      <form class="stack-form" @submit.prevent="save">
        <label>项目名称<input v-model="form.name" required maxlength="100" placeholder="例如 订单服务"></label>
        <label>项目说明<textarea v-model="form.description" maxlength="500" rows="3" placeholder="简要说明项目用途"></textarea></label>
        <label>仓库地址<input v-model="form.repoUrl" maxlength="255" placeholder="https://…"></label>
        <label>分支<input v-model="form.branch" maxlength="100" placeholder="例如 main"></label>
        <p v-if="formError" class="error-text" role="alert">{{ formError }}</p>
        <div class="actions form-actions"><button type="button" class="button button-outline" :disabled="busy" @click="dialog = false">取消</button><button class="button button-primary" :disabled="busy">{{ busy ? '正在保存…' : '保存项目' }}</button></div>
      </form>
    </ReviewDialog>
  </div>
</template>
