<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { HugeiconsIcon } from '@hugeicons/vue'
import {
  Activity01Icon, AlertCircleIcon, ArrowDown01Icon, ArrowRight01Icon, Calendar03Icon,
  DashboardSquare01Icon, Database01Icon, File01Icon, Folder01Icon, Shield01Icon, Upload01Icon, UserCircleIcon,
} from '@hugeicons/core-free-icons'
import TrafficChart, { type ChartPoint } from '@/components/TrafficChart.vue'
import TopIpsChart from '@/components/TopIpsChart.vue'
import NewCurvedChart, { type Series as DynamicSeries, type TimedEvent } from '@/components/charts/NewCurvedChart.vue'
import BaseLinearChart, { type Point as LinearPoint } from '@/components/charts/BaseLinearChart.vue'
import BaseHorizontalBarChart from '@/components/charts/BaseHorizontalBarChart.vue'
import BaseBarChart from '@/components/charts/BaseBarChart.vue'
import LogEntries from '@/components/LogEntries.vue'
import AutomationDialog from '@/components/AutomationDialog.vue'
import PathsPanel from '@/components/PathsPanel.vue'
import { apiError, getAnalysis, uploadAnalysis } from '@/api/analyses.ts'
import { demoReport } from '@/lib/demo-log.ts'
import { addCounters, DAY, emptyCounters, HOUR, statusGroups, threatTypes, type LogReport } from '@/lib/log-analysis.ts'
import { useAuthStore } from '@/store/auth.ts'
import { usePlay } from '@/composable/play.ts'
import './dashboard.css'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const tabs = [
  { key: 'overview', label: 'Обзор', icon: DashboardSquare01Icon },
  { key: 'dynamics', label: 'Динамика', icon: Activity01Icon },
  { key: 'threats', label: 'Угрозы', icon: Shield01Icon },
  { key: 'logs', label: 'Журнал', icon: File01Icon },
  { key: 'paths', label: 'Пути', icon: Folder01Icon },
] as const
const view = computed(() => tabs.find(tab => tab.key === route.query.view)?.key ?? 'overview')
const activeTab = computed(() => tabs.find(tab => tab.key === view.value) ?? tabs[0])
const headings = {
  overview: { title: 'Обзор логов', description: 'HTTP-трафик, ответы сервера и подозрительные запросы.' },
  dynamics: { title: 'Динамика трафика', description: 'Скользящее окно запросов и распределение активности во времени.' },
  threats: { title: 'Обнаруженные угрозы', description: 'Сигнатуры запросов и аномалии трафика по источникам.' },
  logs: { title: 'Журнал доступа', description: 'HTTP-запросы, статусы ответов и данные об источниках.' },
  paths: { title: 'Трафик по путям', description: 'Сравните нагрузку на каталоги и отдельные ресурсы веб-сервера.' },
}

const analysisId = computed(() => typeof route.query.analysis === 'string' ? route.query.analysis : undefined)
const showLanding = computed(() =>
  !analysisId.value && route.query.upload !== '1' &&
  route.query.view === undefined && route.query.screen !== 'dashboard',
)
const source = shallowRef<LogReport>(demoReport())
const isDemo = computed(() => !analysisId.value)
const period = ref('all')

const dynamicWindow = ref(60)
const dynamicBins = ref(12)
const dynamicSpeed = ref(1)
const dynamicPaused = ref(false)
const dynamicStartInput = ref('')
const dynamicChart = ref<InstanceType<typeof NewCurvedChart>>()

const picker = ref<HTMLInputElement>()
const importing = ref('')
const progress = ref(0)
const error = ref('')
const reportError = ref('')
const loading = ref(false)
const reload = ref(0)
const automation = ref<InstanceType<typeof AutomationDialog>>()
let upload: AbortController | undefined

const {
  canvas: landingCanvas,
  speed: animationSpeed,
  maxPetals: animationPetals,
  maxRadius: animationRadius,
  blur: animationBlur,
  grain: animationGrain,
  centerY: animationCenterY,
  set: setAnimationCanvas,
  launch: launchAnimation,
  stop: stopAnimation,
} = usePlay()
animationSpeed.value = 18
animationPetals.value = 12
animationRadius.value = 900
animationBlur.value = 36
animationGrain.value = 0.035
animationCenterY.value = 0.44

