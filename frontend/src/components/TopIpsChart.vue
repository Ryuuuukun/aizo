<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Activity01Icon, AlertCircleIcon, ArrowDown01Icon } from '@hugeicons/core-free-icons'
import BaseHorizontalBarChart from './charts/BaseHorizontalBarChart.vue'
import { demoReport, demoTopIps } from '@/lib/demo-log.ts'

export interface IpStatsResponse {
  ip: string
  count: number
}

type PeriodPreset = 'all' | '24h' | '7d' | '30d' | 'custom'

const props = withDefaults(defineProps<{
  apiBase?: string
  demo?: boolean
}>(), {
  apiBase: import.meta.env.VITE_API_URL ?? '',
})

const period = ref<PeriodPreset>('all')
const customStart = ref('')
const customEnd = ref('')
const limit = ref(5)

const items = ref<IpStatsResponse[]>([])
const loading = ref(false)
const error = ref('')
let abortController: AbortController | undefined
let debounceTimer: ReturnType<typeof setTimeout> | undefined

const format = new Intl.NumberFormat('ru-RU')
const percent = new Intl.NumberFormat('ru-RU', { style: 'percent', maximumFractionDigits: 1 })

const totalCount = computed(() => items.value.reduce((sum, item) => sum + item.count, 0))

function toLocalIso(value: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${value.getFullYear()}-${pad(value.getMonth() + 1)}-${pad(value.getDate())}T${pad(value.getHours())}:${pad(value.getMinutes())}:${pad(value.getSeconds())}`
}

function normalizeDateTime(value: string): string {
  if (!value) return ''
  return value.length === 16 ? `${value}:00` : value
}

function buildParams(now: Date): URLSearchParams {
  const params = new URLSearchParams()
  const safeLimit = Number.isFinite(limit.value) && limit.value > 0 ? Math.min(100, Math.floor(limit.value)) : 5
  params.set('limit', String(safeLimit))

  if (period.value === '24h') {
    params.set('startDate', toLocalIso(new Date(now.getTime() - 24 * 60 * 60 * 1000)))
    params.set('endDate', toLocalIso(now))
  } else if (period.value === '7d') {
    params.set('startDate', toLocalIso(new Date(now.getTime() - 7 * 24 * 60 * 60 * 1000)))
    params.set('endDate', toLocalIso(now))
  } else if (period.value === '30d') {
    params.set('startDate', toLocalIso(new Date(now.getTime() - 30 * 24 * 60 * 60 * 1000)))
    params.set('endDate', toLocalIso(now))
  } else if (period.value === 'custom') {
    const start = normalizeDateTime(customStart.value)
    const end = normalizeDateTime(customEnd.value)
    if (start) params.set('startDate', start)
    if (end) params.set('endDate', end)
  }

  return params
}

async function fetchTopIps() {
  abortController?.abort()
  const params = buildParams(props.demo ? new Date(demoReport().last) : new Date())
  error.value = ''
  if (props.demo) {
    abortController = undefined
    const start = params.get('startDate')
    const end = params.get('endDate')
    items.value = demoTopIps(start ? Date.parse(start) : -Infinity, end ? Date.parse(end) + 999 : Infinity, Number(params.get('limit')))
    loading.value = false
    return
  }
  const controller = new AbortController()
  abortController = controller

  loading.value = true

  try {
    const response = await fetch(`${props.apiBase}/api/logs/top-ips?${params}`, {
      signal: controller.signal,
      headers: { Accept: 'application/json' },
    })
    if (!response.ok) {
      throw new Error(`Ошибка сервера (${response.status})`)
    }
    const stats = (await response.json()) as IpStatsResponse[]
    if (!controller.signal.aborted) items.value = stats
  } catch (err) {
    if ((err as Error).name === 'AbortError') return
    error.value = err instanceof Error ? err.message : 'Не удалось загрузить статистику IP'
  } finally {
    if (abortController === controller) {
      loading.value = false
    }
  }
}

watch([period, customStart, customEnd, limit, () => props.demo], () => {
  clearTimeout(debounceTimer)
  debounceTimer = setTimeout(fetchTopIps, 250)
})

onMounted(fetchTopIps)
onUnmounted(() => {
  clearTimeout(debounceTimer)
  abortController?.abort()
})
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

    <div v-if="error" class="import-error top-ips-error" role="alert">
      <HugeiconsIcon :icon="AlertCircleIcon" :size="17" />
      <span>{{ error }}</span>
      <button type="button" class="secondary-button" @click="fetchTopIps">Повторить</button>
    </div>

    <p v-else-if="loading && !items.length" class="top-ips-empty">Загрузка статистики по IP-адресам…</p>
    <p v-else-if="!items.length" class="top-ips-empty">За выбранный период записей в базе нет</p>

    <BaseHorizontalBarChart
      v-else class="ip-bars" :class="{ 'is-loading': loading }" :data="items"
      x-key="ip" y-key="count" color="#546ce3" labels-below aria-label="Распределение запросов по IP"
    >
      <template #value="{ item }">
        {{ format.format(item.count) }}
        <small v-if="totalCount > 0" class="ip-share">({{ percent.format(item.count / totalCount) }})</small>
      </template>
    </BaseHorizontalBarChart>

    <div class="chart-footer">
      <span><i class="legend-dot" style="background-color: var(--dash-blue)"></i>Показано адресов: {{ items.length }}</span>
      <button type="button" class="top-ips-refresh" :disabled="loading" @click="fetchTopIps">
        <HugeiconsIcon :icon="Activity01Icon" :size="13" />
        {{ loading ? 'Обновление…' : 'Обновить' }}
      </button>
    </div>
  </section>
</template>
