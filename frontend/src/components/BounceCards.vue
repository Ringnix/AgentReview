<!-- Adapted from React Bits Bounce Cards - https://www.reactbits.dev/components/bounce-cards -->
<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps({
  items: { type: Array, default: () => [] },
  containerWidth: { type: Number, default: 500 },
  containerHeight: { type: Number, default: 320 },
  cardSize: { type: Number, default: 200 },
  spread: { type: Number, default: 85 },
  rotation: { type: Number, default: 10 },
  arc: { type: Number, default: 0 },
  animationDelay: { type: Number, default: 0.5 },
  animationStagger: { type: Number, default: 0.06 },
  bounciness: { type: Number, default: 0.6 },
  enableHover: { type: Boolean, default: true },
  pushDistance: { type: Number, default: 160 },
  hoverScale: { type: Number, default: 1.06 },
  borderWidth: { type: Number, default: 5 },
  borderColor: { type: String, default: '#ffffff' },
  radius: { type: Number, default: 25 },
  shadow: { type: Boolean, default: true },
})

const PATTERN = [1, 0.5, -0.3, -1, 0.2, 0.75, -0.6, 0.35, -0.85, 0.1]
const clamp = (value, min, max) => Math.min(max, Math.max(min, value))

const rootRef = ref(null)
const cardRefs = ref([])
let wake = () => {}
let cleanup = () => {}

const slots = computed(() => {
  const middle = (props.items.length - 1) / 2
  const reach = Math.max(1, middle)
  return props.items.map((_, i) => {
    const offset = i - middle
    return {
      x: offset * props.spread,
      y: props.arc * (offset / reach) ** 2,
      rotate: props.rotation * PATTERN[i % PATTERN.length],
    }
  })
})

const rootStyle = computed(() => ({
  width: `${props.containerWidth}px`,
  height: `${props.containerHeight}px`,
  '--bounce-cards-size': `${Math.max(10, props.cardSize)}px`,
  '--bounce-cards-border': `${Math.max(0, props.borderWidth)}px`,
  '--bounce-cards-border-color': props.borderColor,
  '--bounce-cards-radius': `${Math.max(0, props.radius)}px`,
  '--bounce-cards-shadow': props.shadow
    ? '0 1px 2px rgba(23,23,22,.12), 0 10px 28px -6px rgba(23,23,22,.32)'
    : 'none',
  '--bounce-cards-shadow-active': props.shadow
    ? '0 2px 4px rgba(23,23,22,.14), 0 22px 44px -10px rgba(23,23,22,.42)'
    : 'none',
}))

function setCardRef(el, index) {
  cardRefs.value[index] = el
}