watch(showLanding, async (visible, _, onCleanup) => {
  if (!visible) {
    stopAnimation()
    return
  }

  let cancelled = false
  onCleanup(() => {
    cancelled = true
    stopAnimation()
  })

  await nextTick()
  if (cancelled || !landingCanvas.value) return

  const context = landingCanvas.value.getContext('2d')
  if (!context) {
    console.error('Canvas 2D context is unavailable for the landing animation.')
    return
  }

  setAnimationCanvas(landingCanvas.value, context)
  launchAnimation()
}, { immediate: true, flush: 'post' })

const number = new Intl.NumberFormat('ru-RU')
const percent = new Intl.NumberFormat('ru-RU', { style: 'percent', maximumFractionDigits: 2 })
const decimal = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 1 })
const date = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short', timeZone: 'UTC' })
const fullDate = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })
const time = new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit', timeZone: 'UTC' })

function formatBytes(bytes: number) {
  for (const [unit, factor] of [['ГБ', 1e9], ['МБ', 1e6], ['КБ', 1e3]] as const) {
    if (bytes >= factor) return `${decimal.format(bytes / factor)} ${unit}`
  }
  return `${number.format(bytes)} Б`
}

watch([analysisId, reload], async ([id], _, onCleanup) => {
  period.value = 'all'
  reportError.value = ''
  loading.value = !!id
  if (!id) {
    source.value = demoReport()
    return
  }
  const request = new AbortController()
  onCleanup(() => request.abort())
  try {
    const report = await getAnalysis(id, request.signal)
    if (!request.signal.aborted) source.value = report
  } catch (problem) {
    if (!request.signal.aborted) reportError.value = apiError(problem, 'Не удалось открыть отчёт.')
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}, { immediate: true })

async function chooseFile() {
  if (auth.authenticated) {
    picker.value?.click()
    return
  }
  error.value = ''
  try {
    await auth.login(router.resolve({ name: 'Home', query: { ...route.query, upload: '1' } }).fullPath)
  } catch {
    error.value = 'Не удалось открыть вход в Keycloak. Проверьте запуск приложения через Docker Compose.'
  }
}

async function importFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || importing.value) return
  input.value = ''
  error.value = ''
  progress.value = 0
  importing.value = file.name
  const request = new AbortController()
  upload = request
  try {
    const imported = await uploadAnalysis(file, value => { progress.value = value }, request.signal)
    await router.replace({ name: 'Home', query: { analysis: imported.id } })
  } catch (problem) {
    if (!request.signal.aborted) error.value = apiError(problem, 'Не удалось импортировать журнал.')
  } finally {
    if (upload === request) {
      importing.value = ''
      upload = undefined
    }
  }
}
onUnmounted(() => upload?.abort())

function tabQuery(tab: typeof view.value) {
  return { analysis: analysisId.value, screen: 'dashboard', view: tab === 'overview' ? undefined : tab }
}

const end = computed(() => Math.floor(source.value.last / HOUR) * HOUR + HOUR)
const start = computed(() => {
  if (period.value === 'all') return Math.floor(source.value.first / DAY) * DAY
  if (period.value === '1') return end.value - DAY
  return Math.floor(source.value.last / DAY) * DAY - (Number(period.value) - 1) * DAY
})
const buckets = computed(() => source.value.buckets.filter(bucket => bucket.time >= start.value))
const totals = computed(() => {
  const total = emptyCounters()
  buckets.value.forEach(bucket => addCounters(total, bucket))
  return total
})
const visibleRequests = computed(() => source.value.requests.filter(entry => entry.time >= start.value))
const visibleAlerts = computed(() => source.value.alerts.filter(entry => entry.time >= start.value))
const dateRange = computed(() => {
  const first = Math.max(start.value, source.value.first)
  const last = source.value.last
  if (Math.floor(first / DAY) === Math.floor(last / DAY)) return fullDate.format(last)
  return `${new Date(first).getUTCFullYear() === new Date(last).getUTCFullYear() ? date.format(first) : fullDate.format(first)} — ${fullDate.format(last)}`
})
const hourly = computed(() => period.value === '1' || (period.value === 'all' && end.value - start.value <= DAY))
const points = computed<ChartPoint[]>(() => {
  const range = end.value - start.value
  const windowSize = hourly.value ? HOUR : DAY * Math.max(1, Math.ceil(range / DAY / 18))
  const duration = Math.ceil(range / windowSize)
  const series = Array.from({ length: duration }, (_, index) => {
    const stamp = start.value + index * windowSize
    return {
      label: hourly.value ? time.format(stamp) : date.format(stamp),
      detail: hourly.value ? `${date.format(stamp)}, ${time.format(stamp)} UTC` :
        windowSize > DAY ? `${date.format(stamp)} — ${date.format(Math.min(stamp + windowSize, end.value) - 1)}` : fullDate.format(stamp),
      requests: 0, alerts: 0,
    }
  })
  for (const bucket of buckets.value) {
    const point = series[Math.floor((bucket.time - start.value) / windowSize)]
    if (point) {
      point.requests += bucket.requests
      point.alerts += bucket.alerts
    }
  }
  return series
})

