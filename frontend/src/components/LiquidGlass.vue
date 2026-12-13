<!-- Liquid Glass by Aceternity UI, adapted to Vue from the supplied source. -->
<script lang="ts">
export interface LiquidGlassProps {
  as?: 'div' | 'header'
  contentClassName?: string
  radius?: number
  bevelDepth?: number
  scale?: number
  aberration?: number
  frost?: number
  tint?: number
}
</script>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, useId, watch } from 'vue'

const props = withDefaults(defineProps<LiquidGlassProps>(), {
  as: 'div',
  bevelDepth: 14,
  scale: 48,
  aberration: 4,
  frost: .4,
  tint: .12,
})

type GlassMode = 'pending' | 'simple' | 'opaque'
type Filter = { id: string; url: string; width: number; height: number }
type DisplacementOptions = {
  width: number
  height: number
  radius: number
  bevelDepth: number
  dpr: number
}

const root = ref<HTMLElement | null>(null)
const mode = ref<GlassMode>('simple')
const filter = shallowRef<Filter | null>(null)
const instanceId = useId().replace(/[^\w-]/g, '')
let revision = 0
let timer: number | undefined
let previousMap = ''
let observer: ResizeObserver | undefined
let transparency: MediaQueryList | undefined
let disposed = false

const surfaceStyle = computed(() => ({
  borderRadius: props.radius === undefined ? undefined : `${props.radius}px`,
  '--liquid-tint': props.tint,
  '--liquid-filter': filter.value && mode.value === 'pending'
    ? `url(#${filter.value.id}) blur(0.5px) saturate(1.85) brightness(1.02)`
    : undefined,
}))

const filterRegion = computed(() => {
  if (!filter.value) return {}
  const pad = Math.ceil(props.scale + props.aberration + 4)
  const x = (pad / filter.value.width) * 100
  const y = (pad / filter.value.height) * 100
  return { x: `-${x}%`, y: `-${y}%`, width: `${100 + 2 * x}%`, height: `${100 + 2 * y}%` }
})

const channels = computed(() => [
  { name: 'red', scale: props.scale + props.aberration, matrix: '1 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 1 0' },
  { name: 'green', scale: props.scale, matrix: '0 0 0 0 0  0 1 0 0 0  0 0 0 0 0  0 0 0 1 0' },
  { name: 'blue', scale: Math.max(0, props.scale - props.aberration), matrix: '0 0 0 0 0  0 0 0 0 0  0 0 1 0 0  0 0 0 1 0' },
])

function supportsRefraction() {
  const safari = /Safari/.test(navigator.userAgent) && !/Chrome|Chromium|Edg|OPR/.test(navigator.userAgent)
  return !safari && typeof CSS !== 'undefined' && (
    CSS.supports('backdrop-filter', 'url(#liquid-test)') ||
    CSS.supports('-webkit-backdrop-filter', 'url(#liquid-test)')
  )
}

function releaseFilter() {
  const url = filter.value?.url
  filter.value = null
  if (url) void nextTick(() => URL.revokeObjectURL(url))
}

function updateMode() {
  revision++
  previousMap = ''
  mode.value = transparency?.matches ? 'opaque' : supportsRefraction() ? 'pending' : 'simple'
  if (mode.value === 'pending') queueMap()
  else releaseFilter()
}

function queueMap() {
  if (mode.value !== 'pending' || timer !== undefined) return
  // Width and radius animate together on the sticky bar. Coalesce their updates.
  timer = window.setTimeout(() => {
    timer = undefined
    void rebuildFilter()
  }, 48)
}

async function rebuildFilter() {
  const el = root.value
  if (!el || disposed || mode.value !== 'pending') return
  const width = el.offsetWidth
  const height = el.offsetHeight
  if (width <= 1 || height <= 1) return
  const maxRadius = Math.min(width, height) / 2
  const radius = Math.min(maxRadius, Math.round(props.radius ?? (
    Number.parseFloat(getComputedStyle(el).borderTopLeftRadius) || 0
  )))
  const bevelDepth = Math.min(props.bevelDepth, maxRadius)
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  const mapKey = [width, height, radius, bevelDepth, dpr, props.scale, props.aberration, props.frost].join(':')
  if (mapKey === previousMap) return
  previousMap = mapKey
  const current = ++revision
  let url: string | undefined
  try {
    url = await generateMap({ width, height, radius, bevelDepth, dpr })
    const image = new Image()
    image.src = url
    await image.decode()
    if (current !== revision || disposed) return

    const previousUrl = filter.value?.url
    filter.value = { id: `liquid-${instanceId}-${current}`, url, width, height }
    url = undefined
    if (previousUrl) void nextTick(() => URL.revokeObjectURL(previousUrl))
  } catch {
    if (current === revision && !disposed) {
      mode.value = 'simple'
      releaseFilter()
    }
  } finally {
    if (url) URL.revokeObjectURL(url)
  }
}

