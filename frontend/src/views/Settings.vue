<script setup>
import LoadingLabel from '../components/LoadingLabel.vue'
import AnimatedBot from '../components/AnimatedBot.vue'
import GlassSelect from '../components/GlassSelect.vue'
import { computed, reactive, ref, watch } from 'vue'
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
const modelForm = reactive({ provider: 'GLM', model: '', apiKey: '', removeApiKey: false })
const selectedProvider = computed(() => data.value?.models.providers.find(item => item.provider === modelForm.provider))
const modelError = ref('')
const providerLabels = { GLM: '智谱 GLM', DEEPSEEK: 'DeepSeek', OPENAI: 'OpenAI' }
const providerOptions = computed(() => (data.value?.models.providers || []).map(({ provider }) => ({
  value: provider, label: providerLabels[provider] || provider,
})))
watch(data, value => {
  if (!value) return
  profileForm.displayName = value.profile.displayName || ''
  profileForm.email = value.profile.email || ''
  Object.assign(modelForm, value.models.selected)
})

function changeProvider() {
  modelForm.model = modelForm.provider === data.value.models.selected.provider ? data.value.models.selected.model : ''
  modelForm.apiKey = ''
  modelForm.removeApiKey = false
  modelError.value = ''
}

async function saveModel() {
  saving.value = 'model'
  modelError.value = ''
  try {
    await api('PUT', '/admin/review-model', {
      provider: modelForm.provider,
      model: modelForm.model.trim(),
      apiKey: modelForm.apiKey.trim() || undefined,
      removeApiKey: modelForm.removeApiKey,
    })
    modelForm.apiKey = ''
    modelForm.removeApiKey = false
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
    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" @retry="refresh">
      <template v-if="data">
        <div class="settings-grid">
          <section class="panel form-panel">
            <header class="panel-heading"><h2>个人资料</h2></header>
            <form class="stack-form" @submit.prevent="saveProfile">
              <label>用户名<input :value="data.profile.username" readonly></label>
              <label>显示名称<input v-model="profileForm.displayName" maxlength="50" autocomplete="nickname"></label>
              <label>邮箱<input v-model="profileForm.email" type="email" maxlength="100" autocomplete="email"></label>
              <p v-if="profileError" class="error-text" role="alert">{{ profileError }}</p>
              <button class="button button-primary align-start" :disabled="!!saving"><LoadingLabel :busy="saving === 'profile'" pending-text="正在保存资料…">保存资料</LoadingLabel></button>
            </form>
          </section>
          <section class="panel form-panel">
            <header class="panel-heading"><h2>修改密码</h2></header>
            <form class="stack-form" @submit.prevent="savePassword">
              <label>当前密码<input v-model="passwordForm.oldPassword" required type="password" maxlength="32" autocomplete="current-password"></label>
              <label>新密码<input v-model="passwordForm.newPassword" required minlength="8" maxlength="32" type="password" autocomplete="new-password"></label>
              <label>确认新密码<input v-model="passwordForm.repeatPassword" required minlength="8" maxlength="32" type="password" autocomplete="new-password"></label>
              <p v-if="passwordError" class="error-text" role="alert">{{ passwordError }}</p>
              <button class="button button-primary align-start" :disabled="!!saving"><LoadingLabel :busy="saving === 'password'" pending-text="正在更新密码…">更新密码</LoadingLabel></button>
            </form>
          </section>
        </div>
        <section class="panel form-panel">
          <header class="panel-heading"><div><h2>AI 模型配置</h2><p>你的新 AI 评审任务会使用这里选择的提供方和模型。</p></div></header>
          <form class="stack-form" @submit.prevent="saveModel">
            <GlassSelect v-model="modelForm.provider" label="模型提供方" show-label :options="providerOptions"
              :disabled="!!saving" @change="changeProvider" />
            <label>模型 ID<input v-model="modelForm.model" required maxlength="120" placeholder="例如 deepseek-chat" :disabled="!!saving"></label>
            <label>API Key
              <input v-model="modelForm.apiKey" type="password" maxlength="2048" autocomplete="new-password"
                :disabled="modelForm.removeApiKey || !!saving"
                :placeholder="selectedProvider?.personalKey ? '留空保留已保存的密钥' : '输入你的 API Key'">
            </label>
            <p class="muted">{{ selectedProvider?.personalKey ? '已保存你的 API Key。' : selectedProvider?.configured ? '当前使用服务端默认密钥。' : '填写并保存 API Key 后即可使用此提供方。' }}</p>
            <label v-if="selectedProvider?.personalKey" class="align-start">
              <span class="credential-checkbox"><input v-model="modelForm.removeApiKey" type="checkbox" :disabled="!!saving"
                @change="modelForm.apiKey = ''"> 移除已保存的 API Key</span>
            </label>
            <p v-if="modelError" class="error-text" role="alert">{{ modelError }}</p>
            <button class="button button-primary align-start" :disabled="!!saving"><LoadingLabel :busy="saving === 'model'" pending-text="正在保存 AI 配置…">保存 AI 配置</LoadingLabel></button>
          </form>
        </section>
        <section class="panel detail-panel">
          <header class="panel-heading"><div><h2>评审服务</h2><p>可用模式与服务端配置</p></div><Pill :value="data.config.aiModeAvailable ? 'SUCCESS' : 'SKIPPED'" :label="data.config.aiModeAvailable ? 'AI 已配置' : 'AI 未配置'"><template #icon><AnimatedBot /></template></Pill></header>
          <dl class="facts"><div><dt>默认评审模式</dt><dd>{{ modes[data.config.defaultReviewMode] }}</dd></div><div><dt>规则评审</dt><dd>{{ data.config.ruleModeAvailable ? '可用' : '不可用' }}</dd></div><div><dt>模型</dt><dd>{{ data.config.model }}</dd></div><div><dt>服务提供方</dt><dd>{{ providerLabels[data.config.provider] }}</dd></div></dl>
        </section>
      </template>
    </StateBlock>
  </div>
</template>

<style scoped>
.credential-checkbox { display: flex; align-items: center; gap: 8px; }
</style>
