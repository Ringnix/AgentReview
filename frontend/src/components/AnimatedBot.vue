<!-- Bot geometry from Lucide, animated for Vue following https://animate-ui.com/docs/vue/icons/lucide-icons -->
<template>
  <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
    stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d="M12 8V4H8M2 14h2m16 0h2" />
    <rect x="4" y="8" width="16" height="12" rx="2" />
    <path class="bot-eyes" d="M9 13v2m6-2v2" />
  </svg>
</template>

<style scoped>
.bot-eyes { transform-box: fill-box; transform-origin: center; animation: bot-blink 2.8s ease-out 2; }
@keyframes bot-blink { 0%, 86%, 100% { transform: scaleY(1); } 91% { transform: scaleY(.15); } }
@media (prefers-reduced-motion: reduce) { .bot-eyes { animation: none; } }
</style>
