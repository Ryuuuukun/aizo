<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, useId } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Cancel01Icon, Shield01Icon } from '@hugeicons/core-free-icons'
import { apiError, getIp, type IpInfo } from '@/api/analyses.ts'

const props = defineProps<{ demo: boolean }>()
const titleId = useId()
const dialog = ref<HTMLDialogElement>()
const address = ref('')
const info = shallowRef<IpInfo>()
const loading = ref(false)
const message = ref('')
let request: AbortController | undefined

const fields = computed(() => {
  const data = info.value
  if (!data) return []
  return [
    { label: 'Страна регистрации', value: [data.country, data.countryCode].filter(Boolean).join(' · ') },
    { label: 'Держатель сети', value: data.organization },
    { label: 'Имя сети', value: data.networkName },
    { label: 'Реестровый идентификатор', value: data.handle },
    { label: 'Диапазон IP', value: [data.startAddress, data.endAddress].filter(Boolean).join(' — ') },
    { label: 'Префиксы CIDR', value: data.cidrs.join(', ') },
    { label: 'Тип сети', value: data.networkType },
    { label: 'Версия IP', value: data.ipVersion },
    { label: 'Родительская сеть', value: data.parentHandle },
    { label: 'Статусы', value: data.statuses.join(', ') },
    { label: 'Регистратор', value: data.registry },
  ].filter(field => field.value)
})
const source = computed(() => {
  try {
    const url = new URL(info.value?.source ?? '')
    return url.protocol === 'https:' ? url.href : undefined
  } catch {
    return undefined
  }
})

async function open(ip: string) {
  request?.abort()
  address.value = ip
  info.value = undefined
  message.value = ''
  loading.value = !props.demo
  await nextTick()
  if (!dialog.value) return
  if (!dialog.value.open) dialog.value.showModal()
  if (props.demo) {
    message.value = 'Демонстрационный IP из диапазона, зарезервированного для документации.'
    return
  }

  const lookup = new AbortController()
  request = lookup
  try {
    const result = await getIp(ip, lookup.signal)
    if (!lookup.signal.aborted) info.value = result
  } catch (problem) {
    if (!lookup.signal.aborted) message.value = apiError(problem, 'Сведения об IP сейчас недоступны.')
  } finally {
    if (request === lookup) loading.value = false
  }
}

onUnmounted(() => request?.abort())
defineExpose({ open })
</script>

<template>
  <dialog ref="dialog" class="entry-dialog ip-dialog" :aria-labelledby="titleId" @close="request?.abort()" @click.self="dialog?.close()">
    <div class="entry-dialog-body">
      <div class="card-heading">
        <div>
          <h2 :id="titleId">Сведения об IP</h2>
          <p class="ip-heading-address">{{ address }}</p>
        </div>
        <button type="button" class="icon-button" aria-label="Закрыть сведения об IP" autofocus @click="dialog?.close()">
          <HugeiconsIcon :icon="Cancel01Icon" :size="20" />
        </button>
      </div>
      <p v-if="loading" role="status">Запрашиваем регистрационные данные…</p>
      <p v-else-if="message || info?.message" class="ip-notice" role="status">
        <HugeiconsIcon :icon="Shield01Icon" :size="18" />{{ message || info?.message }}
      </p>
      <template v-if="info">
        <dl v-if="fields.length" class="ip-fields">
          <div v-for="field in fields" :key="field.label"><dt>{{ field.label }}</dt><dd>{{ field.value }}</dd></div>
        </dl>
        <section v-if="info.descriptions.length" class="ip-detail-section">
          <h3>Описание сети</h3>
          <p v-for="(description, index) in info.descriptions" :key="index">{{ description }}</p>
        </section>
        <section v-if="info.entities.length" class="ip-detail-section">
          <h3>Участники регистрации</h3>
          <ul><li v-for="(entity, index) in info.entities" :key="index">{{ entity.name || entity.handle }} <span>{{ entity.roles.join(', ') }}</span></li></ul>
        </section>
        <section v-if="info.events.length" class="ip-detail-section">
          <h3>События в реестре</h3>
          <ul><li v-for="(event, index) in info.events" :key="index">{{ event.action }} <time>{{ event.date }}</time></li></ul>
        </section>
        <a v-if="source" class="source-link" :href="source" rel="noopener noreferrer" target="_blank">Открыть запись RDAP</a>
        <p v-if="info.scope === 'public'" class="ip-note">Страна относится к регистрации сети. Фактическое местоположение клиента может отличаться.</p>
      </template>
    </div>
  </dialog>
</template>
