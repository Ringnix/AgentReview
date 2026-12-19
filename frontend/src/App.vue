<script setup>
import BrandLogo from './components/BrandLogo.vue'
import { onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Activity, Blocks, ClipboardList, FileCheck2, FolderKanban, GitCompareArrows, LayoutDashboard,
  Menu, ScanLine, Settings2, X,
} from '@lucide/vue'
import { ElMessage, notice, confirmation, settleConfirmation } from './ui-feedback'
import ReviewDialog from './components/ReviewDialog.vue'
import LogoutButton from './components/LogoutButton.vue'
import GithubButton from './components/GithubButton.vue'
import { LiquidGlass } from './components/liquid-glass'
import { account, api, setSession, token } from './api'

const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)
const displayedConfirmation = shallowRef(null)
watch(confirmation, value => { if (value) displayedConfirmation.value = value })
const topbarProgress = ref(0)
const topbarScrollDistance = 144

function resizeTopbar() {
  const scroll = Math.max(0, window.scrollY)
  topbarProgress.value = Math.min(1, scroll / topbarScrollDistance)
}
const nav = [
  { name: 'dashboard', path: '/', label: '工作台', icon: LayoutDashboard },
  { name: 'projects', path: '/projects', label: '项目管理', icon: FolderKanban },
  { name: 'review', path: '/review', label: '发起评审', icon: ScanLine },
  { name: 'change-impact', path: '/change-impact', label: '变更影响', icon: GitCompareArrows },
  { name: 'tasks', path: '/tasks', label: '任务中心', icon: Activity },
  { name: 'results', path: '/results', label: '评审结果', icon: ClipboardList },
  { name: 'reports', path: '/reports', label: '报告与历史', icon: FileCheck2 },
]
onMounted(async () => {
  resizeTopbar()
  window.addEventListener('scroll', resizeTopbar, { passive: true })
  if (token.value && !account.value) {
    try { account.value = await api('GET', '/users/me') }
    catch (error) { if (token.value) ElMessage.error(error.message) }
  }
})
onBeforeUnmount(() => window.removeEventListener('scroll', resizeTopbar))
watch(() => route.fullPath, () => {
  menuOpen.value = false
  topbarProgress.value = 0
})

async function logout() {
  try {
    await api('POST', '/auth/logout')
  } catch (error) {
    ElMessage.warning(error.message)
  } finally {
    setSession(null)
    await router.replace('/login')
  }
}
</script>

<template>
  <Transition name="page-view" mode="out-in">
  <RouterView v-if="route.meta.public" key="public" />
  <div v-else-if="token" key="workspace" class="app-shell">
    <a class="skip-link" href="#main">跳到主要内容</a>
    <Transition name="surface-fade"><button v-if="menuOpen" class="nav-backdrop" aria-label="关闭导航" @click="menuOpen = false" /></Transition>
    <aside class="sidebar" :class="{ 'sidebar-open': menuOpen }">
      <RouterLink class="brand" to="/">
        <BrandLogo />
      </RouterLink>
      <nav aria-label="主导航" class="nav-list">
        <span class="nav-caption">工作空间</span>
        <RouterLink v-for="item in nav" :key="item.name" :to="item.path" :class="{ selected: route.name === item.name }">
          <component :is="item.icon" :size="17" /><span>{{ item.label }}</span>
        </RouterLink>
      </nav>
      <div class="sidebar-bottom">
        <nav class="nav-list" aria-label="系统">
          <RouterLink to="/settings" :class="{ selected: route.name === 'settings' }"><Settings2 :size="17" /> 系统设置</RouterLink>
        </nav>
        <div class="account">
          <div class="avatar">{{ (account?.displayName || account?.username || 'A').slice(0, 1).toUpperCase() }}</div>
          <div class="account-label"><strong>{{ account?.displayName || account?.username || '评审账号' }}</strong><small>{{ account?.role === 'ADMIN' ? '管理员' : '项目成员' }}</small></div>
          <LogoutButton @click="logout" />
        </div>
      </div>
    </aside>

    <div class="workspace">
      <LiquidGlass as="header" class="topbar" :frost="4.2" :style="{ '--topbar-progress': topbarProgress }">
        <div class="breadcrumb">
          <button class="icon-button mobile-menu" :aria-expanded="menuOpen" aria-label="切换导航" @click="menuOpen = !menuOpen">
            <X v-if="menuOpen" :size="22" /><Menu v-else :size="22" />
          </button>
          <Blocks :size="16" /><span>工作空间</span><span class="crumb-divider">/</span><strong>{{ route.meta.title }}</strong>
        </div>
        <GithubButton />
      </LiquidGlass>
      <main id="main" class="main-content" tabindex="-1">
        <RouterView v-slot="{ Component, route: currentRoute }">
          <Transition name="page-view" mode="out-in">
            <component :is="Component" :key="currentRoute.fullPath.split('#')[0]" />
          </Transition>
        </RouterView>
      </main>
    </div>
  </div>
  </Transition>
  <Transition name="surface-reveal">
  <div v-if="notice" class="review-notice" :class="notice.kind === 'alert' ? 'warning-text' : 'inline-note'" :role="notice.kind">{{ notice.text }}</div>
  </Transition>
  <ReviewDialog :model-value="!!confirmation" :title="displayedConfirmation?.title" :origin="displayedConfirmation?.options.origin" :destructive="displayedConfirmation?.options.destructive" @update:model-value="settleConfirmation(false)">
    <p>{{ displayedConfirmation?.message }}</p>
    <div class="actions form-actions">
      <button class="button button-outline" @click="settleConfirmation(false)">{{ displayedConfirmation?.options.cancelButtonText || '取消' }}</button>
      <button class="button button-primary" @click="settleConfirmation(true)">{{ displayedConfirmation?.options.confirmButtonText || '确认' }}</button>
    </div>
  </ReviewDialog>
</template>
