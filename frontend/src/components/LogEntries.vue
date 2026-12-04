<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { ArrowDown01Icon, ArrowLeft01Icon, ArrowRight01Icon, Cancel01Icon, Search01Icon, Shield01Icon } from '@hugeicons/core-free-icons'
import { apiError, getRequests, type RequestPage } from '@/api/analyses.ts'
import { entrySignals, statusGroups, threatTypes, type LogEntry } from '@/lib/log-analysis.ts'
import IpDetailsDialog from './IpDetailsDialog.vue'

const props = defineProps<{
  entries: LogEntry[]
  total: number
  view: 'recent' | 'threats' | 'logs'
  analysisId?: string
  from?: number
  to?: number
}>()
const query = ref('')
const searchInput = ref('')
const filter = ref('')
const page = ref(1)
const detail = ref<LogEntry>()
const dialog = ref<HTMLDialogElement>()
const ipDialog = ref<InstanceType<typeof IpDetailsDialog>>()
const serverPage = ref<RequestPage>()
const pending = ref(false)
const error = ref('')
const retry = ref(0)
const pageSize = 12
const format = new Intl.NumberFormat('ru-RU')
const time = new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit', second: '2-digit', timeZone: 'UTC' })
const date = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'medium', timeZone: 'UTC' })
const threats = Object.entries(threatTypes)
const isLog = computed(() => props.view === 'logs')
const remote = computed(() => isLog.value && !!props.analysisId)
const filtered = computed(() => {
  if (remote.value) return []
  const search = query.value.trim().toLowerCase()
  return props.entries.filter(entry => {
    const signals = entrySignals(entry)
    if (filter.value && (isLog.value ? String(entry.status)[0] !== filter.value : !signals.some(signal => signal.type === filter.value))) return false
    return !search || [entry.ip, entry.target, entry.method, String(entry.status), ...signals.map(signal => signal.reason)]
      .some(value => value.toLowerCase().includes(search))
  })
})
const resultCount = computed(() => remote.value ? (serverPage.value?.total ?? 0) : filtered.value.length)
const pages = computed(() => Math.max(1, Math.ceil(resultCount.value / pageSize)))
const start = computed(() => (page.value - 1) * pageSize)
const visible = computed(() => {
  if (remote.value) return serverPage.value?.entries ?? []
  if (props.view === 'recent') return props.entries.slice(0, 5)
  return filtered.value.slice(start.value, start.value + pageSize)
})
watch([query, filter, () => props.entries, () => props.analysisId, () => props.from, () => props.to], () => { page.value = 1 })

watch(
  [remote, query, filter, start, retry, () => props.analysisId, () => props.from, () => props.to],
  ([isRemote, search, status, offset, _retry, id, from, to], _, onCleanup) => {
    pending.value = false
    error.value = ''
    serverPage.value = undefined
    if (!isRemote || !id) return

    pending.value = true
    const request = new AbortController()
    onCleanup(() => request.abort())
    void (async () => {
      try {
        const result = await getRequests(id, {
          from, to, q: search.trim() || undefined, statusClass: status ? Number(status) : undefined,
          offset, limit: pageSize,
        }, request.signal)
        if (!request.signal.aborted) serverPage.value = result
      } catch (problem) {
        if (!request.signal.aborted) error.value = apiError(problem, 'Не удалось прочитать записи журнала.')
      } finally {
        if (!request.signal.aborted) pending.value = false
      }
    })()
  },
  { immediate: true },
)

function displayedThreat(entry: LogEntry) {
  const signals = entrySignals(entry)
  return signals.find(signal => signal.type === filter.value) ?? signals[0]
}

async function openEntry(entry: LogEntry) {
  detail.value = entry
  await nextTick()
  dialog.value?.showModal()
}
</script>

