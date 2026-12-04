<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { ArrowDown01Icon, ArrowLeft01Icon, ArrowRight01Icon, Cancel01Icon, Search01Icon, Shield01Icon } from '@hugeicons/core-free-icons'
import { statusGroups, threatTypes, type LogEntry } from '@/lib/log-analysis.ts'

const props = defineProps<{
  entries: LogEntry[]
  total: number
  view: 'recent' | 'threats' | 'logs'
}>()
const query = ref('')
const filter = ref('')
const page = ref(1)
const detail = ref<LogEntry>()
const dialog = ref<HTMLDialogElement>()
const pageSize = 12
const format = new Intl.NumberFormat('ru-RU')
const time = new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit', second: '2-digit', timeZone: 'UTC' })
const date = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'medium', timeZone: 'UTC' })
const threats = Object.entries(threatTypes)
const isLog = computed(() => props.view === 'logs')
const filtered = computed(() => {
  const search = query.value.trim().toLowerCase()
  return props.entries.filter(entry => {
    if (filter.value && (isLog.value ? String(entry.status)[0] !== filter.value : entry.threat?.type !== filter.value)) return false
    return !search || [entry.ip, entry.target, entry.method, String(entry.status), entry.threat?.reason ?? '']
      .some(value => value.toLowerCase().includes(search))
  })
})
const pages = computed(() => Math.max(1, Math.ceil(filtered.value.length / pageSize)))
const start = computed(() => (page.value - 1) * pageSize)
const visible = computed(() => props.view === 'recent' ? props.entries.slice(0, 5) : filtered.value.slice(start.value, start.value + pageSize))
watch([query, filter, () => props.entries], () => { page.value = 1 })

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
        <p v-else-if="entries.length < total">Доступно для поиска {{ format.format(entries.length) }} последних записей из {{ format.format(total) }} за период</p>
        <p v-else>{{ format.format(total) }} за выбранный период</p>
      </div>
      <RouterLink v-if="view === 'recent'" class="secondary-button all-threats" :to="{ name: 'Home', query: { view: 'threats' } }">
        Все угрозы <HugeiconsIcon :icon="ArrowRight01Icon" :size="16" />
      </RouterLink>
      <div v-else class="entry-filters">
        <label class="table-search">
          <HugeiconsIcon :icon="Search01Icon" :size="17" />
          <input v-model="query" type="search" aria-label="Поиск по записям" placeholder="Поиск по IP или запросу" />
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
      </div>
    </div>

    <div v-if="visible.length" class="entries-scroll" tabindex="0" aria-label="Таблица записей">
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
            <td v-if="!isLog && entry.threat" class="entry-threat" role="cell"><i :style="{ backgroundColor: threatTypes[entry.threat.type].color }"></i>{{ threatTypes[entry.threat.type].label }}</td>
            <td class="entry-ip" role="cell">{{ entry.ip }}</td>
            <td class="entry-request" role="cell">
              <button type="button" class="request-link" :aria-label="`Открыть запрос, строка ${entry.line}`" @click="openEntry(entry)">
                <span class="method-tag" :data-method="entry.method">{{ entry.method }}</span>
                <code :title="entry.target">{{ entry.target }}</code>
              </button>
            </td>
            <td v-if="isLog" class="entry-status" role="cell"><span class="http-tag" :data-class="String(entry.status)[0]">{{ entry.status }}</span></td>
            <td v-else-if="entry.threat" class="entry-status" role="cell"><span class="risk-tag" :data-risk="threatTypes[entry.threat.type].severity">{{ threatTypes[entry.threat.type].severity }}</span></td>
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
      <p v-else-if="total">Записи за этот период не попали в список последних событий.</p>
    </div>

    <div v-if="view !== 'recent' && filtered.length" class="entries-footer">
      <span>{{ format.format(start + 1) }}–{{ format.format(start + visible.length) }} из {{ format.format(filtered.length) }}</span>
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
        <div v-if="detail.threat" class="detection-summary">
          <HugeiconsIcon :icon="Shield01Icon" :size="20" />
          <div>
            <strong>{{ threatTypes[detail.threat.type].label }}</strong>
            <p>{{ detail.threat.reason }}. Совпадение с правилом требует проверки.</p>
          </div>
        </div>
        <dl class="entry-details">
          <div><dt>Источник</dt><dd>{{ detail.ip }}</dd></div>
          <div><dt>HTTP-статус</dt><dd>{{ detail.status }}</dd></div>
          <div><dt>Размер ответа</dt><dd>{{ format.format(detail.bytes) }} Б</dd></div>
        </dl>
        <h3>HTTP-запрос</h3>
        <pre><code>{{ detail.method }} {{ detail.target }}</code></pre>
      </div>
    </dialog>
  </section>
</template>
