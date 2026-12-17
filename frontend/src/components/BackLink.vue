<!--
From Uiverse.io by AKAspidey01 - https://uiverse.io/AKAspidey01/orange-donkey-78
MIT License, Copyright (c) AKAspidey01 (Sai Ganesh)
-->
<script setup>
import { RouterLink } from 'vue-router'

defineProps({ to: { type: String, required: true } })
</script>

<template>
  <RouterLink :to="to" class="back-link">
    <span class="back-link-arrow" aria-hidden="true">
      <svg viewBox="0 0 1024 1024" width="15" height="15" fill="currentColor">
        <path d="M224 480h640a32 32 0 1 1 0 64H224a32 32 0 0 1 0-64z" />
        <path d="m237.248 512 265.408 265.344a32 32 0 0 1-45.312 45.312l-288-288a32 32 0 0 1 0-45.312l288-288a32 32 0 1 1 45.312 45.312L237.248 512z" />
      </svg>
    </span>
    <span><slot /></span>
  </RouterLink>
</template>

<style scoped>
.back-link {
  position: relative;
  display: inline-flex;
  align-items: center;
  min-height: 28px;
  margin-bottom: 6px;
  padding: 0 9px 0 34px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--ink-1);
  font-size: 13px;
  font-weight: 650;
}

.back-link-arrow {
  position: absolute;
  inset: 3px auto 3px 3px;
  display: grid;
  width: 25%;
  min-width: 24px;
  place-items: center;
  border-radius: 7px;
  background: var(--accent);
  color: var(--on-accent);
  transition: width 500ms ease;
}

.back-link:is(:hover, :focus-visible) .back-link-arrow {
  width: calc(100% - 6px);
}
</style>