<template>
  <section class="log-card entry-card" aria-labelledby="entry-heading">
    <div class="card-heading entries-heading">
      <div>
        <h2 id="entry-heading">{{ view === 'recent' ? 'Последние угрозы' : view === 'threats' ? 'Сигналы безопасности' : 'Записи журнала' }}</h2>
        <p v-if="view === 'recent'">Запросы, отмеченные правилами обнаружения</p>
        <p v-else-if="!remote && entries.length < total">Доступно для поиска {{ format.format(entries.length) }} последних записей из {{ format.format(total) }} за период</p>
        <p v-else>{{ format.format(total) }} за выбранный период</p>
      </div>
      <RouterLink v-if="view === 'recent'" class="secondary-button all-threats" :to="{ name: 'Home', query: { view: 'threats', analysis: analysisId } }">
        Все угрозы <HugeiconsIcon :icon="ArrowRight01Icon" :size="16" />
      </RouterLink>
      <form v-else class="entry-filters" @submit.prevent="query = searchInput">
        <label class="table-search">
          <HugeiconsIcon :icon="Search01Icon" :size="17" />
          <input v-model="searchInput" type="search" aria-label="Поиск по записям" placeholder="Поиск по IP или запросу" maxlength="256" />
        </label>
        <label class="filter-select">
          <select v-model="filter" :aria-label="isLog ? 'Класс HTTP-статуса' : 'Тип угрозы'">
            <option value="">{{ isLog ? 'Все статусы' : 'Все типы' }}</option>
            <template v-if="isLog">
              <option v-for="group in statusGroups" :key="group.label" :value="group.label[0]">{{ group.label }}</option>
            </template>
            <template v-else>
              <option v-for="[key, threat] in threats" :key="key" :value="key">{{ threat.label }}</option>
            </template>
          </select>
          <HugeiconsIcon :icon="ArrowDown01Icon" :size="14" />
        </label>
        <button type="submit" class="secondary-button">Найти</button>
      </form>
    </div>

    <div v-if="pending" class="entries-empty" role="status">Читаем записи журнала…</div>
    <div v-else-if="error" class="entries-empty" role="alert">
      {{ error }} <button type="button" class="secondary-button" @click="retry++">Повторить</button>
    </div>
    <div v-else-if="visible.length" class="entries-scroll" tabindex="0" aria-label="Таблица записей">
      <table class="entries-table" :class="{ 'logs-table': isLog }" role="table">
        <thead role="rowgroup">
          <tr role="row">
            <th scope="col" role="columnheader">Время (UTC)</th>
            <th v-if="!isLog" scope="col" role="columnheader">Тип угрозы</th>
            <th scope="col" role="columnheader">IP-адрес</th>
            <th scope="col" role="columnheader">Запрос</th>
            <th scope="col" role="columnheader">{{ isLog ? 'HTTP-статус' : 'Риск' }}</th>
            <th scope="col" role="columnheader"><span class="sr-only">Действие</span></th>
          </tr>
        </thead>
        <tbody role="rowgroup">
          <tr v-for="entry in visible" :key="entry.line" role="row">
            <td class="entry-time" role="cell">{{ time.format(entry.time) }} <span>{{ date.format(entry.time) }}</span></td>
            <td v-if="!isLog" class="entry-threat" role="cell">
              <template v-if="displayedThreat(entry)">
                <i :style="{ backgroundColor: threatTypes[displayedThreat(entry)!.type].color }"></i>{{ threatTypes[displayedThreat(entry)!.type].label }}
                <span v-if="entrySignals(entry).length > 1" class="additional-signals">+{{ entrySignals(entry).length - 1 }}</span>
              </template>
            </td>
            <td class="entry-ip" role="cell">
              <button type="button" class="ip-link" :aria-label="`Сведения об IP ${entry.ip}`" @click="ipDialog?.open(entry.ip)">{{ entry.ip }}</button>
            </td>
            <td class="entry-request" role="cell">
              <button type="button" class="request-link" :aria-label="`Открыть запрос, строка ${entry.line}`" @click="openEntry(entry)">
                <span class="method-tag" :data-method="entry.method">{{ entry.method }}</span>
                <code :title="entry.target">{{ entry.target }}</code>
              </button>
            </td>
            <td v-if="isLog" class="entry-status" role="cell"><span class="http-tag" :data-class="String(entry.status)[0]">{{ entry.status }}</span></td>
            <td v-else class="entry-status" role="cell"><span v-if="displayedThreat(entry)" class="risk-tag" :data-risk="threatTypes[displayedThreat(entry)!.type].severity">{{ threatTypes[displayedThreat(entry)!.type].severity }}</span></td>
            <td class="entry-action" role="cell">
              <button type="button" aria-label="Подробнее о запросе" class="icon-button" @click="openEntry(entry)">
                <HugeiconsIcon :icon="ArrowRight01Icon" :size="16" />
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div v-else class="entries-empty">
      <HugeiconsIcon :icon="isLog ? Search01Icon : Shield01Icon" :size="24" />
      <strong>{{ query || filter ? 'Совпадений нет' : isLog ? 'Записей нет' : 'Нет сигналов за этот период' }}</strong>
      <p v-if="query || filter">Измените поисковый запрос или сбросьте фильтр.</p>
      <p v-else-if="total && !remote">Записи за этот период не попали в список последних событий.</p>
    </div>

    <div v-if="view !== 'recent' && resultCount && !pending" class="entries-footer">
      <span>{{ format.format(start + 1) }}–{{ format.format(start + visible.length) }} из {{ format.format(resultCount) }}</span>
      <div class="pagination" aria-label="Страницы записей">
        <button type="button" class="icon-button" aria-label="Предыдущая страница" :disabled="page === 1" @click="page--">
          <HugeiconsIcon :icon="ArrowLeft01Icon" :size="16" />
        </button>
        <span>{{ page }} / {{ pages }}</span>
        <button type="button" class="icon-button" aria-label="Следующая страница" :disabled="page >= pages" @click="page++">
          <HugeiconsIcon :icon="ArrowRight01Icon" :size="16" />
        </button>
      </div>
    </div>

    <dialog ref="dialog" class="entry-dialog" aria-labelledby="detail-heading" @click.self="dialog?.close()">
      <div v-if="detail" class="entry-dialog-body">
        <div class="card-heading">
          <div>
            <h2 id="detail-heading">Детали запроса</h2>
            <p>Строка {{ format.format(detail.line) }} · {{ date.format(detail.time) }}, {{ time.format(detail.time) }} UTC</p>
          </div>
          <button type="button" class="icon-button" aria-label="Закрыть" autofocus @click="dialog?.close()"><HugeiconsIcon :icon="Cancel01Icon" :size="20" /></button>
        </div>
        <div v-for="signal in entrySignals(detail)" :key="signal.type" class="detection-summary">
          <HugeiconsIcon :icon="Shield01Icon" :size="20" />
          <div>
            <strong>{{ threatTypes[signal.type].label }}</strong>
            <p>{{ signal.reason }}</p>
            <p v-if="signal.score != null">Оценка автоматизации · {{ signal.score }} / 100</p>
          </div>
        </div>
        <dl class="entry-details">
          <div><dt>Источник</dt><dd><button type="button" class="ip-link" @click="ipDialog?.open(detail.ip)">{{ detail.ip }}</button></dd></div>
          <div><dt>HTTP-статус</dt><dd>{{ detail.status }}</dd></div>
          <div><dt>Размер ответа</dt><dd>{{ format.format(detail.bytes) }} Б</dd></div>
        </dl>
        <h3>HTTP-запрос</h3>
        <pre><code>{{ detail.method }} {{ detail.target }}</code></pre>
      </div>
    </dialog>
    <IpDetailsDialog ref="ipDialog" :demo="!analysisId" />
  </section>
</template>