onMounted(() => {
  const root = rootRef.value
  if (!root) return

  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  const bodies = []
  const state = { hovered: -1, time: 0, layer: -1 }
  let raf = 0
  let last = performance.now()
  let alive = true

  const body = i => {
    if (!bodies[i]) {
      const slot = slots.value[i] ?? { x: 0, y: 0, rotate: 0 }
      bodies[i] = {
        x: slot.x, y: slot.y, rotate: slot.rotate, scale: reduce ? 1 : 0,
        vx: 0, vy: 0, vr: 0, vs: 0, born: state.time,
      }
    }
    return bodies[i]
  }

  const step = (value, velocity, target, stiffness, damping, dt) => {
    const next = velocity + ((target - value) * stiffness - velocity * damping) * dt
    return [value + next * dt, next]
  }

  const frame = now => {
    raf = 0
    if (!alive) return
    const dt = Math.min(1 / 30, Math.max(1 / 240, (now - last) / 1000))
    last = now
    state.time += dt

    const hovered = props.enableHover ? state.hovered : -1
    const popStiffness = 170
    const popDamping = 2 * (1 - 0.85 * clamp(props.bounciness, 0, 1)) * Math.sqrt(popStiffness)
    const moveStiffness = 210
    const moveDamping = 2 * (reduce ? 1 : 0.72) * Math.sqrt(moveStiffness)
    const substeps = Math.ceil(dt / (1 / 240))
    const h = dt / substeps
    const currentSlots = slots.value
    const delay = Math.max(0, props.animationDelay)
    const stagger = Math.max(0, props.animationStagger)
    const hoverScale = clamp(props.hoverScale, 0.5, 2)
    let moving = 0

    for (let i = 0; i < currentSlots.length; i++) {
      const el = cardRefs.value[i]
      if (!el) continue
      const card = body(i)
      const slot = currentSlots[i]
      const appeared = reduce || state.time - card.born >= delay + i * stagger
      let targetX = slot.x
      let targetY = slot.y
      let targetRotate = slot.rotate
      let targetScale = appeared ? 1 : 0

      if (hovered >= 0 && appeared) {
        if (i === hovered) {
          targetY = slot.y - props.cardSize * 0.04
          targetRotate = 0
          targetScale = hoverScale
        } else {
          targetX = slot.x + Math.sign(i - hovered) * props.pushDistance
        }
      }

      for (let k = 0; k < substeps; k++) {
        ;[card.x, card.vx] = step(card.x, card.vx, targetX, moveStiffness, moveDamping, h)
        ;[card.y, card.vy] = step(card.y, card.vy, targetY, moveStiffness, moveDamping, h)
        ;[card.rotate, card.vr] = step(card.rotate, card.vr, targetRotate, moveStiffness, moveDamping, h)
        if (reduce) {
          card.scale = targetScale
          card.vs = 0
        } else {
          ;[card.scale, card.vs] = step(card.scale, card.vs, targetScale, popStiffness, popDamping, h)
        }
      }

      moving +=
        Math.abs(card.vx) + Math.abs(card.vy) + Math.abs(card.vr) + Math.abs(card.vs) * 100 +
        Math.abs(targetX - card.x) + Math.abs(targetY - card.y) +
        Math.abs(targetRotate - card.rotate) + Math.abs(targetScale - card.scale) * 100 +
        (appeared ? 0 : 1)

      el.style.transform = `translate(-50%, -50%) translate3d(${card.x.toFixed(2)}px, ${card.y.toFixed(2)}px, 0) rotate(${card.rotate.toFixed(3)}deg) scale(${Math.max(0, card.scale).toFixed(4)})`
    }

    if (state.layer !== hovered) {
      state.layer = hovered
      cardRefs.value.forEach((el, i) => {
        if (!el) return
        el.style.zIndex = i === hovered ? String(currentSlots.length + 1) : String(i + 1)
        if (i === hovered) el.setAttribute('data-active', '')
        else el.removeAttribute('data-active')
      })
    }

    if (moving > 0.02) raf = requestAnimationFrame(frame)
  }

  wake = () => {
    if (raf || !alive) return
    last = performance.now()
    raf = requestAnimationFrame(frame)
  }

  const pick = event => {
    const rect = root.getBoundingClientRect()
    const px = event.clientX - rect.left - rect.width / 2
    const py = event.clientY - rect.top - rect.height / 2
    let best = -1
    let distance = Infinity
    slots.value.forEach((slot, i) => {
      const gap = Math.abs(px - slot.x)
      if (gap < distance) { distance = gap; best = i }
    })
    if (best < 0) return -1
    const slot = slots.value[best]
    const half = props.cardSize / 2
    if (Math.abs(py - slot.y) > half + 12 || distance > half + 12) return -1
    if (state.hovered >= 0 && state.hovered !== best) {
      const current = slots.value[state.hovered]
      if (current && Math.abs(px - current.x) - distance < 6) return state.hovered
    }
    return best
  }

  const onMove = event => {
    const next = pick(event)
    if (next !== state.hovered) { state.hovered = next; wake() }
  }
  const onLeave = () => {
    if (state.hovered !== -1) { state.hovered = -1; wake() }
  }
  const onFocus = event => {
    const index = cardRefs.value.indexOf(event.target)
    if (index >= 0) { state.hovered = index; wake() }
  }

  root.addEventListener('pointermove', onMove)
  root.addEventListener('pointerdown', onMove)
  root.addEventListener('pointerleave', onLeave)
  root.addEventListener('focusin', onFocus)
  root.addEventListener('focusout', onLeave)
  wake()

  cleanup = () => {
    alive = false
    cancelAnimationFrame(raf)
    root.removeEventListener('pointermove', onMove)
    root.removeEventListener('pointerdown', onMove)
    root.removeEventListener('pointerleave', onLeave)
    root.removeEventListener('focusin', onFocus)
    root.removeEventListener('focusout', onLeave)
  }
})

watch(
  () => [props.spread, props.rotation, props.arc, props.items.length],
  () => wake(),
)

onBeforeUnmount(() => cleanup())
</script>

<template>
  <div ref="rootRef" class="bounce-cards" :style="rootStyle">
    <div
      v-for="(item, index) in items"
      :key="index"
      :ref="el => setCardRef(el, index)"
      class="bounce-cards__card"
      :style="{ zIndex: index + 1 }"
      tabindex="0"
      :aria-label="item.text"
    >
      <component :is="item.icon" :size="30" />
      <span>{{ item.text }}</span>
    </div>
  </div>
</template>

<style scoped>
.bounce-cards {
  position: relative;
  max-width: 100%;
  touch-action: pan-y;
  -webkit-tap-highlight-color: transparent;
}
.bounce-cards__card {
  position: absolute;
  top: 50%;
  left: 50%;
  width: var(--bounce-cards-size);
  aspect-ratio: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  overflow: hidden;
  border: var(--bounce-cards-border) solid var(--bounce-cards-border-color);
  border-radius: var(--bounce-cards-radius);
  background: var(--bg);
  color: var(--ink-1);
  box-shadow: var(--bounce-cards-shadow);
  transform: translate(-50%, -50%) scale(0);
  transition: box-shadow .3s ease, border-color .3s ease;
  will-change: transform;
  cursor: pointer;
  user-select: none;
}
.bounce-cards__card[data-active] {
  box-shadow: var(--bounce-cards-shadow-active);
  border-color: var(--ink-3);
}
.bounce-cards__card:focus-visible {
  outline: 2px solid var(--focus-ring);
  outline-offset: 3px;
}
.bounce-cards__card svg { color: var(--ink-2); }
.bounce-cards__card span { font-size: 13px; font-weight: 700; line-height: 1.2; text-align: center; }
@media (max-width: 575px) {
  .bounce-cards__card span { font-size: 11px; }
}
</style>
