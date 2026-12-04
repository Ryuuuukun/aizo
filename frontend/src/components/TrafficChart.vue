<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

export interface ChartPoint {
  label: string
  detail: string
  requests: number
  alerts: number
}

const props = defineProps<{ points: ChartPoint[] }>()
const mode = ref<'requests' | 'alerts'>('requests')
const plot = ref<HTMLDivElement>()
const canvas = ref<HTMLCanvasElement>()
const hovered = ref<number | null>(null)
const format = new Intl.NumberFormat('ru-RU')
const compact = new Intl.NumberFormat('ru-RU', { notation: 'compact', maximumFractionDigits: 1 })
const color = computed(() => mode.value === 'requests' ? '#4e65ec' : '#dc687d')
const values = computed(() => props.points.map(point => point[mode.value]))
const max = computed(() => {
  const peak = Math.max(0, ...values.value)
  const base = 10 ** Math.floor(Math.log10(Math.max(1, peak / 4)))
  const interval = [1, 2, 2.5, 5, 10].find(step => step * base >= peak / 4) ?? 10
  return Math.max(4, 4 * interval * base)
})
const ticks = computed(() => [max.value, max.value * 0.75, max.value / 2, max.value / 4, 0])
const labelIndices = computed(() => {
  const intervals = Math.min(5, props.points.length - 1)
  if (intervals <= 0) return [0]
  return Array.from({ length: intervals + 1 }, (_, index) => Math.round(index / intervals * (props.points.length - 1)))
})
const hoveredPoint = computed(() => hovered.value === null ? undefined : props.points[hovered.value])
const position = (index: number) => props.points.length <= 1 ? 50 : index * 100 / (props.points.length - 1)
let resize: ResizeObserver | undefined

function draw() {
  if (!canvas.value || !plot.value) return
  const { width, height } = plot.value.getBoundingClientRect()
  if (!width || !height) return
  const ratio = window.devicePixelRatio || 1
  canvas.value.width = Math.round(width * ratio)
  canvas.value.height = Math.round(height * ratio)
  const context = canvas.value.getContext('2d')
  if (!context) return
  context.scale(ratio, ratio)

  const coordinates = values.value.map((value, index) => ({
    x: position(index) / 100 * width,
    y: height - 2 - value / max.value * (height - 4),
  }))
  const first = coordinates[0]
  const last = coordinates.at(-1)
  if (!first || !last) return

  context.beginPath()
  context.moveTo(first.x, first.y)
  for (let index = 1; index < coordinates.length; index++) {
    const previous = coordinates[index - 1]!
    const next = coordinates[index]!
    const middle = (previous.x + next.x) / 2
    context.bezierCurveTo(middle, previous.y, middle, next.y, next.x, next.y)
  }
  context.lineWidth = 2.5
  context.strokeStyle = color.value
  context.stroke()

  context.lineTo(last.x, height)
  context.lineTo(first.x, height)
  context.closePath()
  const gradient = context.createLinearGradient(0, 0, 0, height)
  gradient.addColorStop(0, color.value + '3b')
  gradient.addColorStop(1, color.value + '04')
  context.fillStyle = gradient
  context.fill()

  const selected = hovered.value === null ? undefined : coordinates[hovered.value]
  const marker = selected ?? (coordinates.length === 1 ? first : undefined)
  if (selected) {
    context.beginPath()
    context.setLineDash([4, 4])
    context.moveTo(selected.x, 0)
    context.lineTo(selected.x, height)
    context.lineWidth = 1
    context.stroke()
    context.setLineDash([])
  }
  if (marker) {
    context.beginPath()
    context.arc(marker.x, marker.y, 4, 0, Math.PI * 2)
    context.fillStyle = '#fff'
    context.fill()
    context.lineWidth = 2
    context.stroke()
  }
}

function move(event: PointerEvent) {
  const bounds = plot.value?.getBoundingClientRect()
  if (!bounds || !props.points.length) return
  const offset = Math.min(bounds.width, Math.max(0, event.clientX - bounds.left))
  hovered.value = Math.round(offset / bounds.width * (props.points.length - 1))
}

function step(offset: number) {
  if (!props.points.length) return
  hovered.value = Math.max(0, Math.min(props.points.length - 1, (hovered.value ?? (offset > 0 ? -1 : props.points.length)) + offset))
}

onMounted(() => {
  resize = new ResizeObserver(draw)
  if (plot.value) resize.observe(plot.value)
  draw()
})
onUnmounted(() => resize?.disconnect())
watch(() => props.points, () => { hovered.value = null })
watch([values, hovered], draw, { flush: 'post' })
</script>

<template>
  <section class="log-card traffic-card" aria-labelledby="traffic-heading">
    <div class="card-heading">
      <div>
        <h2 id="traffic-heading">Динамика трафика</h2>
        <p>Объём запросов и сигналов во времени</p>
      </div>
      <div class="chart-switch" role="group" aria-label="Данные графика">
        <button type="button" :aria-pressed="mode === 'requests'" @click="mode = 'requests'">Запросы</button>
        <button type="button" :aria-pressed="mode === 'alerts'" @click="mode = 'alerts'">Угрозы</button>
      </div>
    </div>

    <div class="traffic-chart">
      <div class="chart-y-labels" aria-hidden="true">
        <span v-for="tick in ticks" :key="tick">{{ compact.format(tick) }}</span>
      </div>
      <div
        ref="plot" class="chart-plot" tabindex="0"
        :aria-label="`График. ${mode === 'requests' ? 'Запросы' : 'Угрозы'}. Используйте стрелки для просмотра значений.`"
        @pointermove="move" @pointerleave="hovered = null"
        @keydown.left.prevent="step(-1)" @keydown.right.prevent="step(1)" @blur="hovered = null"
      >
        <div class="chart-grid" aria-hidden="true"><span v-for="tick in ticks" :key="tick"></span></div>
        <canvas ref="canvas" aria-hidden="true"></canvas>
        <p v-if="!points.length" class="plot-empty">За этот период записей нет</p>
        <div
          v-if="hoveredPoint && hovered !== null" class="chart-tooltip" role="status"
          :style="{ left: `${Math.min(89, Math.max(11, position(hovered)))}%` }"
        >
          <span>{{ hoveredPoint.detail }}</span>
          <strong>{{ format.format(hoveredPoint[mode]) }}</strong>
        </div>
      </div>
      <div class="chart-x-labels" aria-hidden="true">
        <span v-for="index in labelIndices" :key="index" :style="{ left: `${position(index)}%` }">{{ points[index]?.label }}</span>
      </div>
    </div>

    <div class="chart-footer">
      <span><i class="legend-dot" :style="{ backgroundColor: color }"></i>{{ mode === 'requests' ? 'HTTP-запросы' : 'Подозрительные запросы' }}</span>
      <span>Время UTC</span>
    </div>
  </section>
</template>
