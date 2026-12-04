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

type FetchPoint = () => Point | Point[] | Promise<Point | Point[]>

const props = withDefaults(defineProps<{
  title: string
  series: Series[]
  xLabel?: string
  yLabel?: string
  data?: Point[]
  fetchPoint?: FetchPoint
  interval?: number
  paused?: boolean
  /** Длина окна в единицах X (по умолчанию 60) */
  windowSize?: number
  /** На сколько интервалов разбито окно (по умолчанию 12) */
  bins?: number
  /** Скорость окна в долях ширины интервала за один тик (по умолчанию 1) */
  speed?: number
}>(), {
  xLabel: 'Время',
  yLabel: 'Количество',
  interval: 1000,
  paused: false,
  windowSize: 60,
  bins: 12,
  speed: 1,
})

const buffer = ref<Point[]>([])
const rawPoints = ref<Point[]>([])
const now = ref(0)
let timer: number | undefined
let fetching = false
let destroyed = false

const imperativePaused = ref(false)

const isLive = computed(() => typeof props.fetchPoint === 'function')
const isPaused = computed(() => props.paused || imperativePaused.value)

const safeInterval = computed(() => Math.max(50, props.interval))
const safeWindow = computed(() => Math.max(1, props.windowSize))
const safeBins = computed(() => Math.max(1, Math.floor(props.bins)))
const safeBinWidth = computed(() => safeWindow.value / safeBins.value)
const safeSpeedCoeff = computed(() => Math.max(0, props.speed))
const effectiveSpeed = computed(() => safeSpeedCoeff.value * safeBinWidth.value)

const normalizePoint = (p: Point, defaultX: number): Point =>
  Number.isFinite(p.x) ? { ...p } : { ...p, x: defaultX }

const recomputeBins = () => {
  const W = safeWindow.value
  const bw = safeBinWidth.value
  const startTime = now.value - W
  const firstK = Math.floor(startTime / bw)
  const lastK = Math.floor(now.value / bw)

  if (lastK < firstK) {
    buffer.value = []
    return
  }

  const pts = rawPoints.value
  const result: Point[] = []

  for (let k = firstK; k <= lastK; k++) {
    const binStart = k * bw
    const binEnd = (k + 1) * bw
    const lo = Math.max(binStart, startTime)
    const hi = Math.min(binEnd, now.value)

    const inBin = pts.filter(p => {
      const px = p.x as number
      return px >= lo && px < hi
    })

    const screenX = binStart + bw / 2 - startTime
    const point: Point = { x: screenX, t: binStart + bw / 2 }

    for (const s of props.series) {
      let count = 0
      for (const p of inBin) {
        if (Number.isFinite(Number(p[s.key]))) count++
      }
      point[s.key] = count
    }

    result.push(point)
  }

  buffer.value = result
}

const syncControlled = () => {
  if (!props.data || isLive.value) return
  rawPoints.value = props.data.map(p => normalizePoint(p, 0))
  const maxX = rawPoints.value.reduce((m, p) => Math.max(m, p.x as number), 0)
  now.value = maxX
  recomputeBins()
}

watch(() => props.data, () => syncControlled(), { immediate: true, deep: true })
watch(isLive, (live) => { if (!live) syncControlled() })
watch([safeWindow, safeBins], () => {
  if (rawPoints.value.length) recomputeBins()
})

const tick = async () => {
  if (!props.fetchPoint || isPaused.value || fetching || destroyed) return
  fetching = true
  try {
    now.value += effectiveSpeed.value
    const result = await props.fetchPoint()
    if (isPaused.value || destroyed) return
    const arr = Array.isArray(result) ? result : [result]
    const newPts = arr.map(p => normalizePoint(p, now.value))
    rawPoints.value = [...rawPoints.value, ...newPts]
    const cutoff = now.value - safeWindow.value - safeBinWidth.value * 2
    rawPoints.value = rawPoints.value.filter(p => (p.x as number) >= cutoff)
    recomputeBins()
  } catch (err) {
    console.error('[LineChart] fetchPoint error:', err)
  } finally {
    fetching = false
  }
}

const startTimer = () => {
  stopTimer()
  if (isLive.value && !isPaused.value) {
    timer = window.setInterval(tick, safeInterval.value)
  }
}

const stopTimer = () => {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

watch([() => props.fetchPoint, () => props.interval], () => {
  if (isLive.value && !isPaused.value) startTimer()
})

watch(isPaused, (paused) => {
  if (paused) stopTimer()
  else startTimer()
})

onMounted(() => {
  destroyed = false
  if (isLive.value) {
    if (now.value === 0) now.value = safeWindow.value
    if (!isPaused.value) {
      tick()
      startTimer()
    }
  }
})

onUnmounted(() => {
  destroyed = true
  stopTimer()
})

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

const tickFormatX = (v: number) => {
  const absoluteX = now.value - safeWindow.value + v
  if (absoluteX > 1e12) {
    return new Date(absoluteX).toLocaleTimeString('ru-RU', {
      minute: '2-digit',
      second: '2-digit',
    })
  }
  return String(Math.round(absoluteX))
}

defineExpose({
  pause: () => {
    imperativePaused.value = true
    stopTimer()
  },
  resume: () => {
    imperativePaused.value = false
    startTimer()
  },
  reset: () => {
    buffer.value = []
    rawPoints.value = []
    now.value = safeWindow.value
  },
  push: (point: Point) => {
    const p = normalizePoint(point, now.value)
    const px = p.x as number
    if (px < now.value - safeWindow.value || px > now.value) return
    rawPoints.value = [...rawPoints.value, p]
    recomputeBins()
  },
  getData: () => rawPoints.value.slice(),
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
      class="min-h-[200px] w-full"
      role="img"
      :aria-label="`График: ${title}`"
    >
      <VisXYContainer :data="buffer">
        <VisLine
          v-for="s in series"
          :key="s.key"
          :x="x"
          :y="yAccessor(s.key)"
          :color="chartConfig[s.key].color"
          :curve-type="CurveType.Linear"
        />

        <VisAxis
          type="x"
          :label="xLabel"
          :tick-format="tickFormatX"
          :num-ticks="6"
        />

        <VisAxis type="y" :label="yLabel" />

        <ChartCrosshair :template="tooltipTemplate" />
        <ChartTooltip :template="tooltipTemplate" />
      </VisXYContainer>
    </ChartContainer>
  </div>
</template>