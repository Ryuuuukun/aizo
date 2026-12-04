<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Activity01Icon, Cancel01Icon } from '@hugeicons/core-free-icons'
import { entrySignals, type LogEntry, type Threat } from '@/lib/log-analysis.ts'
import IpDetailsDialog from './IpDetailsDialog.vue'

const props = defineProps<{ entries: LogEntry[]; total: number; demo: boolean }>()
const titleId = useId()
const dialog = ref<HTMLDialogElement>()
const ipDialog = ref<InstanceType<typeof IpDetailsDialog>>()
const number = new Intl.NumberFormat('ru-RU')
const time = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'short', timeStyle: 'medium', timeZone: 'UTC' })
const rows = computed(() => {
  const found: { entry: LogEntry; signal: Threat }[] = []
  for (const entry of props.entries) {
    const signal = entrySignals(entry).find(item => item.type === 'automation')
    if (signal && found.length < 100) found.push({ entry, signal })
  }
  return found
})

defineExpose({ open: () => dialog.value?.showModal() })
</script>

<template>
  <dialog ref="dialog" class="entry-dialog automation-dialog" :aria-labelledby="titleId" @click.self="dialog?.close()">
    <div class="entry-dialog-body">
      <header class="card-heading">
        <div class="automation-heading">
          <span class="metric-icon" data-tone="blue"><HugeiconsIcon :icon="Activity01Icon" :size="18" /></span>
          <div>
            <h2 :id="titleId">Анализ автоматизации</h2>
            <p>Признаки активности, похожей на бота или ИИ-агента</p>
          </div>
        </div>
        <button type="button" class="icon-button" aria-label="Закрыть анализ автоматизации" autofocus @click="dialog?.close()">
          <HugeiconsIcon :icon="Cancel01Icon" :size="20" />
        </button>
      </header>
      <div class="automation-summary">
        <strong>{{ number.format(total) }}</strong>
        <span>запросов с признаками автоматизации за выбранный период</span>
      </div>
      <p class="ip-note">Оценка показывает, насколько выражены признаки повторяемости, частоты и регулярности запросов. Источник активности требует проверки.</p>
      <section v-if="rows.length" class="automation-results" aria-label="Запросы с признаками автоматизации">
        <p v-if="rows.length < total" class="ip-note">Показано {{ number.format(rows.length) }} последних совпадений из {{ number.format(total) }}.</p>
        <article v-for="{ entry, signal } in rows" :key="entry.line" class="automation-event">
          <div class="automation-event-top">
            <button type="button" class="ip-link" @click="ipDialog?.open(entry.ip)">{{ entry.ip }}</button>
            <time>{{ time.format(entry.time) }} UTC</time>
            <span v-if="signal.score != null" class="automation-score">{{ signal.score }} / 100</span>
          </div>
          <p>{{ signal.reason }}</p>
          <details>
            <summary>HTTP-запрос · строка {{ number.format(entry.line) }}</summary>
            <pre><code>{{ entry.method }} {{ entry.target }} · {{ entry.status }}</code></pre>
          </details>
        </article>
      </section>
      <div v-else class="entries-empty">За этот период нет доступных записей с признаками автоматизации.</div>
    </div>
  </dialog>
  <IpDetailsDialog ref="ipDialog" :demo="demo" />
</template>