function toUtcInputValue(timestampMs: number): string {
  return new Date(timestampMs).toISOString().slice(0, 19)
}

function firstAvailableEventTime(): number {
  const firstRequest = source.value.requests.reduce((first, request) =>
    request.time >= start.value && request.time < end.value ? Math.min(first, request.time) : first,
  Infinity)
  if (Number.isFinite(firstRequest)) return firstRequest

  const firstAlert = source.value.alerts.reduce((first, alert) =>
    alert.time >= start.value && alert.time < end.value ? Math.min(first, alert.time) : first,
  Infinity)
  return Number.isFinite(firstAlert) ? firstAlert : Math.max(start.value, source.value.first)
}

watch([source, period], () => {
  dynamicStartInput.value = toUtcInputValue(firstAvailableEventTime())
}, { immediate: true })

const dynamicStartMs = computed(() => {
  if (dynamicStartInput.value) {
    const normalized = dynamicStartInput.value.length === 16
      ? `${dynamicStartInput.value}:00Z`
      : `${dynamicStartInput.value}Z`
    const parsed = Date.parse(normalized)
    if (Number.isFinite(parsed)) return parsed
  }
  return Math.max(start.value, source.value.first)
})

const dynamicEvents = computed<TimedEvent[]>(() => {
  const list: TimedEvent[] = []
  for (const req of source.value.requests) {
    if (req.time >= start.value && req.time < end.value) list.push({ t: req.time, requests: 1, alerts: 0 })
  }
  for (const alert of source.value.alerts) {
    if (alert.time >= start.value && alert.time < end.value) list.push({ t: alert.time, requests: 0, alerts: 1 })
  }
  list.sort((a, b) => a.t - b.t)
  return list
})

const dynamicBuckets = computed(() => buckets.value.filter(bucket => bucket.time < end.value))
const dynamicSeries: DynamicSeries[] = [
  { key: 'requests', label: 'Запросы', color: '#4058df' },
  { key: 'alerts', label: 'Подозрительные', color: '#dc687d' },
]
const linearPoints = computed<LinearPoint[]>(() => dynamicBuckets.value.slice(-30).map((bucket, index) => ({
  x: index,
  t: bucket.time,
  requests: bucket.requests,
  alerts: bucket.alerts,
})))
const intervalBars = computed(() => points.value.slice(-12).map(point => ({
  label: point.label,
  requests: point.requests,
})))
const statusBars = computed(() => statusGroups.map((group, index) => ({
  label: group.label,
  count: totals.value.statuses[index] ?? 0,
})))

const errors = computed(() => (totals.value.statuses[2] ?? 0) + (totals.value.statuses[3] ?? 0))
const metrics = computed(() => [
  { label: 'Всего запросов', value: number.format(totals.value.requests), note: 'Записей в выбранном периоде', icon: Activity01Icon, tone: 'blue' },
  { label: 'Подозрительные', value: number.format(totals.value.alerts), note: `${number.format(totals.value.threats.sqli)} с признаками SQL-инъекции`, icon: Shield01Icon, tone: 'rose' },
  { label: 'Ошибки HTTP', value: percent.format(totals.value.requests ? errors.value / totals.value.requests : 0), note: `${number.format(errors.value)} ответов 4xx и 5xx`, icon: AlertCircleIcon, tone: 'amber' },
  { label: 'Объём ответов', value: formatBytes(totals.value.bytes), note: 'По полю размера в журнале', icon: Database01Icon, tone: 'teal' },
])
const responses = computed(() => statusGroups.map((group, index) => ({ ...group, count: totals.value.statuses[index] ?? 0 })))
const responseGradient = computed(() => {
  if (!totals.value.requests) return '#e8ecf5'
  let start = 0
  const stops = responses.value.filter(group => group.count).map(group => {
    const from = start
    start += group.count / totals.value.requests * 100
    return `${group.color} ${from}% ${Math.min(start, 100)}%`
  })
  return stops.length === 1 ? stops[0]!.split(' ')[0] : `conic-gradient(${stops.join(', ')})`
})
</script>

