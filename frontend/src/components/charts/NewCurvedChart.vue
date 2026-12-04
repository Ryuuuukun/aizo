<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { VisLine, VisAxis, VisXYContainer } from '@unovis/vue'
import { CurveType } from '@unovis/ts'
import {
  ChartContainer, ChartCrosshair, ChartTooltip, ChartTooltipContent,
  componentToString, type ChartConfig,
} from '@/components/ui/chart'

export interface Series {
  key: string
  label: string
  color?: string
}

export interface Point {
  x?: number
  t?: number
  [key: string]: unknown
}

export interface TimedEvent {
  t: number
  [key: string]: number
}

const props = withDefaults(defineProps<{
  title: string
  series: Series[]
  /** Отсортированные по полю t (мс) события для подсчёта в интервалах */
  events: TimedEvent[]
  /** Начальная дата/время окна (timestamp в мс) */
  startTime: number
  xLabel?: string
  yLabel?: string
  yDomain?: [number, number]
  paused?: boolean
  /** Длина окна в секундах (по умолчанию 60) */
  windowSize?: number
  /** Количество интервалов в окне (по умолчанию 12) */
  bins?: number
  /** Скорость прокрутки: секунд данных за 1 секунду реального времени */
  speed?: number
}>(), {
  xLabel: 'Время (UTC)',
  yLabel: 'Запросы',
  paused: false,
  windowSize: 60,
  bins: 12,
  speed: 1,
})

const buffer = ref<Point[]>([])
const imperativePaused = ref(false)
const currentEndMs = ref(0)

let timerId: number | undefined
let lastUpdateTime: number | undefined

const isPaused = computed(() => props.paused || imperativePaused.value)
const safeWindow = computed(() => Math.max(1, props.windowSize))
const safeBins = computed(() => Math.max(1, Math.floor(props.bins)))
const binWidthMs = computed(() => (safeWindow.value * 1000) / safeBins.value)
const safeSpeed = computed(() => Math.max(0, props.speed))

const xDomain = computed<[number, number]>(() => [0, safeWindow.value])
const computedYDomain = computed<[number, number]>(() => {
  if (props.yDomain) return props.yDomain
  let maxVal = 5
  for (const p of buffer.value) {
    for (const s of props.series) {
      const v = Number(p[s.key] ?? 0)
      if (v > maxVal) maxVal = v
    }
  }
  return [0, Math.ceil(maxVal * 1.15)]
})

function lowerBound(events: TimedEvent[], targetMs: number): number {
  let lo = 0
  let hi = events.length
  while (lo < hi) {
    const mid = (lo + hi) >>> 1
    if (events[mid]!.t < targetMs) lo = mid + 1
    else hi = mid
  }
  return lo
}

function recomputeBins() {
  const windowMs = safeWindow.value * 1000
  const bw = binWidthMs.value
  const windowStartMs = currentEndMs.value - windowMs

  // +1 интервал слева и справа, чтобы линия плавно уходила за левый край и появлялась справа
  const firstK = Math.floor(windowStartMs / bw) - 1
  const lastK = Math.ceil(currentEndMs.value / bw)

  const events = props.events
  const series = props.series
  const result: Point[] = []

  let idx = lowerBound(events, firstK * bw)

  for (let k = firstK; k <= lastK; k++) {
    const binStart = k * bw
    const binEnd = (k + 1) * bw
    const binCenter = binStart + bw / 2
    const screenX = (binCenter - windowStartMs) / 1000

    const point: Point = { x: screenX, t: binCenter }
    for (const s of series) {
      point[s.key] = 0
    }

    while (idx < events.length && events[idx]!.t < binEnd) {
      const ev = events[idx]!
      if (ev.t >= binStart) {
        for (const s of series) {
          const val = ev[s.key]
          if (typeof val === 'number' && Number.isFinite(val)) {
            point[s.key] = (point[s.key] as number) + val
          }
        }
      }
      idx++
    }

    result.push(point)
  }

  buffer.value = result
}

