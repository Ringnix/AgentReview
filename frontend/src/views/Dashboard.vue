<!--
From Uiverse.io by kamehame-ha - https://uiverse.io/kamehame-ha/chilly-snake-91
MIT License, Copyright (c) kamehame-ha (kameHame HA)
-->
<script setup>
import { computed } from 'vue'
import { ArrowRight, FileWarning, FolderKanban, GitPullRequest, Plus } from '@lucide/vue'
import { api } from '../api'
import { number, severities } from '../labels'
import { useResource } from '../useResource'
import AgentMap from '../components/AgentMap.vue'
import DotGrid from '../components/DotGrid.vue'
import StateBlock from '../components/StateBlock.vue'
import TaskTable from '../components/TaskTable.vue'

const { data, pending, error, refresh } = useResource(async () => {
  const [summary, issues, trends, tasks] = await Promise.all([
    api('GET', '/dashboard/summary'),
    api('GET', '/dashboard/issues'),
    api('GET', '/dashboard/trends', null, { days: 7 }),
    api('GET', '/dashboard/tasks'),
  ])
  return { summary, issues, trends: trends.slice(-7), tasks }
})
const metrics = computed(() => [
  { title: '代码项目', value: data.value?.summary.projectCount, icon: FolderKanban, to: '/projects', color: 'violet' },
  { title: '评审任务', value: data.value?.summary.taskCount, icon: GitPullRequest, to: '/tasks', color: 'teal' },
  { title: '发现问题', value: data.value?.summary.issueCount, icon: FileWarning, to: '/results', color: 'orange' },
])
const trendMax = computed(() => Math.max(1, ...(data.value?.trends || []).map(day => day.taskCount)))
const severityRows = computed(() => Object.entries(severities).map(([key, name]) => ({
  key, name, count: data.value?.issues.bySeverity?.[key] || 0,
})))
const severityMax = computed(() => Math.max(1, ...severityRows.value.map(row => row.count)))
</script>

<template>
  <div class="page-flow">
    <header class="page-heading"><div><h1>评审工作台</h1><p>查看项目、评审进度与代码质量。</p></div></header>
    <section class="hero">
      <DotGrid base-color="#cececa" active-color="#6d6d68" :dot-size="3" :gap="14" :fade=".15" />
      <div class="hero-copy">
        <span class="spark" aria-hidden="true" />
        <h2>从源码到可追溯的问题</h2>
        <RouterLink class="button button-primary" to="/review"><Plus :size="17" /> 发起评审</RouterLink>
        <RouterLink class="hero-link" to="/projects">查看项目 <ArrowRight :size="15" /></RouterLink>
      </div>
      <AgentMap />
    </section>
    <div class="metrics-grid">
      <RouterLink v-for="metric in metrics" :key="metric.title" class="metric panel" :to="metric.to">
        <span class="metric-icon" :data-color="metric.color"><component :is="metric.icon" :size="21" /></span>
        <div><span>{{ metric.title }}</span><strong>{{ number(metric.value) }}</strong></div>
        <ArrowRight class="metric-arrow" :size="17" />
      </RouterLink>
    </div>

    <StateBlock :error="error" :busy="pending && !data" :refreshing="pending && !!data" @retry="refresh">
      <div v-if="data" class="page-flow compact-flow">
        <div class="chart-grid">
          <section class="panel chart-panel">
            <header class="panel-heading"><div><h2>评审趋势</h2><p>最近 7 天创建的评审任务</p></div><span class="chart-total">{{ number(data.tasks.successCount) }} 个已完成</span></header>
            <div class="trend-chart">
              <div v-for="day in data.trends" :key="day.date" class="trend-column" :title="`${day.date}：${day.taskCount} 个任务`">
                <div class="trend-track"><div class="trend-bar" :style="{ height: `${Math.max(3, day.taskCount / trendMax * 100)}%` }"><span v-if="day.taskCount">{{ day.taskCount }}</span></div></div>
                <span>{{ day.date.slice(5).replace('-', '/') }}</span>
              </div>
            </div>
          </section>
          <section class="panel chart-panel">
            <header class="panel-heading"><div><h2>问题分布</h2><p>按严重程度统计</p></div></header>
            <div class="severity-chart">
              <div v-for="row in severityRows" :key="row.key" class="severity-row" :data-value="row.key">
                <span><i />{{ row.name }}</span><div class="severity-track"><div :style="{ width: `${row.count / severityMax * 100}%` }" /></div><strong>{{ row.count }}</strong>
              </div>
            </div>
          </section>
        </div>
        <section class="panel table-panel">
          <header class="panel-heading"><div><h2>近期任务</h2><p>查看最新评审与处理状态</p></div><RouterLink class="button button-outline" to="/tasks">查看全部 <ArrowRight :size="15" /></RouterLink></header>
          <TaskTable v-if="data.summary.recentTasks.length" :tasks="data.summary.recentTasks" />
          <StateBlock v-else empty message="还没有评审任务"><template #empty><RouterLink class="text-button" to="/review">创建第一条评审</RouterLink></template></StateBlock>
        </section>
      </div>
    </StateBlock>
  </div>
</template>

<style scoped>
@media (hover: hover) and (prefers-reduced-motion: no-preference) {
  .metrics-grid { overflow: visible; }
  .metric {
    position: relative;
    transition: transform .4s, filter .4s;
  }
  .metric:first-child { border-radius: calc(var(--r) - 1px) 0 0 calc(var(--r) - 1px); }
  .metric:last-child { border-radius: 0 calc(var(--r) - 1px) calc(var(--r) - 1px) 0; }
  .metric:hover { z-index: 1; transform: scale(1.1); }
  .metrics-grid:has(> .metric:hover) > .metric:not(:hover) {
    filter: blur(10px);
    transform: scale(.9);
  }
}

@media (max-width: 575px) and (hover: hover) and (prefers-reduced-motion: no-preference) {
  .metric:first-child { border-radius: calc(var(--r) - 1px) calc(var(--r) - 1px) 0 0; }
  .metric:last-child { border-radius: 0 0 calc(var(--r) - 1px) calc(var(--r) - 1px); }
  .metric:hover { transform: scale(1.03); }
}
</style>
