<script setup>
import { ref, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, Braces } from '@lucide/vue'
import { api, setSession } from '../api'
import AgentMap from '../components/AgentMap.vue'

const router = useRouter()
const route = useRoute()
const isRegister = ref(false)
const busy = ref(false)
const error = ref('')
const form = reactive({ username: '', password: '', displayName: '' })

async function submit() {
  busy.value = true
  error.value = ''
  const credentials = { username: form.username.trim(), password: form.password }
  try {
    if (isRegister.value) {
      await api('POST', '/auth/register', { ...credentials, displayName: form.displayName.trim() })
      isRegister.value = false
    }
    setSession(await api('POST', '/auth/login', credentials))
    const next = route.query.next
    await router.replace(typeof next === 'string' && next.startsWith('/') && !next.startsWith('//') ? next : '/')
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <main class="login-shell">
    <section class="login-showcase">
      <div class="brand"><span class="brand-mark"><Braces :size="24" /></span><span>AgentReview<small>代码评审工作台</small></span></div>
      <div class="login-showcase-content">
        <h1>让每次代码评审<br>都可追溯</h1>
        <p>提交 Java 源码，按维度查看问题、证据和修改建议。</p>
        <AgentMap />
      </div>
    </section>
    <section class="login-form-area">
      <form class="login-form" @submit.prevent="submit">
        <h2>{{ isRegister ? '创建账号' : '登录工作台' }}</h2>
        <p>使用你的 AgentReview 账号开始评审。</p>
        <label>用户名<input v-model="form.username" required autocomplete="username" maxlength="20" :minlength="isRegister ? 4 : undefined" :pattern="isRegister ? '[A-Za-z0-9_]+' : undefined" placeholder="输入用户名"></label>
        <label v-if="isRegister">显示名称 <span class="muted">（可选）</span><input v-model="form.displayName" autocomplete="nickname" maxlength="50" placeholder="输入显示名称"></label>
        <label>密码<input v-model="form.password" required type="password" :autocomplete="isRegister ? 'new-password' : 'current-password'" :minlength="isRegister ? 8 : undefined" maxlength="32" placeholder="输入密码"></label>
        <p v-if="error" class="error-text" role="alert">{{ error }}</p>
        <button class="button button-primary login-submit" :disabled="busy">{{ busy ? '正在处理…' : isRegister ? '创建并登录' : '登录' }}<ArrowRight :size="18" /></button>
        <button type="button" class="text-button" :disabled="busy" @click="isRegister = !isRegister; error = ''">{{ isRegister ? '使用已有账号登录' : '创建账号' }}</button>
      </form>
    </section>
  </main>
</template>
