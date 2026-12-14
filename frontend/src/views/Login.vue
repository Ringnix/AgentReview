<!--
From Uiverse.io by JohnnyCSilva - https://uiverse.io/JohnnyCSilva/bad-cheetah-74
MIT License, Copyright (c) JohnnyCSilva (João Silva)
-->
<script setup>
import { ref, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import BrandLogo from '../components/BrandLogo.vue'
import { Eye, EyeOff, LockKeyhole, UserRound } from '@lucide/vue'
import { api, setSession } from '../api'
import LoadingLabel from '../components/LoadingLabel.vue'
import DitherVeil from '../components/DitherVeil.vue'
import DotGrid from '../components/DotGrid.vue'
import loginPhoto from '../assets/login-dither.jpg'

const router = useRouter()
const route = useRoute()
const isRegister = ref(false)
const showPassword = ref(false)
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
      <DitherVeil class="login-veil" :src="loginPhoto" fit="cover" :style="{ backgroundImage: `url(${loginPhoto})` }" />
      <DotGrid
        class="login-particles"
        base-color="#83817d"
        active-color="#a09b95"
        :dot-size="2"
        :gap="11"
        :opacity=".55"
        :proximity="80"
        :strength=".35"
        :swell=".35"
        :click-shock="false"
      />
      <div class="brand"><BrandLogo /></div>
    </section>
    <section class="login-form-area">
      <form class="uiverse-login" @submit.prevent="submit">
        <h1>{{ isRegister ? '创建账号' : '登录工作台' }}</h1>
        <label for="login-username">用户名</label>
        <div class="uiverse-login-field">
          <UserRound :size="20" aria-hidden="true" />
          <input id="login-username" v-model="form.username" name="username" required autocomplete="username" maxlength="20" :minlength="isRegister ? 4 : undefined" :pattern="isRegister ? '[A-Za-z0-9_]+' : undefined" placeholder="输入用户名">
        </div>
        <Transition name="surface-reveal">
        <div v-if="isRegister" class="registration-field">
          <label for="login-display-name">显示名称（可选）</label>
          <div class="uiverse-login-field">
            <UserRound :size="20" aria-hidden="true" />
            <input id="login-display-name" v-model="form.displayName" name="displayName" autocomplete="nickname" maxlength="50" placeholder="输入显示名称">
          </div>
        </div>
        </Transition>
        <label for="login-password">密码</label>
        <div class="uiverse-login-field">
          <LockKeyhole :size="20" aria-hidden="true" />
          <input id="login-password" v-model="form.password" name="password" required :type="showPassword ? 'text' : 'password'" :autocomplete="isRegister ? 'new-password' : 'current-password'" :minlength="isRegister ? 8 : undefined" maxlength="32" placeholder="输入密码">
          <button type="button" class="password-toggle" :aria-label="showPassword ? '隐藏密码' : '显示密码'" :aria-pressed="showPassword" @click="showPassword = !showPassword"><component :is="showPassword ? EyeOff : Eye" :size="18" aria-hidden="true" /></button>
        </div>
        <p v-if="error" class="error-text" role="alert">{{ error }}</p>
        <button class="uiverse-login-submit" type="submit" :disabled="busy"><LoadingLabel :busy="busy" :pending-text="isRegister ? '正在创建账号…' : '正在登录…'">{{ isRegister ? '创建并登录' : '登录' }}</LoadingLabel></button>
        <p class="uiverse-login-choice">
          {{ isRegister ? '已有账号？' : '还没有账号？' }}
          <button type="button" :disabled="busy" @click="isRegister = !isRegister; error = ''">{{ isRegister ? '使用已有账号登录' : '创建账号' }}</button>
        </p>
      </form>
    </section>
  </main>
</template>

<style scoped>
.login-shell {
  position: relative;
  isolation: isolate;
  display: grid;
  grid-template-columns: minmax(0, 1.05fr) minmax(0, .95fr);
  min-height: 100dvh;
  overflow: hidden;
  background: var(--bg);
}
.login-showcase {
  position: relative;
  padding: clamp(18px, 2.3vw, 32px) clamp(20px, 2.6vw, 38px);
}
.login-showcase .brand {
  position: relative;
  z-index: 2;
  --brand-logo-width: 226px;
}
.login-showcase > .login-veil {
  z-index: 0;
  right: -64px;
  opacity: .34;
  mask-image: linear-gradient(90deg, #000 0 49%, #000c 65%, #0006 83%, transparent 100%);
}
.login-showcase > .login-particles {
  z-index: 1;
  inset: 0 -96px 0 auto;
  width: clamp(220px, 27vw, 400px);
  mask-image: linear-gradient(90deg, transparent, #000 35%, #0009 63%, transparent 100%);
}
.login-form-area {
  position: relative;
  z-index: 2;
  display: grid;
  place-items: center;
  padding: 33px 22px;
}

@media (prefers-reduced-motion: no-preference) {
  .login-particles :deep(canvas) {
    animation: login-particle-drift 18s ease-in-out infinite alternate;
  }
  @keyframes login-particle-drift {
    from { transform: translate(-5px, -7px) scale(1.035); }
    to { transform: translate(5px, 7px) scale(1.035); }
  }
}

@media (max-width: 575px) {
  .login-shell { grid-template-columns: 1fr; grid-template-rows: auto 1fr; }
  .login-showcase { min-height: clamp(125px, 22dvh, 180px); }
  .login-showcase > .login-veil {
    inset: 0 0 -24px;
    mask-image: linear-gradient(#000 0 18%, #000a 52%, transparent 100%);
  }
  .login-showcase > .login-particles {
    inset: 33% 0 -34px;
    width: 100%;
    height: auto;
    mask-image: linear-gradient(transparent, #000 38%, transparent 100%);
  }
  .login-form-area { place-items: start center; padding-block: 12px 24px; }
}

.uiverse-login {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: min(100%, 450px);
  padding: clamp(20px, 3vw, 30px);
  border-radius: 20px;
  background-color: #fff;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
}
.uiverse-login h1 { margin-bottom: 8px; font-size: 26px; }
.registration-field { display: grid; gap: 10px; }
.uiverse-login > label, .registration-field > label { color: #151717; font-weight: 600; }
.uiverse-login-field {
  display: flex;
  align-items: center;
  height: 50px;
  padding-left: 10px;
  border: 2px solid #d1d1ce;
  background-color: #fff;
  border-radius: 10px;
  transition: border-color .2s ease-in-out;
}
.password-toggle { flex: none; display: grid; place-items: center; width: 40px; align-self: stretch; border: 0; border-radius: 8px; background: transparent; color: var(--ink-2); }
.password-toggle:hover { color: var(--ink-1); }
.uiverse-login-field:focus-within { border-color: var(--accent); }
.uiverse-login-field input {
  flex: 1;
  min-width: 0;
  height: 100%;
  margin-left: 10px;
  padding: 0 10px 0 0;
  border: none;
  border-radius: 10px;
  outline: none;
  background: transparent;
}
.uiverse-login-field input:-webkit-autofill {
  -webkit-box-shadow: 0 0 0 1000px #fff inset;
  -webkit-text-fill-color: var(--ink-1);
  caret-color: var(--ink-1);
}
.uiverse-login-field input:autofill { box-shadow: 0 0 0 1000px #fff inset; }
.uiverse-login-submit {
  width: 100%;
  height: 50px;
  margin: 20px 0 10px;
  border: none;
  border-radius: 10px;
  background: #151717;
  color: white;
  font-size: 15px;
  font-weight: 500;
}
.uiverse-login-choice { margin: 5px 0; text-align: center; font-size: 14px; }
.uiverse-login-choice button {
  margin-left: 5px;
  padding: 0;
  border: none;
  background: transparent;
  color: #215db9;
  font-weight: 500;
}
</style>
