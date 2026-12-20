<script setup>
import { changeAgents as names, changeRisks } from '../labels'

defineProps({ finding: { type: Object, required: true }, showRisk: Boolean })
</script>

<template>
  <div class="finding-evidence">
    <strong v-if="showRisk">风险等级 {{ changeRisks[finding.risk] }}</strong>
    <p v-if="finding.sources?.length" class="muted">{{ finding.sources.map(name => names[name] || name).join('、') }}</p>
    <p>判断依据：{{ finding.reason }}</p>
    <figure v-for="(evidence, index) in finding.evidence" :key="index">
      <figcaption>
        {{ evidence.revision === 'base' ? '基准版本' : '目标版本' }}
        <code :title="evidence.commit">{{ evidence.commit.slice(0, 8) }}</code>
        <code>{{ evidence.path }}:{{ evidence.line }}</code>
        <span v-if="evidence.symbol"> · {{ evidence.symbol.name }}</span>
      </figcaption>
      <pre><code>{{ evidence.text }}</code></pre>
    </figure>
  </div>
</template>

<style scoped>
.finding-evidence { display: grid; gap: 6px; min-width: 0; overflow-wrap: anywhere; }
figure { margin: 0; min-width: 0; }
figcaption { display: flex; flex-wrap: wrap; gap: 6px; font-size: 13px; }
pre { margin: 4px 0 0; overflow: auto; padding: 8px; background: var(--panel-2); border-radius: 6px; }
</style>
