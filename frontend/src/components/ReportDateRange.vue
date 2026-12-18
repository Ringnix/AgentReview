<!-- Vue adaptation of https://coss.com/ui/r/p-calendar-3.json -->
<script setup>
import { computed, nextTick, ref, useId } from 'vue'
import { CalendarDays, ChevronLeft, ChevronRight } from '@lucide/vue'

const from = defineModel('from', { type: String, default: '' })
const to = defineModel('to', { type: String, default: '' })
const id = useId()
const panel = ref(null)
const trigger = ref(null)
const visible = ref(false)
const choosingEnd = ref(false)
const month = ref(new Date())
const weekdays = ['日', '一', '二', '三', '四', '五', '六']
const dateKey = date => [date.getFullYear(), date.getMonth() + 1, date.getDate()]
  .map((value, i) => String(value).padStart(i ? 2 : 4, '0')).join('-')
const today = dateKey(new Date())
const monthLabel = computed(() => new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long' }).format(month.value))
const days = computed(() => {
  const year = month.value.getFullYear(), current = month.value.getMonth()
  const first = new Date(year, current, 1).getDay()
  return Array.from({ length: 42 }, (_, index) => {
    const date = new Date(year, current, index - first + 1)
    return { key: dateKey(date), number: date.getDate(), outside: date.getMonth() !== current }
  })
})

function moveMonth(amount) {
  month.value = new Date(month.value.getFullYear(), month.value.getMonth() + amount, 1)
}

async function open() {
  if (panel.value.matches(':popover-open')) return close()
  month.value = from.value ? new Date(from.value + 'T12:00:00') : new Date()
  choosingEnd.value = Boolean(from.value && !to.value)
  panel.value.showPopover({ source: trigger.value })
  const rect = trigger.value.getBoundingClientRect()
  const left = Math.max(8, Math.min(rect.left, window.innerWidth - panel.value.offsetWidth - 8))
  const above = innerHeight - rect.bottom <= panel.value.offsetHeight + 10
  panel.value.style.left = left + 'px'
  panel.value.style.top = (above ? Math.max(8, rect.top - panel.value.offsetHeight - 6) : rect.bottom + 6) + 'px'
  panel.value.dataset.placement = above ? 'above' : 'below'
  panel.value.style.setProperty('--calendar-origin-x', (rect.left + rect.width / 2 - left) + 'px')
  await nextTick()
  panel.value.querySelector(`[data-day="${from.value || today}"]`)?.focus({ preventScroll: true })
}
function close() {
  panel.value.hidePopover()
  trigger.value.focus({ preventScroll: true })
}
function select(day) {
  if (!choosingEnd.value) {
    from.value = day
    to.value = ''
    choosingEnd.value = true
    return
  }
  if (day < from.value) {
    to.value = from.value
    from.value = day
  } else to.value = day
  choosingEnd.value = false
  close()
}
async function navigateDay(event, day) {
  const delta = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 }[event.key]
  if (!delta) return
  event.preventDefault()
  const date = new Date(day + 'T12:00:00')
  date.setDate(date.getDate() + delta)
  if (date.getMonth() !== month.value.getMonth()) month.value = date
  await nextTick()
  panel.value.querySelector(`[data-day="${dateKey(date)}"]`)?.focus()
}
function clear() {
  from.value = ''
  to.value = ''
  choosingEnd.value = false
}
</script>

<template>
  <div class="report-date-range">
    <button ref="trigger" type="button" class="calendar-trigger" :popovertarget="id" aria-haspopup="dialog"
      :aria-expanded="visible" :aria-controls="id" @click.prevent="open">
      <CalendarDays :size="16" aria-hidden="true" />
      {{ from ? from + (to ? ' 至 ' + to : ' 至…') : '选择日期范围' }}
    </button>
    <div :id="id" ref="panel" class="calendar-panel" popover="auto" role="dialog" aria-label="选择日期范围"
      @toggle="visible = $event.newState === 'open'">
      <div class="calendar-heading">
        <button type="button" aria-label="上个月" @click="moveMonth(-1)"><ChevronLeft :size="16" /></button>
        <strong aria-live="polite">{{ monthLabel }}</strong>
        <button type="button" aria-label="下个月" @click="moveMonth(1)"><ChevronRight :size="16" /></button>
      </div>
      <div class="calendar-grid">
        <span v-for="day in weekdays" :key="day" class="calendar-weekday">{{ day }}</span>
        <button v-for="day in days" :key="day.key" type="button" :data-day="day.key"
          :aria-label="day.key" :aria-current="day.key === today ? 'date' : undefined"
          :aria-pressed="day.key === from || day.key === to"
          :class="{ outside: day.outside, 'in-range': to && day.key > from && day.key < to }"
          @click="select(day.key)" @keydown="navigateDay($event, day.key)">{{ day.number }}</button>
      </div>
      <div class="calendar-footer">
        <span aria-live="polite">{{ choosingEnd ? '选择结束日期' : '选择开始日期' }}</span>
        <button type="button" class="text-button" @click="clear">清除</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.report-date-range { display: grid; gap: 5px; color: var(--ink-3); font-size: 11px; }
.calendar-trigger { display: flex; align-items: center; gap: 8px; min-height: var(--search-control-height); padding: 8px 11px; border: 1px solid var(--border); border-radius: var(--r-sm); background: var(--bg); color: var(--ink-1); font-size: 13px; }
.calendar-panel { position: fixed; inset: auto; margin: 0; width: min(300px, calc(100vw - 16px)); max-height: calc(100dvh - 16px); overflow: auto; padding: 13px; color: var(--ink-1); background: var(--bg); border: 1px solid var(--border); border-radius: 14px; box-shadow: 0 12px 32px var(--focus-ring); }
.calendar-panel {
  opacity: 0;
  transform: translateY(var(--calendar-offset, -5px)) scale(.98);
  transform-origin: var(--calendar-origin-x, 50%) var(--calendar-origin-y, top);
  transition: opacity .18s ease, transform .27s var(--motion-spring), display .18s allow-discrete, overlay .18s allow-discrete;
}
.calendar-panel[data-placement="above"] { --calendar-offset: 5px; --calendar-origin-y: bottom; }
.calendar-panel:popover-open { opacity: 1; transform: none; }
.calendar-panel:not(:popover-open) { pointer-events: none; }
@starting-style {
  .calendar-panel[data-placement="above"] { --calendar-offset: 5px; --calendar-origin-y: bottom; }
.calendar-panel:popover-open { opacity: 0; transform: translateY(var(--calendar-offset, -5px)) scale(.98); }
}
.calendar-heading, .calendar-footer { display: flex; align-items: center; justify-content: space-between; }
.calendar-heading { margin-bottom: 7px; }
.calendar-grid { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); align-items: center; text-align: center; }
.calendar-weekday { color: var(--ink-3); padding-block: 4px; }
.calendar-heading button, .calendar-grid button { display: grid; place-items: center; min-height: 32px; border: 0; padding: 0; border-radius: 7px; background: transparent; color: inherit; }
.calendar-heading button { width: 32px; border: 1px solid var(--border); }
.calendar-grid .outside { color: var(--ink-3); }
.calendar-grid .in-range { background: var(--panel-2); border-radius: 0; }
.calendar-grid [aria-current="date"] { box-shadow: inset 0 0 0 1px var(--focus-ring); }
.calendar-grid [aria-pressed="true"] { background: var(--accent); color: var(--on-accent); }
.calendar-heading button:hover, .calendar-grid button:hover:not([aria-pressed="true"]) { background: var(--accent-soft); }
.calendar-footer { padding-top: 8px; color: var(--ink-3); }
</style>
