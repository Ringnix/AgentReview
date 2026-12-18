<!--
From Uiverse.io by chase2k25 - https://uiverse.io/chase2k25/sweet-moth-39
MIT License, Copyright (c) chase2k25 (chandu.exe)
-->
<script setup>
import { computed, nextTick, ref, useId, watch } from 'vue'
import { ChevronDown } from '@lucide/vue'

const model = defineModel(String)
const props = defineProps({
  label: { type: String, required: true },
  options: { type: Array, required: true },
  placeholder: { type: String, default: '请选择' },
  showLabel: Boolean,
  disabled: Boolean,
  required: Boolean,
})
const emit = defineEmits(['change'])
const id = useId()
const trigger = ref(null)
const menu = ref(null)
const expanded = ref(false)
const active = ref(-1)
const selected = computed(() => props.options.findIndex(option => option.value === model.value))
const available = computed(() => props.options.flatMap((option, index) => option.disabled ? [] : [index]))
let search = ''
let lastKeyAt = 0

function placeMenu() {
  const rect = trigger.value.getBoundingClientRect()
  const edge = 8
  const gap = 5
  const below = window.innerHeight - rect.bottom - gap - edge
  const above = rect.top - gap - edge
  const width = Math.min(Math.max(rect.width, 180), window.innerWidth - edge * 2)
  const element = menu.value
  element.style.width = `${width}px`
  const fitsAbove = below < Math.min(element.scrollHeight + 2, 288) && above > below
  element.style.maxHeight = `${Math.max(0, Math.min(fitsAbove ? above : below, 288))}px`
  element.style.left = `${Math.max(edge, Math.min(rect.left, window.innerWidth - edge - width))}px`
  element.dataset.placement = fitsAbove ? 'above' : 'below'
  element.style.top = `${fitsAbove ? rect.top - gap - element.offsetHeight : rect.bottom + gap}px`
}

function scrollToActive() {
  const row = menu.value?.querySelector('[data-active="true"]')
  if (!row) return
  const list = menu.value
  const offset = row.getBoundingClientRect().top - list.getBoundingClientRect().top
  if (offset < 6) list.scrollTop += offset - 6
  else if (offset + row.offsetHeight > list.clientHeight - 6) {
    list.scrollTop += offset + row.offsetHeight - list.clientHeight + 6
  }
}

async function openMenu(direction = 1) {
  if (!available.value.length || props.disabled || expanded.value) return
  active.value = available.value.includes(selected.value)
    ? selected.value
    : (direction < 0 ? available.value.at(-1) : available.value[0])
  search = ''
  expanded.value = true
  menu.value.showPopover({ source: trigger.value })
  placeMenu()
  await nextTick()
  scrollToActive()
}

function closeMenu() {
  if (menu.value?.matches(':popover-open')) menu.value.hidePopover()
  expanded.value = false
}

function syncMenu(event) {
  expanded.value = event.newState === 'open'
}

function choose(index) {
  const option = props.options[index]
  if (!option || option.disabled || props.disabled) return
  if (model.value !== option.value) {
    model.value = option.value
    emit('change', option.value)
  }
  closeMenu()
  trigger.value.focus({ preventScroll: true })
}

async function onKey(event) {
  if (event.key === 'Tab' || event.key === 'Escape') {
    if (expanded.value && event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
    }
    closeMenu()
    return
  }
  const direction = event.key === 'ArrowDown' ? 1 : event.key === 'ArrowUp' ? -1 : 0
  const confirm = event.key === 'Enter' || event.key === ' '
  const boundary = event.key === 'Home' || event.key === 'End'
  const printable = event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey
  if (!direction && !confirm && !boundary && !printable) return
  event.preventDefault()
  if (!expanded.value) {
    await openMenu(direction)
    if (!expanded.value || direction || confirm) return
  }
  if (confirm) return choose(active.value)
  const items = available.value
  if (direction) {
    const position = items.indexOf(active.value) + direction
    active.value = items[Math.max(0, Math.min(items.length - 1, position))]
  } else if (boundary) {
    active.value = event.key === 'Home' ? items[0] : items.at(-1)
  } else {
    const now = Date.now()
    search = (now - lastKeyAt > 650 ? '' : search) + event.key.toLocaleLowerCase()
    lastKeyAt = now
    const match = items.find(index => props.options[index].label.toLocaleLowerCase().startsWith(search))
    if (match != null) active.value = match
  }
  await nextTick()
  scrollToActive()
}

watch(expanded, (open, _, onCleanup) => {
  if (!open) return
  const reposition = event => {
    if (event.target instanceof Node && menu.value?.contains(event.target)) return
    placeMenu()
  }
  window.addEventListener('resize', placeMenu)
  window.addEventListener('scroll', reposition, true)
  onCleanup(() => {
    window.removeEventListener('resize', placeMenu)
    window.removeEventListener('scroll', reposition, true)
  })
})
watch(() => props.disabled, disabled => { if (disabled) closeMenu() })
</script>

