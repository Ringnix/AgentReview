<script setup>
import { Bug, Gauge, Layers3, ShieldCheck } from '@lucide/vue'
import BounceCards from './BounceCards.vue'

const nodes = [
  { text: '功能缺陷', icon: Bug },
  { text: '安全风险', icon: ShieldCheck },
  { text: '性能问题', icon: Gauge },
  { text: '代码质量', icon: Layers3 },
]
</script>

<template>
  <BounceCards
    :items="nodes"
    :container-width="380"
    :container-height="250"
    :card-size="150"
    :spread="72"
    :rotation="10"
    :arc="0"
    :push-distance="160"
    :hover-scale="1.06"
    :bounciness="0.6"
    :animation-delay="0.5"
    :animation-stagger="0.06"
    :border-width="5"
    border-color="#ffffff"
    :radius="25"
    :shadow="true"
    :enable-hover="true"
    aria-label="四个评审维度"
  />
</template>
