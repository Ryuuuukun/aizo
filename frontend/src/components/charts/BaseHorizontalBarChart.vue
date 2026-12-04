<script setup lang="ts" generic="T extends Record<string, any>">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { VisXYContainer, VisGroupedBar, VisAxis, VisTooltip } from '@unovis/vue'
import { GroupedBar, Axis } from '@unovis/ts'
import { ChartContainer } from '@/components/ui/chart'

const props = withDefaults(
  defineProps<{
    title: string
    data: T[]
    xKey: keyof T & string
    yKey: keyof T & string
    color?: string
    getLink?: (item: T) => string
  }>(),
  {
    color: '#3b82f6',
  }
)

const router = useRouter()
const isClickable = computed(() => typeof props.getLink === 'function')

const x = (_: T, i: number) => i
const y = (d: T) => {
  const n = Number(d[props.yKey] ?? 0)
  return Number.isFinite(n) ? n : 0
}

const formatTick = (i: number) => String(props.data[i]?.[props.xKey] ?? '')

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
        <div class="font-semibold">${escapeHtml(d[props.xKey])}</div>
        <div>Количество: <span class="font-medium">${escapeHtml(d[props.yKey])}</span></div>
        ${hint}
      </div>
    `
  },
}
</script>

<template>
  <div class="w-full p-5 border rounded-xl bg-card text-card-foreground shadow-sm">
    <h3 class="text-lg font-semibold leading-none tracking-tight mb-4">
      {{ title }}
    </h3>

    <div class="h-[320px] w-full" :class="{ 'is-clickable': isClickable }">
      <VisXYContainer :data="data">
        <VisGroupedBar
          orientation="horizontal"
          :x="x"
          :y="y"
          :color="color"
          :rounded-corners="4"
          :events="barEvents"
        />

        <VisAxis
          type="x"
          label="Количество"
        />

        <VisAxis
          type="y"
          :num-ticks="data.length"
          :tick-format="formatTick"
          :events="yAxisEvents"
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
.is-clickable :deep([class*="y-axis"] [class*="tick-label"]) {
  cursor: pointer;
  fill: #3b82f6;
  font-weight: 500;
}
.is-clickable :deep([class*="y-axis"] [class*="tick-label"]:hover) {
  text-decoration: underline;
}
</style>