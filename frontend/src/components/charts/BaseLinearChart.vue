<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { VisLine, VisAxis, VisXYContainer } from '@unovis/vue'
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
  /** Заголовок графика */
  title: string
  /** Описание серий (минимум одна) */
  series: Series[]
  /** Подпись оси X */
  xLabel?: string
  /** Подпись оси Y */
  yLabel?: string
  /** Controlled mode: массив точек для отображения */
  data?: Point[]
  /** Live mode: источник новых точек */
  fetchPoint?: FetchPoint
  /** Интервал обновления в live mode, мс */
  interval?: number
  /** Максимум точек в буфере (сдвиг влево) */
  maxPoints?: number
  /** Пауза обновления */
  paused?: boolean
}>(), {
  xLabel: 'Время',
  yLabel: 'Значение',
  interval: 1000,
  maxPoints: 30,
  paused: false,
})

const buffer = ref<Point[]>([])
let xCounter = 0
let timer: number | undefined

const isLive = computed(() => typeof props.fetchPoint === 'function')

const normalize = (p: Point): Point => {
  if (typeof p.x === 'number' && Number.isFinite(p.x)) {
    if (p.x > xCounter) xCounter = p.x
    return p
  }
  return { ...p, x: ++xCounter }
}

watch(
  () => props.data,
  (data) => {
    if (data && !isLive.value) {
      buffer.value = data.map(normalize)
    }
  },
  { immediate: true },
)

const append = (points: Point[]) => {
  if (!points.length) return
  const merged = [...buffer.value, ...points.map(normalize)]
  buffer.value = merged.slice(-props.maxPoints)
}

const tick = async () => {
  if (!props.fetchPoint || props.paused) return
  try {
    const result = await props.fetchPoint()
    if (!props.paused) {
      append(Array.isArray(result) ? result : [result])
    }
  } catch (err) {
    console.error('[LineChart] fetchPoint error:', err)
  }
}

const startTimer = () => {
  stopTimer()
  if (isLive.value && !props.paused) {
    timer = window.setInterval(tick, props.interval)
  }
}

const stopTimer = () => {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

watch([() => props.fetchPoint, () => props.interval], () => {
  if (isLive.value && !props.paused) startTimer()
})

watch(() => props.paused, (paused) => {
  if (paused) stopTimer()
  else startTimer()
})

onMounted(() => {
  if (isLive.value && !props.paused) {
    if (buffer.value.length === 0) tick()
    startTimer()
  }
})

onUnmounted(stopTimer)

const fallbackColors = [
  'var(--chart-1)', 'var(--chart-2)', 'var(--chart-3)', 'var(--chart-4)',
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
  const point = buffer.value.reduce<Point | undefined>((nearest, current) => {
    if (typeof current.x !== 'number' || !Number.isFinite(current.x)) return nearest
    if (!nearest || typeof nearest.x !== 'number' || Math.abs(current.x - v) < Math.abs(nearest.x - v)) {
      return current
    }
    return nearest
  }, undefined)
  if (typeof point?.t === 'number' && Number.isFinite(point.t)) {
    return new Date(point.t).toLocaleString('ru-RU', {
      day: '2-digit',
      month: 'short',
      hour: '2-digit',
      minute: '2-digit',
      timeZone: 'UTC',
    })
  }
  return String(v)
}

defineExpose({
  pause: () => stopTimer(),
  resume: () => startTimer(),
  reset: () => {
    buffer.value = []
    xCounter = 0
  },
  push: (point: Point) => append([point]),
  getData: () => buffer.value,
})
</script>

<template>
  <div class="w-full">
    <h3 class="text-lg font-semibold leading-none tracking-tight mb-4">
      {{ title }}
    </h3>

    <ChartContainer :config="chartConfig" class="min-h-[200px] w-full">
      <VisXYContainer :data="buffer">
        <VisLine
          v-for="s in series"
          :key="s.key"
          :x="x"
          :y="yAccessor(s.key)"
          :color="chartConfig[s.key].color"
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