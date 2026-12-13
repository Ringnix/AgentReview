<script setup>
import { Braces, Bug, Gauge, Layers3, ShieldCheck } from '@lucide/vue'
const nodes = [
  { text: '功能缺陷', icon: Bug, color: 'lilac' },
  { text: '安全风险', icon: ShieldCheck, color: 'mint' },
  { text: '性能问题', icon: Gauge, color: 'amber' },
  { text: '代码质量', icon: Layers3, color: 'blue' },
]
</script>

<template>
  <div class="agent-map" aria-label="代码同时交给四个维度进行评审">
    <div class="map-source"><Braces :size="30" /><span>Java 源码</span></div>
    <div class="map-branches">
      <div v-for="node in nodes" :key="node.text" class="map-row">
        <span class="map-line" />
        <div class="map-node" :data-color="node.color"><component :is="node.icon" :size="17" /><span>{{ node.text }}</span></div>
      </div>
    </div>
  </div>
</template>
