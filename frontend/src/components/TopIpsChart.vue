<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Activity01Icon, AlertCircleIcon, ArrowDown01Icon } from '@hugeicons/core-free-icons'
import BaseHorizontalBarChart from './charts/BaseHorizontalBarChart.vue'
import { demoTopIps } from '@/lib/demo-log.ts'
import { apiError, getTopIps, type IpCountry, type IpStats } from '@/api/analyses.ts'

type PeriodPreset = 'all' | '24h' | '7d' | '30d' | 'custom'

const props = withDefaults(defineProps<{
  analysisId?: string
  lastTimestamp?: number
  demo?: boolean
}>(), {
  demo: false,
})

const period = ref<PeriodPreset>('all')
const customStart = ref('')
const customEnd = ref('')
const limit = ref(5)
const countryCode = ref('')

const items = ref<IpStats[]>([])
const countries = ref<IpCountry[]>([])
const loading = ref(false)
const error = ref('')
let abortController: AbortController | undefined
let debounceTimer: ReturnType<typeof setTimeout> | undefined

const format = new Intl.NumberFormat('ru-RU')
const percent = new Intl.NumberFormat('ru-RU', { style: 'percent', maximumFractionDigits: 1 })

const totalCount = computed(() => items.value.reduce((sum, item) => sum + item.count, 0))

function buildParams(): { from?: number; to?: number; limit: number; countryCode?: string } {
  const safeLimit = Number.isFinite(limit.value) && limit.value > 0 ? Math.min(100, Math.floor(limit.value)) : 5
  const params: { from?: number; to?: number; limit: number; countryCode?: string } = {
    limit: safeLimit,
    countryCode: countryCode.value || undefined,
  }
  const end = props.lastTimestamp ?? Date.now()

  if (period.value === '24h') {
    params.from = end - 24 * 60 * 60 * 1000
    params.to = end + 1
  } else if (period.value === '7d') {
    params.from = end - 7 * 24 * 60 * 60 * 1000
    params.to = end + 1
  } else if (period.value === '30d') {
    params.from = end - 30 * 24 * 60 * 60 * 1000
    params.to = end + 1
  } else if (period.value === 'custom') {
    const start = customStart.value ? new Date(customStart.value).getTime() : undefined
    const finish = customEnd.value ? new Date(customEnd.value).getTime() + 60_000 : undefined
    if (start !== undefined && Number.isFinite(start)) params.from = start
    if (finish !== undefined && Number.isFinite(finish)) params.to = finish
  }

  return params
}

async function fetchTopIps() {
  abortController?.abort()
  const params = buildParams()
  error.value = ''
  if (props.demo) {
    abortController = undefined
    countries.value = []
    items.value = demoTopIps(params.from ?? -Infinity, params.to === undefined ? Infinity : params.to - 1, params.limit)
    loading.value = false
    return
  }
  if (!props.analysisId) {
    abortController = undefined
    countries.value = []
    items.value = []
    loading.value = false
    return
  }

  const controller = new AbortController()
  abortController = controller

  loading.value = true

  try {
    const stats = await getTopIps(props.analysisId, params, controller.signal)
    if (!controller.signal.aborted) {
      items.value = stats.items
      countries.value = stats.countries
    }
  } catch (err) {
    if (controller.signal.aborted) return
    error.value = apiError(err, 'Не удалось загрузить статистику IP')
  } finally {
    if (abortController === controller) {
      loading.value = false
    }
  }
}

watch([period, customStart, customEnd, limit, countryCode, () => props.demo, () => props.analysisId, () => props.lastTimestamp], (values, previous) => {
  clearTimeout(debounceTimer)
  if (values[5] !== previous[5] || values[6] !== previous[6]) {
    items.value = []
    countries.value = []
    if (countryCode.value) countryCode.value = ''
    else fetchTopIps()
    return
  }
  debounceTimer = setTimeout(fetchTopIps, 250)
})

onMounted(() => {
  if (!items.value.length) fetchTopIps()
})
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

        <label class="filter-select">
          <select v-model="countryCode" aria-label="Фильтр IP по стране" :disabled="!countries.length">
            <option value="">Все страны</option>
            <option v-for="country in countries" :key="country.countryCode" :value="country.countryCode">
              {{ country.country }} · {{ country.ipCount }}
            </option>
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
