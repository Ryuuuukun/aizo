<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef, watch } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Folder01Icon } from '@hugeicons/core-free-icons'
import { apiError, getPaths, type PathFilters, type PathTraffic } from '@/api/analyses.ts'
import { demoPaths } from '@/lib/demo-log.ts'
import { statusGroups } from '@/lib/log-analysis.ts'
import BaseHorizontalBarChart from './charts/BaseHorizontalBarChart.vue'

const props = defineProps<{ analysisId?: string; from: number; to: number }>()
const mode = ref<'directory' | 'path'>('directory')
const prefix = ref('')
const method = ref('')
const statusClass = ref('')
const from = ref('')
const to = ref('')
const limit = ref(15)
const result = shallowRef<PathTraffic>()
const pending = ref(false)
const error = ref('')
const number = new Intl.NumberFormat('ru-RU')
const maxCount = computed(() => Math.max(1, ...(result.value?.items.map(item => item.count) ?? [])))
let query: AbortController | undefined

async function load() {
  query?.abort()
  query = undefined
  const start = from.value ? Date.parse(from.value + 'Z') : props.from
  const end = to.value ? Date.parse(to.value + 'Z') : props.to
  const path = prefix.value.trim()
  result.value = undefined
  pending.value = false
  error.value = ''
  if (!Number.isFinite(start) || !Number.isFinite(end) || start >= end) {
    error.value = 'Начало периода должно быть раньше окончания.'
    return
  }
  if (path && !path.startsWith('/')) {
    error.value = 'Префикс пути должен начинаться с /.'
    return
  }

  const filters: PathFilters = {
    from: start, to: end, directory: mode.value === 'directory',
    prefix: path || undefined, method: method.value || undefined,
    statusClass: statusClass.value ? Number(statusClass.value) : undefined, limit: limit.value,
  }
  if (!props.analysisId) {
    result.value = demoPaths(filters)
    return
  }

  const request = new AbortController()
  query = request
  pending.value = true
  try {
    const data = await getPaths(props.analysisId, filters, request.signal)
    if (!request.signal.aborted) result.value = data
  } catch (problem) {
    if (!request.signal.aborted) error.value = apiError(problem, 'Не удалось построить диаграмму. Повторите запрос.')
  } finally {
    if (query === request) pending.value = false
  }
}

function reset() {
  prefix.value = ''
  method.value = ''
  statusClass.value = ''
  from.value = ''
  to.value = ''
  limit.value = 15
  void load()
}

watch([() => props.analysisId, () => props.from, () => props.to], reset, { immediate: true })
onUnmounted(() => query?.abort())
</script>

<template>
  <section class="log-card paths-card" aria-labelledby="paths-heading">
    <div class="card-heading">
      <div>
        <h2 id="paths-heading">Запросы по путям</h2>
        <p>Параметры запроса исключаются при группировке.</p>
      </div>
      <div class="chart-switch" role="group" aria-label="Глубина группировки">
        <button type="button" :aria-pressed="mode === 'directory'" @click="mode = 'directory'; load()">Первый уровень</button>
        <button type="button" :aria-pressed="mode === 'path'" @click="mode = 'path'; load()">Полный путь</button>
      </div>
    </div>

    <form class="path-filters" @submit.prevent="load">
      <label class="analysis-field wide-field">Префикс пути
        <input v-model="prefix" placeholder="/api" maxlength="1024" />
      </label>
      <label class="analysis-field">Метод
        <select v-model="method">
          <option value="">Любой</option>
          <option v-for="name in ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS', 'CONNECT', 'TRACE']" :key="name">{{ name }}</option>
        </select>
      </label>
      <label class="analysis-field">HTTP-статус
        <select v-model="statusClass">
          <option value="">Все</option>
          <option v-for="group in statusGroups" :key="group.label" :value="group.label[0]">{{ group.label }}</option>
        </select>
      </label>
      <label class="analysis-field">С (UTC)
        <input v-model="from" type="datetime-local" />
      </label>
      <label class="analysis-field">До (UTC)
        <input v-model="to" type="datetime-local" />
      </label>
      <label class="analysis-field">Строк на диаграмме
        <select v-model.number="limit">
          <option v-for="amount in [10, 15, 25, 50]" :key="amount">{{ amount }}</option>
        </select>
      </label>
      <div class="path-filter-actions">
        <button type="submit" class="primary-button">Применить</button>
        <button type="button" class="secondary-button" @click="reset">Сбросить</button>
      </div>
    </form>

    <p v-if="error" class="import-error" role="alert">{{ error }}</p>
    <div v-else-if="pending" class="entries-empty" role="status">Строим диаграмму по журналу…</div>
    <template v-else-if="result?.items.length">
      <div class="path-chart-summary">
        <strong>{{ number.format(result.total) }} запросов</strong>
        <span>{{ number.format(result.items.length) }} из {{ number.format(result.distinct) }} групп</span>
      </div>
      <BaseHorizontalBarChart
        :data="result.items" x-key="path" y-key="count" color="#546ce3" labels-below
        aria-label="Распределение запросов по путям"
      />
      <ol class="path-chart" aria-label="Распределение запросов по путям">
        <li v-for="row in result.items" :key="row.path">
          <div class="path-row-heading">
            <code>{{ row.path }}</code>
            <b>{{ number.format(row.count) }}</b>
          </div>
          <div class="path-bar-track" aria-hidden="true">
            <span :style="{ width: (100 * row.count / maxCount) + '%' }"></span>
          </div>
        </li>
      </ol>
    </template>
    <div v-else class="entries-empty"><HugeiconsIcon :icon="Folder01Icon" :size="24" /><strong>По этим фильтрам запросов нет</strong></div>
  </section>
</template>