<template>
  <div class="glass-select" :class="{ 'glass-select-field': showLabel }">
    <span v-if="showLabel" class="glass-select-caption" @click="trigger.focus()">{{ label }}</span>
    <button
      ref="trigger" class="glass-select-trigger" type="button" role="combobox"
      :aria-label="label" :aria-expanded="expanded" :aria-controls="`${id}-options`"
      :popovertarget="`${id}-options`"
      :aria-required="required || undefined"
      :aria-activedescendant="expanded && active >= 0 ? `${id}-option-${active}` : undefined"
      :disabled="disabled || !available.length"
      @click.prevent="expanded ? closeMenu() : openMenu()" @keydown="onKey"
    >
      <span class="glass-select-value" :class="{ 'is-placeholder': selected < 0 }">
        {{ options[selected]?.label ?? placeholder }}
      </span>
      <ChevronDown class="glass-select-arrow" :size="16" aria-hidden="true" />
    </button>

    <div :id="`${id}-options`" ref="menu" popover="auto" role="listbox" :aria-label="label"
      class="glass-select-menu" :inert="!expanded" @toggle="syncMenu" @pointerdown.prevent>
      <div class="glass-select-options">
        <div v-if="active >= 0" class="glass-select-glider" :style="{ '--active-row': active }" aria-hidden="true"></div>
        <div v-for="(option, index) in options" :id="`${id}-option-${index}`" :key="option.value"
          class="glass-select-option" role="option" :aria-selected="index === selected"
          :aria-disabled="!!option.disabled" :data-active="index === active" :title="option.label"
          @pointermove="$event.pointerType === 'mouse' && !option.disabled && (active = index)" @click="choose(index)">
          <span class="glass-select-indicator" aria-hidden="true"><span>✓</span></span>
          <span class="glass-select-value">{{ option.label }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.glass-select { min-width: 0; }
.glass-select-field { display: grid; gap: 6px; }
.glass-select-caption { color: var(--ink-1); font-size: 13px; font-weight: 600; }
.glass-select-trigger {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  min-height: 40px;
  padding: 8px 11px;
  border: 1px solid var(--border);
  border-radius: var(--r-sm);
  background: var(--bg);
  color: var(--ink-1);
  text-align: start;
  font-weight: 600;
}
.glass-select-trigger:not(:disabled):hover,
.glass-select-trigger[aria-expanded="true"] { border-color: var(--focus-ring); }
.glass-select-value { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.is-placeholder, .glass-select-arrow { color: var(--ink-3); }
.glass-select-arrow { transition: transform .26s var(--motion-spring); }
[aria-expanded="true"] > .glass-select-arrow { transform: rotate(180deg); }
.glass-select-menu {
  --row-height: 43px;
  --row-gap: 5px;
  --menu-offset: -6px;
  position: fixed;
  inset: auto;
  margin: 0;
  padding: 6px;
  overflow: auto;
  overscroll-behavior: contain;
  border: 1px solid var(--border);
  border-radius: 14px;
  color: var(--ink-1);
  background: color-mix(in srgb, var(--bg) 92%, transparent);
  backdrop-filter: blur(16px);
  opacity: 0;
  transform: translateY(var(--menu-offset)) scale(.98);
  transform-origin: top center;
  transition: opacity .18s ease, transform .27s var(--motion-spring), display .18s allow-discrete, overlay .18s allow-discrete;
  box-shadow: 0 12px 32px color-mix(in srgb, var(--accent) 16%, transparent), inset 0 0 8px var(--accent-soft);
}
.glass-select-menu[data-placement="above"] { --menu-offset: 6px; transform-origin: bottom center; }
.glass-select-menu:popover-open { opacity: 1; transform: translateY(0) scale(1); }
.glass-select-menu:not(:popover-open) { pointer-events: none; }
@starting-style {
  .glass-select-menu:popover-open { opacity: 0; transform: translateY(var(--menu-offset)) scale(.98); }
}
.glass-select-options { position: relative; display: grid; gap: var(--row-gap); }
.glass-select-option {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  height: var(--row-height);
  padding: 0 10px;
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.glass-select-option[aria-disabled="true"] { opacity: .5; cursor: not-allowed; }
.glass-select-glider {
  position: absolute;
  inset: 0 0 auto;
  height: var(--row-height);
  border: 1px solid var(--border);
  border-radius: var(--r-sm);
  background: linear-gradient(135deg, var(--panel-2), var(--accent-soft));
  box-shadow: inset 0 1px color-mix(in srgb, var(--bg) 82%, transparent);
  transform: translateY(calc(var(--active-row) * (var(--row-height) + var(--row-gap))));
  transition: transform .34s var(--motion-spring);
  pointer-events: none;
}
.glass-select-indicator {
  display: grid;
  flex: 0 0 18px;
  height: 18px;
  place-items: center;
  border: 1px solid var(--focus-ring);
  border-radius: 50%;
  background: var(--bg);
  color: var(--on-accent);
  font-size: 11px;
  line-height: 1;
  transition: background .3s ease, box-shadow .3s ease;
}
.glass-select-indicator span { opacity: 0; transform: scale(0); transition: opacity .3s ease, transform .3s ease; }
[aria-selected="true"] .glass-select-indicator {
  background: var(--accent);
  box-shadow: 0 0 0 2px var(--accent-soft);
}
[aria-selected="true"] .glass-select-indicator span { opacity: 1; transform: scale(1); }
@media (prefers-reduced-motion: reduce) {
  .glass-select-menu, .glass-select-arrow, .glass-select-glider, .glass-select-indicator, .glass-select-indicator span { transition: none; }
}
</style>
