<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { VisLine, VisScatter, VisAxis, VisXYContainer } from '@unovis/vue'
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
  title?: string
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
  height?: number
  fromZero?: boolean
  formatX?: (point: Point) => string
  formatTooltipX?: (point: Point) => string
  ariaLabel?: string
}>(), {
  xLabel: 'Время',
  yLabel: 'Значение',
  interval: 1000,
  maxPoints: 30,
  paused: false,
  height: 216,
})

const buffer = ref<Point[]>([])
const selected = ref<number>()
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
    if (!isLive.value) {
      xCounter = 0
      buffer.value = (data ?? []).map(normalize)
      selected.value = undefined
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
  startTimer()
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

const x = (d: Point) => d.x as number

const yAccessor = (key: string) => (d: Point) => {
  const n = Number(d[key] ?? 0)
  return Number.isFinite(n) ? n : 0
}

function formatTime(point: Point) {
  if (typeof point.t === 'number') {
    return new Date(point.t).toLocaleTimeString('ru-RU', {
      minute: '2-digit',
      second: '2-digit',
    })
  }
  return String(point.x)
}

const pointByX = computed(() => new Map(buffer.value.map(point => [x(point), point])))
function formatTick(value: number | Date) {
  const point = pointByX.value.get(Number(value))
  return point ? (props.formatX ?? formatTime)(point) : props.formatX ? '' : String(value)
}

const tooltipTemplate = computed(() => componentToString(chartConfig.value, ChartTooltipContent, {
  labelFormatter: (value: number | Date) => {
    const point = pointByX.value.get(Number(value))
    return point ? (props.formatTooltipX ?? props.formatX ?? formatTime)(point) : formatTick(value)
  },
  valueFormatter: (value: unknown) => typeof value === 'number' ? number.format(value) : String(value),
}))
const yDomain = computed<[number, number] | undefined>(() => {
  if (!props.fromZero) return undefined
  const peak = buffer.value.reduce((max, point) =>
    Math.max(max, ...props.series.map(series => yAccessor(series.key)(point))), 0)
  return [0, Math.max(1, peak * 1.06)]
})
const integerTicks = computed(() => {
  const max = yDomain.value?.[1]
  return max !== undefined && max <= 5 ? Array.from({ length: Math.floor(max) + 1 }, (_, index) => index) : undefined
})
const ticks = computed(() => {
  if (!props.formatX) return undefined
  const intervals = Math.min(5, buffer.value.length - 1)
  if (intervals <= 0) return buffer.value.map(x)
  return Array.from({ length: intervals + 1 }, (_, index) =>
    x(buffer.value[Math.round(index / intervals * (buffer.value.length - 1))]!))
})
const compact = new Intl.NumberFormat('ru-RU', { notation: 'compact', maximumFractionDigits: 1 })
const number = new Intl.NumberFormat('ru-RU')
const active = computed(() => selected.value === undefined ? undefined : buffer.value[selected.value])

function step(offset: number) {
  if (!buffer.value.length) return
  const current = selected.value ?? (offset > 0 ? -1 : buffer.value.length)
  selected.value = Math.max(0, Math.min(buffer.value.length - 1, current + offset))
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
  <div class="min-w-0 w-full">
    <h3 v-if="title" class="text-lg font-semibold leading-none tracking-tight mb-4">
      {{ title }}
    </h3>

    <div
      v-if="buffer.length" class="relative rounded-sm" tabindex="0"
      :aria-label="`${ariaLabel || title || 'График'}. Используйте стрелки для просмотра значений.`"
      @keydown.left.prevent="step(-1)" @keydown.right.prevent="step(1)" @blur="selected = undefined"
    >
      <ChartContainer :config="chartConfig" class="aspect-auto" cursor>
        <VisXYContainer
          :data="buffer" :height="height" :y-domain="yDomain" :prevent-empty-domain="true"
          :margin="{ left: 4, right: 12, top: 7, bottom: 4 }"
        >
          <template v-for="s in series" :key="s.key">
            <VisLine v-if="buffer.length > 1" :x="x" :y="yAccessor(s.key)" :color="chartConfig[s.key]?.color" :line-width="2.5" />
            <VisScatter v-else :x="x" :y="yAccessor(s.key)" :color="chartConfig[s.key]?.color" :size="8" />
          </template>
          <VisAxis
            type="x" :label="xLabel" :tick-format="formatTick" :tick-values="ticks"
            :num-ticks="6" :tick-text-adaptive-sets="true" :grid-line="false" :tick-line="false"
          />
          <VisAxis
            type="y" :label="yLabel" :num-ticks="4" :tick-values="integerTicks"
            :tick-format="(value: number | Date) => compact.format(Number(value))"
            :tick-line="false" :domain-line="false"
          />
          <ChartCrosshair :template="tooltipTemplate" />
          <ChartTooltip />
        </VisXYContainer>
      </ChartContainer>
      <div v-if="active" class="chart-keyboard-tooltip" role="status">
        <strong>{{ (formatTooltipX ?? formatX ?? formatTime)(active) }}</strong>
        <span v-for="item in series" :key="item.key">{{ item.label }} · {{ number.format(yAccessor(item.key)(active)) }}</span>
      </div>
    </div>
    <p v-else class="grid place-items-center text-muted-foreground" :style="{ minHeight: `${height}px` }">За этот период записей нет</p>
  </div>
</template>

<style scoped>
.chart-keyboard-tooltip {
  position: absolute;
  top: 8px;
  left: 42px;
  display: grid;
  gap: 3px;
  max-width: calc(100% - 50px);
  padding: 7px 10px;
  border: 1px solid #e4e9f3;
  border-radius: 7px;
  background: white;
  color: #41506e;
  font-size: 11px;
  pointer-events: none;
}
</style>
