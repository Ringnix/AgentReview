import { animate } from 'motion'

export const reduceMotion = () => matchMedia('(prefers-reduced-motion: reduce)').matches
export const layoutSpring = { type: 'spring', stiffness: 390, damping: 23, mass: 0.8 }

export async function burstRow(row, count = 24) {
  const bounds = row.getBoundingClientRect()
  const squash = animate(row, { scaleX: [1, 1.035, 0.94], scaleY: [1, 0.79, 1.12] }, {
    duration: 0.14, ease: 'easeInOut',
  })
  await squash
  if (!row.isConnected) return

  const layer = document.createElement('div')
  layer.className = 'item-burst'
  layer.setAttribute('aria-hidden', 'true')
  document.body.append(layer)
  row.style.visibility = 'hidden'
  try {
    const particles = Array.from({ length: count }, (_, index) => {
      const angle = (index / count) * Math.PI * 2
      const distance = 30 + ((index * 23) % 51)
      const particle = document.createElement('span')
      particle.style.left = `${bounds.left + bounds.width / 2 + Math.cos(angle) * bounds.width * 0.37}px`
      particle.style.top = `${bounds.top + bounds.height / 2 + Math.sin(angle) * bounds.height * 0.24}px`
      particle.style.setProperty('--particle-size', `${4 + (index * 7) % 7}px`)
      layer.append(particle)
      return animate(particle, {
        x: [0, Math.cos(angle) * distance], y: [0, Math.sin(angle) * distance + 7],
        scale: [0.6, 1.2, 0], opacity: [1, 0.9, 0],
        rotate: [0, (index % 2 ? 1 : -1) * (70 + index * 4)],
      }, { duration: 0.24 + (index % 4) * 0.035, ease: 'easeOut' })
    })
    await Promise.all(particles)
  } finally {
    layer.remove()
    row.style.visibility = ''
  }
}

export function measureRows(list) {
  return new Map(Array.from(list?.children || [], row => [row.dataset.motionKey, row.getBoundingClientRect().top]))
}

export function springRows(list, previous) {
  let moved = 0
  for (const row of list?.children || []) {
    if (!previous.has(row.dataset.motionKey)) continue
    const distance = previous.get(row.dataset.motionKey) - row.getBoundingClientRect().top
    if (Math.abs(distance) < 1) continue
    const order = Math.min(moved++, 7)
    animate(row, { y: [distance, 0] }, {
      ...layoutSpring, stiffness: layoutSpring.stiffness - order * 19, delay: order * 0.023,
    })
  }
}
