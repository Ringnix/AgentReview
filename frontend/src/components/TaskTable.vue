<script setup>
import { ChevronRight } from '@lucide/vue'
import { dateTime, modes, number, taskStatus } from '../labels'
import Pill from './Pill.vue'

defineProps({ tasks: { type: Array, default: () => [] } })
</script>

<template>
  <div class="table-scroll">
    <table class="data-table">
      <thead><tr><th>评审任务</th><th>评审模式</th><th>状态</th><th>问题</th><th>创建时间</th><th><span class="sr-only">操作</span></th></tr></thead>
      <tbody>
        <tr v-for="task in tasks" :key="task.taskId">
          <td><RouterLink class="table-primary" :to="`/tasks/${task.taskId}`">{{ task.projectName || '评审任务' }}</RouterLink><span class="table-sub">#{{ task.taskId }}</span></td>
          <td>{{ modes[task.reviewMode] || task.reviewMode }}</td>
          <td><Pill :value="task.status" :label="taskStatus[task.status]" /></td>
          <td>{{ number(task.issueCount) }}</td>
          <td>{{ dateTime(task.createdAt) }}</td>
          <td><RouterLink class="icon-button" :to="`/tasks/${task.taskId}`" :aria-label="`查看任务 ${task.taskId}`"><ChevronRight :size="18" /></RouterLink></td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
