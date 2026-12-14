<script setup>
import wordmark from '../assets/agentreview-wordmark.png'
</script>

<template>
  <span class="brand-logo">
    <img :src="wordmark" alt="AgentReview" draggable="false">
  </span>
</template>

<style scoped>
.brand-logo {
  display: block;
  position: relative;
  width: var(--brand-logo-width, 186px);
  max-width: 100%;
  aspect-ratio: 6.25;
  overflow: hidden;
}
.brand-logo img {
  position: absolute;
  top: 50%;
  left: 50%;
  display: block;
  width: 115%;
  max-width: none;
  height: auto;
  transform: translate(-50%, -50%);
}
</style>
