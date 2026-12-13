<script setup>
import { reactive, ref, watch } from 'vue'
import { ElMessage } from '../ui-feedback'
import { account, api } from '../api'
import { modes } from '../labels'
import { useResource } from '../useResource'
import StateBlock from '../components/StateBlock.vue'
import Pill from '../components/Pill.vue'

const { data, error, pending, refresh } = useResource(async () => {
  const [profile, config, models] = await Promise.all([
    api('GET', '/users/me'), api('GET', '/admin/review-mode'), api('GET', '/admin/review-model'),
  ])
  return { profile, config, models }
})
const profileForm = reactive({ displayName: '', email: '' })
const passwordForm = reactive({ oldPassword: '', newPassword: '', repeatPassword: '' })
const profileError = ref('')
const passwordError = ref('')
const saving = ref('')
const modelForm = reactive({ provider: 'GLM', model: '' })
const modelError = ref('')
const providerLabels = { GLM: '智谱 GLM', DEEPSEEK: 'DeepSeek', OPENAI: 'OpenAI' }
watch(data, value => {
  if (!value) return
  profileForm.displayName = value.profile.displayName || ''
  profileForm.email = value.profile.email || ''
  Object.assign(modelForm, value.models.selected)
})

async function saveModel() {
  saving.value = 'model'
  modelError.value = ''
  try {
    await api('PUT', '/admin/review-model', { provider: modelForm.provider, model: modelForm.model.trim() })
    await refresh()
    ElMessage.success('评审模型已保存')
  } catch (failure) { modelError.value = failure.message }
  finally { saving.value = '' }
}

async function saveProfile() {
  saving.value = 'profile'
  profileError.value = ''
  try {
    account.value = await api('PUT', '/users/me', { displayName: profileForm.displayName.trim(), email: profileForm.email.trim() })
    ElMessage.success('个人资料已保存')
  } catch (failure) { profileError.value = failure.message }
  finally { saving.value = '' }
}
async function savePassword() {
  passwordError.value = ''
  if (passwordForm.newPassword !== passwordForm.repeatPassword) {
    passwordError.value = '两次输入的新密码不一致。'
    return
  }
  saving.value = 'password'
  try {
    await api('PUT', '/users/me/password', { oldPassword: passwordForm.oldPassword, newPassword: passwordForm.newPassword })
    Object.keys(passwordForm).forEach(key => { passwordForm[key] = '' })
    ElMessage.success('密码已更新')
  } catch (failure) { passwordError.value = failure.message }
  finally { saving.value = '' }
}
</script>

<template>
  <div class="page-flow">
    <header class="page-heading"><div><h1>系统设置</h1><p>管理个人资料与密码，查看评审服务状态。</p></div></header>
    <StateBlock :error="error" :busy="pending && !data" @retry="refresh">
      <template v-if="data">
        <div class="settings-grid">
          <section class="panel form-panel">
            <header class="panel-heading"><h2>个人资料</h2></header>
            <form class="stack-form" @submit.prevent="saveProfile">
              <label>用户名<input :value="data.profile.username" readonly></label>
              <label>显示名称<input v-model="profileForm.displayName" maxlength="50" autocomplete="nickname"></label>
              <label>邮箱<input v-model="profileForm.email" type="email" maxlength="100" autocomplete="email"></label>
              <p v-if="profileError" class="error-text" role="alert">{{ profileError }}</p>
              <button class="button button-primary align-start" :disabled="!!saving">{{ saving === 'profile' ? '正在保存…' : '保存资料' }}</button>
            </form>
          </section>
          <section class="panel form-panel">
            <header class="panel-heading"><h2>修改密码</h2></header>
            <form class="stack-form" @submit.prevent="savePassword">
              <label>当前密码<input v-model="passwordForm.oldPassword" required type="password" maxlength="32" autocomplete="current-password"></label>
              <label>新密码<input v-model="passwordForm.newPassword" required minlength="8" maxlength="32" type="password" autocomplete="new-password"></label>
              <label>确认新密码<input v-model="passwordForm.repeatPassword" required minlength="8" maxlength="32" type="password" autocomplete="new-password"></label>
              <p v-if="passwordError" class="error-text" role="alert">{{ passwordError }}</p>
              <button class="button button-primary align-start" :disabled="!!saving">{{ saving === 'password' ? '正在修改…' : '更新密码' }}</button>
            </form>
          </section>
        </div>
        <section class="panel form-panel">
          <header class="panel-heading"><div><h2>AI 模型配置</h2><p>此设置用于你的新 AI 评审任务。</p></div></header>
          <form class="stack-form" @submit.prevent="saveModel">
            <label>模型提供方
              <select v-model="modelForm.provider" @change="modelForm.model = modelForm.provider === data.models.selected.provider ? data.models.selected.model : ''">
                <option v-for="option in data.models.providers" :key="option.provider" :value="option.provider">{{ providerLabels[option.provider] }}</option>
              </select>
            </label>
            <label>模型 ID<input v-model="modelForm.model" required maxlength="120" placeholder="例如 deepseek-flash"></label>
            <p v-for="option in data.models.providers.filter(item => item.provider === modelForm.provider)" :key="option.provider" class="muted">
              <code>{{ option.credential }}</code> {{ option.configured ? '已配置' : '未配置，请在服务端设置后重启 Java 和 Python 服务。' }}
            </p>
            <p v-if="modelError" class="error-text" role="alert">{{ modelError }}</p>
            <button class="button button-primary align-start" :disabled="!!saving">保存模型</button>
          </form>
        </section>
        <section class="panel detail-panel">
          <header class="panel-heading"><div><h2>评审服务</h2><p>可用模式与服务端配置</p></div><Pill :value="data.config.aiModeAvailable ? 'SUCCESS' : 'SKIPPED'" :label="data.config.aiModeAvailable ? 'AI 已配置' : 'AI 未配置'" /></header>
          <dl class="facts"><div><dt>默认评审模式</dt><dd>{{ modes[data.config.defaultReviewMode] }}</dd></div><div><dt>规则评审</dt><dd>{{ data.config.ruleModeAvailable ? '可用' : '不可用' }}</dd></div><div><dt>模型</dt><dd>{{ data.config.model }}</dd></div><div><dt>服务提供方</dt><dd>{{ providerLabels[data.config.provider] }}</dd></div></dl>
        </section>
      </template>
    </StateBlock>
  </div>
</template>
