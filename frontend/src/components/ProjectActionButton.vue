<!--
From Uiverse.io by vinodjangid07 - https://uiverse.io/vinodjangid07/smart-emu-83
MIT License, Copyright (c) vinodjangid07 (Vinod Jangid)
From Uiverse.io by aaronross1 - https://uiverse.io/aaronross1/kind-bobcat-81
MIT License, Copyright (c) aaronross1
-->
<script setup>
defineProps({ destructive: Boolean, label: String, disabled: Boolean })
</script>

<template>
  <button type="button" class="project-action" :class="{ 'project-action-delete': destructive, 'project-action-labeled': label }"
    :disabled="disabled" :aria-label="label || (destructive ? '删除' : '编辑')">
    <span class="project-action-text" aria-hidden="true">{{ label || (destructive ? '删除' : '编辑') }}</span>
    <svg v-if="destructive" viewBox="0 0 448 512" aria-hidden="true">
      <path d="M135.2 17.7L128 32H32C14.3 32 0 46.3 0 64S14.3 96 32 96H416c17.7 0 32-14.3 32-32s-14.3-32-32-32H320l-7.2-14.3C307.4 6.8 296.3 0 284.2 0H163.8c-12.1 0-23.2 6.8-28.6 17.7zM416 128H32L53.2 467c1.6 25.3 22.6 45 47.9 45H346.9c25.3 0 46.3-19.7 47.9-45L416 128z" />
    </svg>
    <svg v-else viewBox="0 0 512 512" aria-hidden="true">
      <path d="M410.3 231l11.3-11.3-33.9-33.9-62.1-62.1L291.7 89.8l-11.3 11.3-22.6 22.6L58.6 322.9c-10.4 10.4-18 23.3-22.2 37.4L1 480.7c-2.5 8.4-.2 17.5 6.1 23.7s15.3 8.5 23.7 6.1l120.3-35.4c14.1-4.2 27-11.8 37.4-22.2L387.7 253.7 410.3 231zM160 399.4l-9.1 22.7c-4 3.1-8.5 5.4-13.3 6.9L59.4 452l23-78.1c1.4-4.9 3.8-9.4 6.9-13.3l22.7-9.1v32c0 8.8 7.2 16 16 16h32zM362.7 18.7L348.3 33.2 325.7 55.8 314.3 67.1l33.9 33.9 62.1 62.1 33.9 33.9 11.3-11.3 22.6-22.6 14.5-14.5c25-25 25-65.5 0-90.5L453.3 18.7c-25-25-65.5-25-90.5 0zm-47.4 168l-144 144c-6.2 6.2-16.4 6.2-22.6 0s-6.2-16.4 0-22.6l144-144c6.2-6.2 16.4-6.2 22.6 0s6.2 16.4 0 22.6z" />
    </svg>
  </button>
</template>

<style scoped>
.project-action {
  --action-width: 100px;
  position: relative;
  display: grid;
  place-items: center;
  flex: none;
  width: 42px;
  height: 42px;
  padding: 0;
  overflow: hidden;
  border: 0;
  border-radius: 999px;
  background: var(--accent);
  color: var(--on-accent);
  box-shadow: 0 3px 14px var(--focus-ring);
  transition: width .3s ease, background .3s ease;
}
.project-action-delete { --action-width: 110px; background: var(--high); }
.project-action svg { width: 15px; height: 15px; fill: currentColor; transition: transform .3s ease; }
.project-action-text {
  position: absolute;
  font-size: 13px;
  font-weight: 650;
  opacity: 0;
  transform: translateY(-22px);
  transition: opacity .24s ease, transform .3s ease;
}
.project-action:not(:disabled):is(:hover, :focus-visible) { width: var(--action-width); background: var(--accent-hover); }
.project-action:not(.project-action-delete):is(:hover, :focus-visible) .project-action-text { opacity: 1; transform: translateX(-12px); }
.project-action:not(.project-action-delete):is(:hover, :focus-visible) svg { transform: translateX(18px) rotate(360deg); }
.project-action-delete:not(:disabled):is(:hover, :focus-visible) { background: color-mix(in srgb, var(--high) 86%, black); }
.project-action-delete:not(:disabled):is(:hover, :focus-visible) .project-action-text { opacity: 1; transform: translateY(-3px); }
.project-action-delete:not(:disabled):is(:hover, :focus-visible) svg { transform: translateY(24px) scale(2); }
.project-action-labeled {
  display: inline-flex;
  flex-direction: row-reverse;
  justify-content: center;
  gap: 8px;
  width: auto;
  height: var(--project-action-height, 42px);
  padding-inline: 16px;
  white-space: nowrap;
}
.project-action-labeled:not(:disabled):is(:hover, :focus-visible) { width: auto; }
.project-action-labeled .project-action-text,
.project-action-labeled:not(:disabled):is(:hover, :focus-visible) .project-action-text {
  position: static;
  opacity: 1;
  transform: none;
}
.project-action-labeled:not(:disabled):is(:hover, :focus-visible) svg { transform: none; }
@media (prefers-reduced-motion: reduce) {
  .project-action, .project-action svg, .project-action-text { transition: none; }
}
</style>