<template>
  <main v-show="showLanding" class="landing-screen">
    <canvas ref="landingCanvas" class="landing-canvas" aria-hidden="true"></canvas>
    <section class="landing-content" aria-labelledby="landing-title">
      <p class="landing-eyebrow">АНАЛИТИКА ВЕБ-ЛОГОВ</p>
      <h1 id="landing-title">AIZO</h1>
      <p class="landing-description">Наблюдайте за трафиком. Находите подозрительную активность.</p>
      <RouterLink class="primary-button landing-button" :to="{ name: 'Home', query: { screen: 'dashboard' } }">
        Перейти к панели <HugeiconsIcon :icon="ArrowRight01Icon" :size="18" />
      </RouterLink>
    </section>
    <span class="landing-footer">HTTP TRAFFIC · SECURITY SIGNALS · ACCESS LOGS</span>
  </main>

  <div v-if="!showLanding" class="log-workspace">
    <aside class="log-sidebar">
      <RouterLink class="aizo-brand" :to="{ name: 'Home', query: tabQuery('overview') }" aria-label="Aizo — на обзор">
        <span class="brand-mark"><HugeiconsIcon :icon="Activity01Icon" :size="23" :stroke-width="2.1" /></span>
        <span class="brand-copy"><strong>aizo<span>.</span></strong><small>LOG ANALYTICS</small></span>
      </RouterLink>

      <p class="nav-caption">Аналитика</p>
      <nav class="log-nav" aria-label="Аналитика">
        <RouterLink
          v-for="tab in tabs" :key="tab.key" class="nav-link" :class="{ 'is-current': view === tab.key }"
          :to="{ name: 'Home', query: tabQuery(tab.key) }"
          :aria-current-value="view === tab.key ? 'page' : 'false'"
        >
          <HugeiconsIcon :icon="tab.icon" :size="20" />
          <span>{{ tab.label }}</span>
          <span v-if="tab.key === 'threats' && totals.alerts" class="nav-count">{{ number.format(totals.alerts) }}</span>
        </RouterLink>
      </nav>

      <div class="sidebar-bottom">
        <div v-if="!loading && !reportError" class="source-panel">
          <div class="source-panel-heading"><i></i>{{ isDemo ? 'Демо-режим' : 'Сохранённый отчёт' }}</div>
          <div class="source-file" :title="source.name"><HugeiconsIcon :icon="File01Icon" :size="16" /><span>{{ source.name }}</span></div>
          <p>{{ isDemo ? 'Пример журнала доступа' : formatBytes(source.size) }}</p>
        </div>
        <RouterLink class="profile-link" :to="{ name: 'Profile' }">
          <span class="profile-icon"><HugeiconsIcon :icon="UserCircleIcon" :size="19" /></span>
          <span>Профиль</span>
          <HugeiconsIcon :icon="ArrowRight01Icon" :size="15" class="profile-arrow" />
        </RouterLink>
      </div>
    </aside>

    <div class="workspace-main dashboard-island">
      <header class="workspace-header">
        <div class="breadcrumbs"><span>Аналитика</span><span class="breadcrumb-slash">/</span><strong>{{ activeTab.label }}</strong></div>
        <span class="local-status"><HugeiconsIcon :icon="Shield01Icon" :size="15" /> {{ isDemo ? 'Демо-данные' : 'Серверный анализ' }}</span>
      </header>

      <main class="dashboard-content">
        <div class="dashboard-heading">
          <div>
            <h1>{{ headings[view].title }}</h1>
            <p>{{ headings[view].description }}</p>
          </div>
          <button type="button" class="primary-button" :disabled="!!importing" @click="chooseFile"><HugeiconsIcon :icon="Upload01Icon" :size="19" /> Импортировать лог</button>
          <input ref="picker" type="file" accept=".log,.txt,text/plain" hidden @change="importFile" />
        </div>

        <div v-if="importing" class="import-status" role="status">
          <span>{{ progress < 100 ? 'Загрузка' : 'Анализ на сервере' }} <strong>{{ importing }}</strong><template v-if="progress < 100"> · {{ progress }}%</template></span>
          <progress :value="progress < 100 ? progress : undefined" max="100" aria-label="Ход импорта"></progress>
        </div>
        <p v-if="error" class="import-error" role="alert"><HugeiconsIcon :icon="AlertCircleIcon" :size="18" />{{ error }}</p>
        <p v-if="route.query.upload === '1' && !importing && !error" class="import-status" role="status">Выберите журнал. Сервер сохранит отчёт в вашем профиле.</p>

        <div v-if="loading" class="log-card entries-empty" role="status">Открываем отчёт…</div>
        <div v-else-if="reportError" class="import-error" role="alert">
          {{ reportError }} <button type="button" class="secondary-button" @click="reload++">Повторить</button>
        </div>

        <template v-else>
        <div class="dashboard-toolbar">
          <span class="range-label"><HugeiconsIcon :icon="Calendar03Icon" :size="17" /> {{ dateRange }}</span>
          <label class="filter-select period-select">
            <select v-model="period" aria-label="Период анализа">
              <option value="all">Весь период</option>
              <option value="1">Последние 24 часа</option>
              <option value="7">Последние 7 дней</option>
              <option value="30">Последние 30 дней</option>
            </select>
            <HugeiconsIcon :icon="ArrowDown01Icon" :size="14" />
          </label>
        </div>

        <template v-if="view === 'overview'">
          <section class="metrics-grid" aria-label="Показатели журнала">
            <article v-for="metric in metrics" :key="metric.label" class="log-card metric-card">
              <div class="metric-heading">
                <span class="metric-icon" :data-tone="metric.tone"><HugeiconsIcon :icon="metric.icon" :size="19" /></span>
                <h2>{{ metric.label }}</h2>
              </div>
              <strong class="metric-value">{{ metric.value }}</strong>
              <p>{{ metric.note }}</p>
            </article>
          </section>

          <div class="charts-grid">
            <div class="traffic-stack">
              <TrafficChart :points="points" />
              <TopIpsChart :entries="source.requests" />
            </div>
            <section class="log-card response-card" aria-labelledby="response-heading">
              <div class="card-heading">
                <div><h2 id="response-heading">Статусы ответов</h2><p>Распределение HTTP-кодов</p></div>
              </div>
              <div class="response-content">
                <div class="response-donut" :style="{ background: responseGradient }" aria-hidden="true">
                  <div class="donut-label"><strong>{{ number.format(totals.requests) }}</strong><span>ответов</span></div>
                </div>
                <ul class="response-legend">
                  <li v-for="group in responses.filter(group => group.label !== '1xx' || group.count)" :key="group.label">
                    <i class="legend-dot" :style="{ background: group.color }"></i>
                    <span><strong>{{ group.label }}</strong> {{ group.description }}</span>
                    <b>{{ number.format(group.count) }}</b>
                  </li>
                </ul>
              </div>
            </section>
          </div>

          <LogEntries :entries="visibleAlerts" :total="totals.alerts" :analysis-id="analysisId" view="recent" />
        </template>

        <section v-else-if="view === 'dynamics'" class="dynamic-dashboard" aria-label="Графики динамики">
          <div class="log-card dynamic-live-card">
            <div class="card-heading">
              <div>
                <p>Шаг интервала: {{ (dynamicWindow / Math.max(1, dynamicBins)).toFixed(1) }} сек</p>
              </div>
              <div class="dynamic-controls">
                <label class="date-input" title="Начальная дата и время (UTC)">
                  <span>Старт</span>
                  <input
                    v-model="dynamicStartInput"
                    type="datetime-local"
                    step="1"
                    aria-label="Начальная дата и время"
                  />
                </label>

                <label class="filter-select" title="Длина окна">
                  <select v-model.number="dynamicWindow" aria-label="Длина скользящего окна">
                    <option :value="15">15 секунд</option>
                    <option :value="30">30 секунд</option>
                    <option :value="60">60 секунд</option>
                    <option :value="120">2 минуты</option>
                    <option :value="300">5 минут</option>
                  </select>
                  <HugeiconsIcon :icon="ArrowDown01Icon" :size="14" />
                </label>

                <label class="limit-field" title="Количество интервалов">
                  <span>Интервалов</span>
                  <input
                    v-model.number="dynamicBins"
                    type="number"
                    min="2"
                    max="120"
                    aria-label="Количество интервалов"
                  />
                </label>

                <label class="filter-select" title="Скорость прокрутки">
                  <select v-model.number="dynamicSpeed" aria-label="Скорость прокрутки">
                    <option :value="0.5">0,5×</option>
                    <option :value="1">1×</option>
                    <option :value="2">2×</option>
                    <option :value="5">5×</option>
                    <option :value="10">10×</option>
                    <option :value="60">60×</option>
                  </select>
                  <HugeiconsIcon :icon="ArrowDown01Icon" :size="14" />
                </label>

                <button type="button" class="secondary-button" @click="dynamicPaused = !dynamicPaused">
                  {{ dynamicPaused ? 'Продолжить' : 'Пауза' }}
                </button>
                <button type="button" class="secondary-button" @click="dynamicChart?.reset()">
                  Сначала
                </button>
              </div>
            </div>

            <NewCurvedChart
              ref="dynamicChart"
              title="Запросы и подозрительная активность"
              :series="dynamicSeries"
              :events="dynamicEvents"
              :start-time="dynamicStartMs"
              :window-size="dynamicWindow"
              :bins="dynamicBins"
              :speed="dynamicSpeed"
              :paused="dynamicPaused"
              x-label="Время (UTC)"
              y-label="Запросы за интервал"
            />
          </div>

          <p v-if="!dynamicBuckets.length" class="log-card dynamic-empty" role="status">В выбранном периоде нет данных для построения графиков.</p>
          <div v-else class="dynamic-charts-grid">
            <BaseLinearChart
              title="История запросов и угроз"
              :series="dynamicSeries"
              :data="linearPoints"
              x-label="Время UTC"
              y-label="Количество"
              :max-points="30"
            />
            <BaseBarChart
              title="Запросы по интервалам"
              :data="intervalBars"
              x-key="label"
              y-key="requests"
              color="#4058df"
            />
            <BaseHorizontalBarChart
              title="HTTP-статусы"
              :data="statusBars"
              x-key="label"
              y-key="count"
              color="#6677e8"
            />
          </div>
        </section>

        <PathsPanel v-else-if="view === 'paths'" :analysis-id="analysisId" :from="start" :to="end" />

        <template v-else>
          <section v-if="view === 'threats'" class="threat-grid" aria-label="Сигналы по типам">
            <article v-for="[key, threat] in Object.entries(threatTypes)" :key="key" class="log-card threat-metric">
              <span class="threat-mark" :style="{ color: threat.color }"><HugeiconsIcon :icon="Shield01Icon" :size="21" /></span>
              <div><h2>{{ threat.label }}</h2><strong>{{ number.format(totals.threats[key as keyof typeof threatTypes]) }}</strong></div>
            </article>
          </section>
          <div v-if="view === 'threats'" class="log-card automation-callout">
            <span class="metric-icon" data-tone="blue"><HugeiconsIcon :icon="Activity01Icon" :size="19" /></span>
            <div><h2>Активность, похожая на ИИ-агента</h2><p>Повторяемость запросов, короткие интервалы и регулярность по источникам.</p></div>
            <button type="button" class="secondary-button" @click="automation?.open()">Открыть анализ <HugeiconsIcon :icon="ArrowRight01Icon" :size="16" /></button>
          </div>
          <LogEntries v-if="view === 'threats'" key="threats" :entries="visibleAlerts" :total="totals.alerts" :analysis-id="analysisId" view="threats" />
          <LogEntries v-else key="logs" :entries="visibleRequests" :total="totals.requests" :analysis-id="analysisId" :from="period === 'all' ? undefined : start" :to="period === 'all' ? undefined : end" view="logs" />
        </template>

        <footer class="dashboard-footer">
          <span>{{ isDemo ? 'Демонстрационные данные' : source.name }}</span>
          <span v-if="source.skipped">Пропущено строк неподдерживаемого формата · {{ number.format(source.skipped) }}</span>
        </footer>
        <AutomationDialog v-if="view === 'threats'" ref="automation" :entries="visibleAlerts" :total="totals.threats.automation" :demo="isDemo" />
        </template>
      </main>
    </div>
  </div>
</template>