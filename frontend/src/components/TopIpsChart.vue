<script setup lang="ts">
import { computed, ref } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { ArrowDown01Icon } from '@hugeicons/core-free-icons'
import type { LogEntry } from '@/lib/log-analysis.ts'

export interface IpStatsResponse {
  ip: string
  count: number
}

type PeriodPreset = 'all' | '24h' | '7d' | '30d' | 'custom'

const props = defineProps<{ entries: LogEntry[] }>()

const period = ref<PeriodPreset>('all')
const customStart = ref('')
const customEnd = ref('')
const limit = ref(5)

const format = new Intl.NumberFormat('ru-RU')
const percent = new Intl.NumberFormat('ru-RU', { style: 'percent', maximumFractionDigits: 1 })

const latestTime = computed(() => props.entries.reduce((latest, entry) => Math.max(latest, entry.time), 0))
const startTime = computed(() => {
  if (period.value === 'all') return -Infinity
  if (period.value === 'custom') return customStart.value ? new Date(customStart.value).getTime() : -Infinity
  const duration = period.value === '24h' ? 24 : Number(period.value) * 24
  return latestTime.value - duration * 60 * 60 * 1000
})
const endTime = computed(() =>
  period.value === 'custom' && customEnd.value ? new Date(customEnd.value).getTime() : Infinity,
)
const safeLimit = computed(() =>
  Number.isFinite(limit.value) && limit.value > 0 ? Math.min(100, Math.floor(limit.value)) : 5,
)
const items = computed<IpStatsResponse[]>(() => {
  const counts = new Map<string, number>()
  for (const entry of props.entries) {
    if (entry.time < startTime.value || entry.time > endTime.value) continue
    counts.set(entry.ip, (counts.get(entry.ip) ?? 0) + 1)
  }
  return [...counts].map(([ip, count]) => ({ ip, count }))
    .sort((left, right) => right.count - left.count || left.ip.localeCompare(right.ip))
    .slice(0, safeLimit.value)
})
const maxCount = computed(() => Math.max(1, ...items.value.map(item => item.count)))
const totalCount = computed(() => items.value.reduce((sum, item) => sum + item.count, 0))

function barWidth(count: number): string {
  return `${Math.max(3, Math.round((count / maxCount.value) * 1000) / 10)}%`
}
</script>

<template>
  <section class="log-card top-ips-card" aria-labelledby="top-ips-heading">
    <div class="card-heading top-ips-heading">
      <div>
        <h2 id="top-ips-heading">Активные IP-адреса</h2>
        <p>Источники с наибольшим количеством запросов</p>
      </div>

      <div class="top-ips-controls">
        <label class="filter-select">
          <select v-model="period" aria-label="Период выборки IP">
            <option value="all">Весь период</option>
            <option value="24h">Последние 24 часа</option>
            <option value="7d">Последние 7 дней</option>
            <option value="30d">Последние 30 дней</option>
            <option value="custom">Свой период</option>
          </select>
          <HugeiconsIcon :icon="ArrowDown01Icon" :size="14" />
        </label>

        <label class="limit-field" title="Количество адресов">
          <span>Топ</span>
          <input
            v-model.number="limit"
            type="number"
            min="1"
            max="100"
            aria-label="Количество IP-адресов"
          />
        </label>
      </div>
    </div>

    <div v-if="period === 'custom'" class="top-ips-range">
      <label class="date-input">
        <span>С</span>
        <input v-model="customStart" type="datetime-local" aria-label="Начало периода" />
      </label>
      <label class="date-input">
        <span>По</span>
        <input v-model="customEnd" type="datetime-local" aria-label="Конец периода" />
      </label>
    </div>

    <p v-if="!items.length" class="top-ips-empty">В загруженном журнале нет запросов за выбранный период</p>

    <ul v-else class="ip-bars">
      <li v-for="(item, index) in items" :key="item.ip" class="ip-bar-row">
        <div class="ip-bar-head">
          <span class="ip-rank">{{ index + 1 }}</span>
          <code class="entry-ip">{{ item.ip }}</code>
          <span class="ip-count">
            <b>{{ format.format(item.count) }}</b>
            <small v-if="totalCount > 0">({{ percent.format(item.count / totalCount) }})</small>
          </span>
        </div>
        <div class="ip-bar-track" aria-hidden="true">
          <div class="ip-bar-fill" :style="{ width: barWidth(item.count) }"></div>
        </div>
      </li>
    </ul>

    <div class="chart-footer">
      <span><i class="legend-dot" style="background-color: var(--dash-blue)"></i>Показано адресов: {{ items.length }}</span>
    </div>
  </section>
</template>