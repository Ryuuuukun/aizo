<script setup lang="ts" generic="T extends Record<string, unknown>">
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
    getColor?: (item: T) => string
    height?: number
    embedded?: boolean
    getLink?: (item: T) => string
  }>(),
  {
    color: '#3b82f6',
    height: 320,
  }
)

const router = useRouter()

const isClickable = computed(() => typeof props.getLink === 'function')

const x = (_: T, i: number) => i

const y = (d: T) => {
  const n = Number(d[props.yKey] ?? 0)
  return Number.isFinite(n) ? n : 0
}

const formatTick = (i: number | Date) => String(props.data[Number(i)]?.[props.xKey] ?? '')
const barColor = (item: T) => props.getColor?.(item) ?? props.color
const ticks = computed(() => props.data.map(x))
const compact = new Intl.NumberFormat('ru-RU', { notation: 'compact', maximumFractionDigits: 1 })
const number = new Intl.NumberFormat('ru-RU')
const integerTicks = computed(() => {
  const max = Math.max(1, ...props.data.map(y))
  return max <= 5 ? Array.from({ length: max + 1 }, (_, index) => index) : undefined
})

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

const xAxisEvents = computed(() => {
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
        <div class="font-semibold">${escapeHtml(d[props.xKey])}</div>
        <div>Количество: <span class="font-medium">${number.format(y(d))}</span></div>
        ${hint}
      </div>
    `
  },
}
</script>

<template>
  <div class="min-w-0 w-full" :class="{ 'p-5 border rounded-xl bg-card text-card-foreground shadow-sm': !embedded }">
    <h3 v-if="title" class="text-lg font-semibold leading-none tracking-tight mb-4">
      {{ title }}
    </h3>

    <div
      class="w-full"
      :class="{ 'is-clickable': isClickable }"
    >
      <VisXYContainer
        :data="data" :height="height" :prevent-empty-domain="true"
        :margin="{ left: 4, right: 10, top: 7, bottom: 4 }"
      >
        <VisGroupedBar
          :x="x"
          :y="y"
          :color="barColor"
          :rounded-corners="4"
          :group-max-width="38"
          :bar-min-height="0"
          :events="barEvents"
        />

        <VisAxis
          type="x"
          :tick-values="ticks"
          :tick-format="formatTick"
          :grid-line="false" :tick-line="false"
          :events="xAxisEvents"
        />

        <VisAxis
          type="y"
          :label="embedded ? '' : 'Количество'"
          :num-ticks="3" :tick-values="integerTicks" :domain-line="false" :tick-line="false"
          :tick-format="(value: number | Date) => compact.format(Number(value))"
        />

        <VisTooltip :triggers="tooltipTriggers" />
      </VisXYContainer>
    </div>
  </div>
</template>

<style scoped>
.is-clickable :deep([class*="bar"]) {
  cursor: pointer;
  transition: opacity 0.2s ease;
}
.is-clickable :deep([class*="bar"]:hover) {
  opacity: 0.85;
}
.is-clickable :deep([class*="x-axis"] [class*="tick-label"]) {
  cursor: pointer;
  fill: #3b82f6;
  font-weight: 500;
}
.is-clickable :deep([class*="x-axis"] [class*="tick-label"]:hover) {
  text-decoration: underline;
}
</style>