function resetToStart() {
  currentEndMs.value = props.startTime + safeWindow.value * 1000
  lastUpdateTime = undefined
  recomputeBins()
}

function advanceWindow() {
  if (isPaused.value) {
    lastUpdateTime = undefined
    return
  }

  const now = performance.now()
  if (lastUpdateTime !== undefined && safeSpeed.value > 0) {
    const dtSec = Math.min(0.25, Math.max(0, now - lastUpdateTime) / 1000)
    if (dtSec > 0) {
      currentEndMs.value += dtSec * safeSpeed.value * 1000
      recomputeBins()
    }
  }

  lastUpdateTime = now
}

function startLoop() {
  stopLoop()
  if (!isPaused.value) {
    lastUpdateTime = performance.now()
    timerId = window.setInterval(advanceWindow, 50)
  }
}

function stopLoop() {
  if (timerId !== undefined) {
    window.clearInterval(timerId)
    timerId = undefined
  }
  lastUpdateTime = undefined
}

watch(() => props.startTime, resetToStart)
watch([safeWindow, safeBins, () => props.events], recomputeBins)
watch(isPaused, (paused) => {
  if (paused) stopLoop()
  else startLoop()
})

onMounted(() => {
  resetToStart()
  if (!isPaused.value) startLoop()
})

onUnmounted(stopLoop)

const fallbackColors = [
  'var(--chart-1)', 'var(--chart-2)', 'var(--chart-3)',
  'var(--chart-4)', 'var(--chart-5)',
]

const chartConfig = computed<ChartConfig>(() =>
  Object.fromEntries(
    props.series.map((s, i) => [
      s.key,
      {
        label: s.label,
        color: s.color ?? fallbackColors[i % fallbackColors.length],
      },
    ]),
  ) satisfies ChartConfig,
)

const tooltipTemplate = computed(() =>
  componentToString(chartConfig.value, ChartTooltipContent),
)

const x = (d: Point) => d.x as number

const yAccessor = (key: string) => (d: Point) => {
  const n = Number(d[key] ?? 0)
  return Number.isFinite(n) ? n : 0
}

const timeFormatter = new Intl.DateTimeFormat('ru-RU', {
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  timeZone: 'UTC',
})

const tickFormatX = (v: number) => {
  const windowStartMs = currentEndMs.value - safeWindow.value * 1000
  const absoluteMs = windowStartMs + v * 1000
  if (!Number.isFinite(absoluteMs)) return ''
  return timeFormatter.format(absoluteMs)
}

defineExpose({
  pause: () => {
    imperativePaused.value = true
    stopLoop()
  },
  resume: () => {
    imperativePaused.value = false
    startLoop()
  },
  reset: resetToStart,
  getBins: () => buffer.value.slice(),
})
</script>

<template>
  <div class="w-full">
    <h3 class="text-lg font-semibold leading-none tracking-tight mb-4">
      {{ title }}
    </h3>

    <ChartContainer
      :config="chartConfig"
      class="min-h-[240px] w-full"
      role="img"
      :aria-label="`График: ${title}`"
    >
      <VisXYContainer
        :data="buffer"
        :x-domain="xDomain"
        :y-domain="computedYDomain"
        :duration="0"
      >
        <VisLine
          v-for="s in series"
          :key="s.key"
          :x="x"
          :y="yAccessor(s.key)"
          :color="chartConfig[s.key].color"
          :curve-type="CurveType.Linear"
          :duration="0"
        />

        <VisAxis
          type="x"
          :label="xLabel"
          :tick-format="tickFormatX"
          :num-ticks="6"
          :duration="0"
        />

        <VisAxis type="y" :label="yLabel" :duration="0" />

        <ChartCrosshair :template="tooltipTemplate" />
        <ChartTooltip :template="tooltipTemplate" />
      </VisXYContainer>
    </ChartContainer>
  </div>
</template>