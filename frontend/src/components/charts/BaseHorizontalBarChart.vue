<script setup lang="ts" generic="T extends object">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { VisXYContainer, VisGroupedBar, VisAxis, VisTooltip } from '@unovis/vue'
import { GroupedBar, Axis } from '@unovis/ts'

const props = withDefaults(
  defineProps<{
    title?: string
    data: T[]
    xKey: keyof T & string
    yKey: keyof T & string
    color?: string
    getLink?: (item: T) => string
    labelsBelow?: boolean
    ariaLabel?: string
  }>(),
  {
    color: '#3b82f6',
  }
)

defineSlots<{ value?(props: { item: T }): unknown }>()

const router = useRouter()
const isClickable = computed(() => typeof props.getLink === 'function')

const x = (_: T, i: number) => i
const y = (d: T) => {
  const n = Number(d[props.yKey] ?? 0)
  return Number.isFinite(n) ? n : 0
}

const formatTick = (i: number | Date) => String(props.data[Number(i)]?.[props.xKey] ?? '')
const rowHeight = 46
const chartHeight = computed(() => props.labelsBelow ? props.data.length * rowHeight : 320)
const rowDomain = computed<[number, number]>(() => [-0.5, Math.max(0.5, props.data.length - 0.5)])
const valueDomain = computed<[number, number]>(() => [0, Math.max(1, ...props.data.map(y))])
const number = new Intl.NumberFormat('ru-RU')

const navigateToItem = (item?: T) => {
  if (item && props.getLink) {
    router.push(props.getLink(item))
  }
}

const barEvents = computed(() => {
  if (!isClickable.value) return {}
  return {
    [GroupedBar.selectors.bar]: {
      click: (d: T) => navigateToItem(d),
    },
  }
})

const yAxisEvents = computed(() => {
  if (!isClickable.value) return {}
  return {
    [Axis.selectors.tickLabel]: {
      click: (_: MouseEvent, i: number) => navigateToItem(props.data[i]),
    },
  }
})

const escapeHtml = (value: unknown) =>
  String(value ?? '').replace(/[&<>"']/g, (ch) => {
    switch (ch) {
      case '&': return '&amp;'
      case '<': return '&lt;'
      case '>': return '&gt;'
      case '"': return '&quot;'
      case "'": return '&#39;'
      default: return ch
    }
  })

const tooltipTriggers = {
  [GroupedBar.selectors.bar]: (d: T) => {
    const hint = isClickable.value
      ? '<div class="mt-1 text-[10px] text-muted-foreground">Нажмите для перехода →</div>'
      : ''
    return `
      <div class="px-3 py-1.5 text-xs bg-popover text-popover-foreground border rounded-md shadow-md">
        <div class="max-w-64 break-all font-semibold">${escapeHtml(d[props.xKey])}</div>
        <div>Количество: <span class="font-medium">${number.format(y(d))}</span></div>
        ${hint}
      </div>
    `
  },
}
</script>

<template>
  <div class="min-w-0 w-full" :class="{ 'p-5 border rounded-xl bg-card text-card-foreground shadow-sm': title }">
    <h3 v-if="title" class="text-lg font-semibold leading-none tracking-tight mb-4">
      {{ title }}
    </h3>

    <div class="relative min-w-0 w-full" :class="{ 'is-clickable': isClickable }">
      <VisXYContainer
        :data="data" :height="chartHeight" :duration="labelsBelow ? 0 : undefined"
        :x-domain="labelsBelow ? valueDomain : undefined"
        :y-domain="labelsBelow ? rowDomain : undefined"
        :y-direction="labelsBelow ? 'south' : undefined"
        :auto-margin="!labelsBelow"
        :aria-hidden="labelsBelow ? 'true' : undefined"
      >
        <VisGroupedBar
          orientation="horizontal"
          :x="x"
          :y="y"
          :color="color"
          :rounded-corners="4"
          :group-width="labelsBelow ? 12 : undefined"
          :bar-min-height="0"
          :events="barEvents"
        />

        <VisAxis
          v-if="!labelsBelow" type="x"
          label="Количество"
        />

        <VisAxis
          v-if="!labelsBelow" type="y"
          :num-ticks="data.length"
          :tick-format="formatTick"
          :events="yAxisEvents"
        />

        <VisTooltip :triggers="tooltipTriggers" />
      </VisXYContainer>
      <ol
        v-if="labelsBelow" class="ranked-chart-labels" :aria-label="ariaLabel"
        :style="{ gridAutoRows: `${rowHeight}px` }"
      >
        <li v-for="(item, index) in data" :key="index">
          <RouterLink v-if="getLink" :to="getLink(item)" class="ranked-chart-link" :title="formatTick(index)">{{ formatTick(index) }}</RouterLink>
          <code v-else :title="formatTick(index)">{{ formatTick(index) }}</code>
          <b><slot name="value" :item="item">{{ number.format(y(item)) }}</slot></b>
        </li>
      </ol>
    </div>
  </div>
</template>

<style scoped>
.ranked-chart-labels {
  display: grid;
  position: absolute;
  inset: 0;
  pointer-events: none;
}
.ranked-chart-labels li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: end;
  gap: 12px;
  color: #4b5c79;
  font-size: 12px;
  line-height: 16px;
}
.ranked-chart-labels :is(code, .ranked-chart-link) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  pointer-events: auto;
}
.ranked-chart-link { color: #4058c2; text-decoration: underline; }
.ranked-chart-labels b { font-variant-numeric: tabular-nums; color: #334162; }

.is-clickable :deep([class*="bar"]) {
  cursor: pointer;
  transition: opacity 0.2s ease;
}
.is-clickable :deep([class*="bar"]:hover) {
  opacity: 0.85;
}
.is-clickable :deep([class*="y-axis"] [class*="tick-label"]) {
  cursor: pointer;
  fill: #3b82f6;
  font-weight: 500;
}
.is-clickable :deep([class*="y-axis"] [class*="tick-label"]:hover) {
  text-decoration: underline;
}
</style>
