<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Activity01Icon, ArrowLeft01Icon, ArrowRight01Icon, File01Icon, Shield01Icon, Upload01Icon } from '@hugeicons/core-free-icons'
import { apiError, getAnalyses, type AnalysisSummary } from '@/api/analyses.ts'
import { useAuthStore } from '@/store/auth.ts'
import './dashboard.css'

const auth = useAuthStore()
const history = shallowRef<AnalysisSummary[]>([])
const pending = ref(true)
const error = ref('')
const number = new Intl.NumberFormat('ru-RU')
const date = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'medium', timeStyle: 'short' })
const name = computed(() => auth.user?.name || auth.user?.username || 'Пользователь')
const metrics = computed(() => [
  { label: 'Импорты', count: history.value.length, icon: File01Icon, tone: 'blue' },
  { label: 'Запросы в журнале', count: history.value.reduce((sum, item) => sum + item.requestCount, 0), icon: Activity01Icon, tone: 'teal' },
  { label: 'Подозрительные запросы', count: history.value.reduce((sum, item) => sum + item.alertCount, 0), icon: Shield01Icon, tone: 'rose' },
])
let request: AbortController | undefined

async function loadHistory() {
  request?.abort()
  const load = new AbortController()
  request = load
  pending.value = true
  error.value = ''
  try {
    history.value = await getAnalyses(load.signal)
  } catch (problem) {
    if (!load.signal.aborted) error.value = apiError(problem, 'Не удалось получить историю профиля.')
  } finally {
    if (request === load) pending.value = false
  }
}

onMounted(loadHistory)
onUnmounted(() => request?.abort())
</script>

<template>
  <div class="log-workspace profile-workspace">
    <header class="workspace-header">
      <RouterLink class="secondary-button" :to="{ name: 'Home', query: { screen: 'dashboard' } }"><HugeiconsIcon :icon="ArrowLeft01Icon" :size="16" /> К аналитике</RouterLink>
      <button type="button" class="secondary-button" @click="auth.logout()">Выйти</button>
    </header>

    <main class="dashboard-content">
      <div class="dashboard-heading">
        <div><h1>Профиль</h1><p>Учётная запись и сохранённые результаты анализа.</p></div>
        <RouterLink class="primary-button" :to="{ name: 'Home', query: { upload: '1' } }">
          <HugeiconsIcon :icon="Upload01Icon" :size="18" /> Импортировать лог
        </RouterLink>
      </div>

      <section class="log-card profile-user" aria-labelledby="account-name">
        <span class="profile-avatar" aria-hidden="true">{{ name.slice(0, 1).toLocaleUpperCase('ru-RU') }}</span>
        <div>
          <h2 id="account-name">{{ name }}</h2>
          <p v-if="auth.user?.email">{{ auth.user.email }}</p>
        </div>
        <span class="local-status"><HugeiconsIcon :icon="Shield01Icon" :size="16" /> Keycloak</span>
      </section>

      <section v-if="!pending && !error" class="metrics-grid profile-metrics" aria-label="Активность профиля">
        <article v-for="metric in metrics" :key="metric.label" class="log-card metric-card">
          <div class="metric-heading">
            <span class="metric-icon" :data-tone="metric.tone"><HugeiconsIcon :icon="metric.icon" :size="18" /></span>
            <h2>{{ metric.label }}</h2>
          </div>
          <strong class="metric-value">{{ number.format(metric.count) }}</strong>
        </article>
      </section>

      <section class="log-card profile-history" aria-labelledby="history-heading">
        <div class="card-heading">
          <div><h2 id="history-heading">История анализа</h2><p>Импортированные журналы и отчёты по запросам.</p></div>
        </div>
        <div v-if="pending" class="entries-empty" role="status">Загружаем историю…</div>
        <div v-else-if="error" class="entries-empty" role="alert">
          {{ error }} <button type="button" class="secondary-button" @click="loadHistory">Повторить</button>
        </div>
        <ul v-else-if="history.length" class="history-list">
          <li v-for="item in history" :key="item.id">
            <RouterLink class="history-link" :to="{ name: 'Home', query: { analysis: item.id } }">
              <span class="metric-icon" data-tone="blue"><HugeiconsIcon :icon="File01Icon" :size="17" /></span>
              <span class="history-file"><strong>{{ item.name }}</strong><time :datetime="item.importedAt">{{ date.format(new Date(item.importedAt)) }}</time></span>
              <span class="history-counts">
                <span>{{ number.format(item.requestCount) }} запросов</span>
                <span>{{ number.format(item.alertCount) }} подозрительных</span>
              </span>
              <HugeiconsIcon :icon="ArrowRight01Icon" :size="17" />
            </RouterLink>
          </li>
        </ul>
        <div v-else class="entries-empty">
          <HugeiconsIcon :icon="File01Icon" :size="23" />
          <strong>История пока пуста</strong>
          <p>Импортируйте журнал, чтобы сохранить первый отчёт.</p>
        </div>
      </section>
    </main>
  </div>
</template>
