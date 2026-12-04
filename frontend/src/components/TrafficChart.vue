<script setup lang="ts">
import { computed, ref } from 'vue'
import BaseLinearChart, { type Point } from './charts/BaseLinearChart.vue'

export interface ChartPoint {
  label: string
  detail: string
  requests: number
  alerts: number
}

const props = defineProps<{ points: ChartPoint[] }>()
const mode = ref<'requests' | 'alerts'>('requests')
const series = computed(() => [mode.value === 'requests'
  ? { key: 'requests', label: 'HTTP-запросы', color: '#4e65ec' }
  : { key: 'alerts', label: 'Подозрительные запросы', color: '#dc687d' }])
const data = computed(() => props.points.map((point, index) => ({
  x: index, label: point.label, detail: point.detail, [mode.value]: point[mode.value],
})))
const axisLabel = (point: Point) => String(point.label ?? '')
const detailLabel = (point: Point) => String(point.detail ?? '')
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

    <BaseLinearChart
      class="traffic-chart" :data="data" :series="series" from-zero
      :format-x="axisLabel" :format-tooltip-x="detailLabel" :aria-label="series[0]?.label"
      x-label="" y-label=""
    />

    <div class="chart-footer">
      <span><i class="legend-dot" :style="{ backgroundColor: series[0]?.color }"></i>{{ series[0]?.label }}</span>
      <span>Время UTC</span>
    </div>
  </section>
</template>