onMounted(() => {
  transparency = window.matchMedia('(prefers-reduced-transparency: reduce)')
  transparency.addEventListener('change', updateMode)
  updateMode()
  if (root.value && typeof ResizeObserver !== 'undefined') {
    observer = new ResizeObserver(queueMap)
    observer.observe(root.value, { box: 'border-box' })
  }
  window.addEventListener('resize', queueMap, { passive: true })
})

watch(() => [props.radius, props.bevelDepth, props.scale, props.aberration, props.frost], queueMap)

onBeforeUnmount(() => {
  disposed = true
  revision++
  observer?.disconnect()
  transparency?.removeEventListener('change', updateMode)
  window.removeEventListener('resize', queueMap)
  window.clearTimeout(timer)
  releaseFilter()
})

/** Signed distance to the rounded outline. Negative values are inside it. */
function sdRoundedBox(px: number, py: number, halfW: number, halfH: number, radius: number) {
  const qx = Math.abs(px) - halfW + radius
  const qy = Math.abs(py) - halfH + radius
  return Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - radius
}

/** Snell's-law bend along the original squircle-dome profile. */
function bendFromDepth(x: number) {
  const u = 1 - Math.min(1, Math.max(0, x))
  const denom = (1 - u ** 4) ** .75
  if (denom < 1e-6) return 0
  const incidence = Math.atan(Math.min(u ** 3 / denom, 8))
  return Math.sin(incidence - Math.asin(Math.sin(incidence) / 1.5))
}

function buildPhiTable(bevel: number) {
  const n = Math.max(1, Math.ceil(bevel))
  const phi = new Float32Array(n + 1)
  for (let d = 1; d <= n; d++) phi[d] = phi[d - 1] + bendFromDepth(d / n)
  return phi
}

function samplePhi(phi: Float32Array, depth: number) {
  const max = phi.length - 1
  if (depth <= 0) return 0
  if (depth >= max) return phi[max]
  const i = Math.floor(depth)
  const f = depth - i
  return phi[i] * (1 - f) + phi[i + 1] * f
}

function computeDisplacementData(options: DisplacementOptions) {
  const { dpr } = options
  const width = Math.max(1, Math.round(options.width * dpr))
  const height = Math.max(1, Math.round(options.height * dpr))
  const halfW = width / 2
  const halfH = height / 2
  const radius = Math.min(options.radius * dpr, halfW, halfH)
  const bevel = Math.max(1, options.bevelDepth * dpr)
  const phi = buildPhiTable(bevel)
  const field = new Float32Array(width * height)
  const data = new Uint8ClampedArray(width * height * 4)
  const lightLength = Math.hypot(.55, .85)

  for (let y = 0; y < height; y++) {
    const py = y - halfH + .5
    for (let x = 0; x < width; x++) {
      const d = sdRoundedBox(x - halfW + .5, py, halfW, halfH, radius)
      field[y * width + x] = d > 0 ? 0 : samplePhi(phi, Math.min(bevel, -d))
    }
  }

  for (let y = 0; y < height; y++) {
    const py = y - halfH + .5
    const y0 = Math.max(0, y - 1)
    const y1 = Math.min(height - 1, y + 1)
    for (let x = 0; x < width; x++) {
      const px = x - halfW + .5
      const index = (y * width + x) * 4
      const d = sdRoundedBox(px, py, halfW, halfH, radius)
      if (d > 0) {
        data[index] = data[index + 1] = data[index + 2] = 128
        continue
      }

      const x0 = Math.max(0, x - 1)
      const x1 = Math.min(width - 1, x + 1)
      const dx = (field[y * width + x1] - field[y * width + x0]) / (x1 - x0 || 1)
      const dy = (field[y1 * width + x] - field[y0 * width + x]) / (y1 - y0 || 1)
      let specular = 0
      if (d >= -bevel) {
        const gx = sdRoundedBox(px + 1, py, halfW, halfH, radius) - sdRoundedBox(px - 1, py, halfW, halfH, radius)
        const gy = sdRoundedBox(px, py + 1, halfW, halfH, radius) - sdRoundedBox(px, py - 1, halfW, halfH, radius)
        const dot = (-.55 * gx - .85 * gy) / ((Math.hypot(gx, gy) || 1) * lightLength)
        specular = (Math.max(0, dot) + Math.max(0, -dot) * .35) * (1 + d / bevel)
      }
      data[index] = 128 + Math.max(-1, Math.min(1, dx * 1.35)) * 127
      data[index + 1] = 128 + Math.max(-1, Math.min(1, dy * 1.35)) * 127
      data[index + 2] = Math.round(specular * 255)
      data[index + 3] = 255
    }
  }
  return new ImageData(data, width, height)
}

