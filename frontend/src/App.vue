<script setup>
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Activity, Blocks, Braces, ClipboardList, FileCheck2, FolderKanban, LayoutDashboard,
  LogOut, Menu, Plus, ScanLine, Settings2, X,
} from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { account, api, setSession, token } from './api'

defineProps({ locale: Object })
const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)
const nav = [
  { name: 'dashboard', path: '/', label: '工作台', icon: LayoutDashboard },
  { name: 'projects', path: '/projects', label: '项目管理', icon: FolderKanban },
  { name: 'review', path: '/review', label: '发起评审', icon: ScanLine },
  { name: 'tasks', path: '/tasks', label: '任务中心', icon: Activity },
  { name: 'results', path: '/results', label: '评审结果', icon: ClipboardList },
  { name: 'reports', path: '/reports', label: '报告与历史', icon: FileCheck2 },
]
onMounted(async () => {
  if (token.value && !account.value) {
    try { account.value = await api('GET', '/users/me') }
    catch (error) { if (token.value) ElMessage.error(error.message) }
  }
})
watch(() => route.fullPath, () => { menuOpen.value = false })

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
  <el-config-provider :locale="locale">
  <RouterView v-if="route.meta.public" />
  <div v-else-if="token" class="app-shell">
    <a class="skip-link" href="#main">跳到主要内容</a>
    <button v-if="menuOpen" class="nav-backdrop" aria-label="关闭导航" @click="menuOpen = false" />
    <aside class="sidebar" :class="{ 'sidebar-open': menuOpen }">
      <RouterLink class="brand" to="/">
        <span class="brand-mark"><Braces :size="23" /></span>
        <span>AgentReview<small>代码评审工作台</small></span>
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
          <button class="icon-button" aria-label="退出登录" title="退出登录" @click="logout"><LogOut :size="17" /></button>
        </div>
      </div>
    </aside>

    <div class="workspace">
      <header class="topbar">
        <div class="breadcrumb">
          <button class="icon-button mobile-menu" :aria-expanded="menuOpen" aria-label="切换导航" @click="menuOpen = !menuOpen">
            <X v-if="menuOpen" :size="22" /><Menu v-else :size="22" />
          </button>
          <Blocks :size="16" /><span>工作空间</span><span class="crumb-divider">/</span><strong>{{ route.meta.title }}</strong>
        </div>
        <RouterLink class="button button-primary top-action" to="/review"><Plus :size="17" /> 发起评审</RouterLink>
      </header>
      <main id="main" class="main-content" tabindex="-1">
        <RouterView v-slot="{ Component }"><component :is="Component" :key="route.name" /></RouterView>
      </main>
    </div>
  </div>
  </el-config-provider>
</template>
