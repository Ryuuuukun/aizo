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
  maxPoints?: number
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
let fetching = false
let destroyed = false

const imperativePaused = ref(false)

const isLive = computed(() => typeof props.fetchPoint === 'function')
const isPaused = computed(() => props.paused || imperativePaused.value)

const safeMaxPoints = computed(() => Math.max(1, Math.floor(props.maxPoints)))
const safeInterval = computed(() => Math.max(50, props.interval))

const normalizeLive = (p: Point): Point => {
  if (Number.isFinite(p.x)) {
    if ((p.x as number) > xCounter) xCounter = p.x as number
    return p
  }
  return { ...p, x: ++xCounter }
}

const normalizeControlled = (p: Point): Point =>
  Number.isFinite(p.x) ? { ...p } : { ...p, x: 0 }

const syncControlled = () => {
  if (!isLive.value && props.data) {
    buffer.value = props.data.map(normalizeControlled)
  }
}

watch(
  () => props.data,
  () => syncControlled(),
  { immediate: true, deep: true },
)

watch(isLive, (live) => {
  if (!live) syncControlled()
})

const append = (points: Point[]) => {
  if (!points.length) return
  const merged = [...buffer.value, ...points.map(normalizeLive)]
  buffer.value = merged.slice(-safeMaxPoints.value)
}

const tick = async () => {
  if (!props.fetchPoint || isPaused.value || fetching || destroyed) return
  fetching = true
  try {
    const result = await props.fetchPoint()
    if (!isPaused.value && !destroyed) {
      append(Array.isArray(result) ? result : [result])
    }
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
  if (isLive.value && !isPaused.value) {
    tick()
    startTimer()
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
  const point = buffer.value.find(d => d.x === v)
  if (point?.t != null) {
    return new Date(point.t).toLocaleTimeString('ru-RU', {
      minute: '2-digit',
      second: '2-digit',
    })
  }
  return String(v)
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
    xCounter = 0
  },
  push: (point: Point) => append([point]),
  getData: () => buffer.value.slice(),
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