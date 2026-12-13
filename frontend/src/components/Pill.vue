<script setup>
defineProps({ value: String, label: String })
</script>

<template>
  <span class="pill" :data-value="value"><span class="pill-dot" />{{ label || value || '—' }}</span>
</template>
