<!--
From Uiverse.io by gharsh11032000 - https://uiverse.io/gharsh11032000/loud-chicken-53
MIT License, Copyright (c) gharsh11032000 (Harsh Gupta)
-->
<script setup>
import githubMark from '../assets/github-mark.svg'
</script>

<template>
  <a class="github-button" href="https://github.com/Ringnix/AgentReview" target="_blank" rel="noopener noreferrer">
    <span class="github-icon" aria-hidden="true">
      <img class="github-icon-out" :src="githubMark" alt="">
      <img class="github-icon-in" :src="githubMark" alt="">
    </span>
    <span class="github-text">MyGithub</span>
    <span class="github-fill" aria-hidden="true" />
  </a>
</template>

<style scoped>
.github-button {
  --github-fill: #e1edc8;
  --github-ease: cubic-bezier(.23, 1, .32, 1);
  position: relative;
  isolation: isolate;
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 7px;
  min-height: 36px;
  padding: 6px 13px;
  overflow: hidden;
  border: 1px solid #a8b58f;
  border-radius: 100px;
  color: var(--github-ink, #24292e);
  white-space: nowrap;
  font-size: 13px;
  font-weight: 650;
  transition: border-radius .6s var(--github-ease), box-shadow .6s var(--github-ease), scale .6s var(--github-ease);
}
.github-icon {
  position: relative;
  width: 17px;
  height: 17px;
}
.github-icon img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  filter: var(--github-mark-filter, none);
  transition: transform .8s var(--github-ease), opacity .35s;
}
.github-icon-in { transform: translateX(-28px); opacity: 0; }
.github-text { transition: transform .8s var(--github-ease); }
.github-fill {
  position: absolute;
  z-index: -1;
  top: 50%;
  left: 50%;
  width: 20px;
  height: 20px;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  background: var(--github-fill);
  opacity: 0;
  transition: width .8s var(--github-ease), height .8s var(--github-ease), opacity .8s var(--github-ease);
}
.github-button:is(:hover, :focus-visible) { border-radius: 12px; color: #24292e; }
.github-button:is(:hover, :focus-visible) .github-icon img { filter: none; }
.github-button:is(:hover, :focus-visible) .github-icon-out { transform: translateX(25px); opacity: 0; }
.github-button:is(:hover, :focus-visible) .github-icon-in { transform: translateX(0); opacity: 1; }
.github-button:is(:hover, :focus-visible) .github-text { transform: translateX(3px); }
.github-button:is(:hover, :focus-visible) .github-fill { width: 220px; height: 220px; opacity: 1; }
.github-button:active { scale: .95; box-shadow: 0 0 0 4px var(--github-fill); }

@media (prefers-reduced-motion: reduce) {
  .github-button, .github-icon img, .github-text, .github-fill { transition: none; }
}
</style>
