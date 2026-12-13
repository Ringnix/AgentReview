import { createApp, watch } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import { ElConfigProvider, ElDialog, ElDrawer, ElPagination, ElProgress } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import '@fontsource-variable/inter'
import './styles.css'
import App from './App.vue'
import { token } from './api'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('./views/Login.vue'), meta: { public: true, title: '登录' } },
    { path: '/', name: 'dashboard', component: () => import('./views/Dashboard.vue'), meta: { title: '工作台' } },
    { path: '/projects/:id?', name: 'projects', component: () => import('./views/Projects.vue'), meta: { title: '项目管理' } },
    { path: '/review', name: 'review', component: () => import('./views/NewReview.vue'), meta: { title: '发起评审' } },
    { path: '/tasks/:id?', name: 'tasks', component: () => import('./views/Tasks.vue'), meta: { title: '任务中心' } },
    { path: '/results/:id?', name: 'results', component: () => import('./views/Results.vue'), meta: { title: '评审结果' } },
    { path: '/reports/:id?', name: 'reports', component: () => import('./views/Reports.vue'), meta: { title: '报告与历史' } },
    { path: '/settings', name: 'settings', component: () => import('./views/Settings.vue'), meta: { title: '系统设置' } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(to => {
  if (!to.meta.public && !token.value) return { name: 'login', query: { next: to.fullPath } }
  if (to.meta.public && token.value) return { name: 'dashboard' }
})
router.afterEach(to => { document.title = `${to.meta.title} | AgentReview` })
watch(token, value => {
  const route = router.currentRoute.value
  if (!value && !route.meta.public) router.replace({ name: 'login', query: { next: route.fullPath } })
})

const app = createApp(App, { locale: zhCn })
for (const component of [ElConfigProvider, ElDialog, ElDrawer, ElPagination, ElProgress]) {
  app.use(component)
}
app.use(router).mount('#app')