async function generateMap(options: DisplacementOptions) {
  const pixels = computeDisplacementData(options)
  const canvas = document.createElement('canvas')
  canvas.width = pixels.width
  canvas.height = pixels.height
  const context = canvas.getContext('2d')
  if (!context) throw new Error('2D canvas unavailable')
  context.putImageData(pixels, 0, 0)
  const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/png'))
  if (!blob) throw new Error('Failed to encode the liquid glass map')
  return URL.createObjectURL(blob)
}
</script>

<template>
  <component
    :is="as"
    ref="root"
    class="liquid-glass"
    :data-glass-mode="mode"
    :data-refract="mode === 'pending' && !!filter"
    :style="surfaceStyle"
    @transitionend.self="queueMap"
  >
    <svg v-if="filter" :key="filter.id" class="liquid-glass-defs" width="0" height="0" aria-hidden="true">
      <filter :id="filter.id" color-interpolation-filters="sRGB" v-bind="filterRegion">
        <feImage :href="filter.url" :width="filter.width" :height="filter.height" x="0" y="0" result="map" preserveAspectRatio="none" />
        <feDisplacementMap
          v-if="aberration <= 0"
          in="SourceGraphic" in2="map" :scale="scale" xChannelSelector="R" yChannelSelector="G" result="rgb"
        />
        <template v-else>
          <template v-for="channel in channels" :key="channel.name">
            <feDisplacementMap
              in="SourceGraphic" in2="map" :scale="channel.scale"
              xChannelSelector="R" yChannelSelector="G" :result="`disp-${channel.name}`"
            />
            <feColorMatrix :in="`disp-${channel.name}`" type="matrix" :values="channel.matrix" :result="channel.name" />
          </template>
          <feBlend in="red" in2="green" mode="screen" result="rg" />
          <feBlend in="rg" in2="blue" mode="screen" result="rgb" />
        </template>
        <feGaussianBlur in="rgb" :stdDeviation="frost" />
      </filter>
    </svg>
    <div v-if="contentClassName" :class="contentClassName"><slot /></div>
    <slot v-else />
  </component>
</template>

<style scoped>
.liquid-glass {
  position: relative;
  overflow: hidden;
  --liquid-color: 255 255 255;
  --liquid-fallback-tint: .7;
  --liquid-backdrop: var(--liquid-filter, blur(10px) saturate(1.6) brightness(1.04));
  background-color: rgb(var(--liquid-color) / var(--liquid-tint));
  -webkit-backdrop-filter: var(--liquid-backdrop);
  backdrop-filter: var(--liquid-backdrop);
}
.liquid-glass[data-glass-mode="simple"] {
  --liquid-backdrop: blur(20px) saturate(1.4);
  background-color: rgb(var(--liquid-color) / var(--liquid-fallback-tint));
}
.liquid-glass[data-glass-mode="opaque"] {
  --liquid-backdrop: none;
  background-color: rgb(var(--liquid-color));
}
.liquid-glass-defs { position: absolute; width: 0; height: 0; overflow: hidden; pointer-events: none; }
:is([data-theme="dark"], .dark) .liquid-glass {
  --liquid-color: 23 23 23;
  --liquid-fallback-tint: .6;
}
</style>
