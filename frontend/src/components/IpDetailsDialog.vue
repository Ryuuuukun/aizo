<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, useId } from 'vue'
import { HugeiconsIcon } from '@hugeicons/vue'
import { Cancel01Icon, Shield01Icon } from '@hugeicons/core-free-icons'
import { apiError, getIp, getIpLocation, type IpInfo, type IpLocation } from '@/api/analyses.ts'

const props = defineProps<{ demo: boolean }>()
const titleId = useId()
const dialog = ref<HTMLDialogElement>()
const address = ref('')
const info = shallowRef<IpInfo>()
const geo = shallowRef<IpLocation>()
const loading = ref(false)
const message = ref('')
const rdapLoading = ref(false)
const rdapMessage = ref('')
let locationRequest: AbortController | undefined
let rdapRequest: AbortController | undefined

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
function httpsLink(value?: string) {
  try {
    const url = new URL(value ?? '')
    return url.protocol === 'https:' ? url.href : undefined
  } catch {
    return undefined
  }
}

const source = computed(() => httpsLink(info.value?.source))
const geoSource = computed(() => httpsLink(geo.value?.source))

function abortRequests() {
  locationRequest?.abort()
  rdapRequest?.abort()
}

async function open(ip: string) {
  abortRequests()
  address.value = ip
  info.value = undefined
  geo.value = undefined
  message.value = ''
  rdapMessage.value = ''
  loading.value = !props.demo
  rdapLoading.value = false
  await nextTick()
  if (!dialog.value || ip !== address.value) return
  if (!dialog.value.open) dialog.value.showModal()
  if (props.demo) {
    message.value = 'Демонстрационный IP из диапазона, зарезервированного для документации.'
    return
  }

  const lookup = new AbortController()
  locationRequest = lookup
  try {
    const result = await getIpLocation(ip, lookup.signal)
    if (!lookup.signal.aborted) geo.value = result
  } catch (problem) {
    if (!lookup.signal.aborted) message.value = apiError(problem, 'Не удалось получить геолокацию из локальной базы.')
  } finally {
    if (locationRequest === lookup) loading.value = false
  }
}

async function loadRegistration() {
  if (rdapLoading.value) return
  rdapRequest?.abort()
  const lookup = new AbortController()
  rdapRequest = lookup
  rdapLoading.value = true
  rdapMessage.value = ''
  try {
    const result = await getIp(address.value, lookup.signal)
    if (!lookup.signal.aborted) info.value = result
  } catch (problem) {
    if (!lookup.signal.aborted) rdapMessage.value = apiError(problem, 'Регистрационные данные сейчас недоступны.')
  } finally {
    if (rdapRequest === lookup) rdapLoading.value = false
  }
}

onUnmounted(abortRequests)
defineExpose({ open })
</script>

<template>
  <dialog ref="dialog" class="entry-dialog ip-dialog" :aria-labelledby="titleId" @close="abortRequests" @click.self="dialog?.close()">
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
      <p v-if="loading" role="status">Проверяем локальную базу…</p>
      <p v-else-if="message || geo?.message" class="ip-notice" role="status">
        <HugeiconsIcon :icon="Shield01Icon" :size="18" />{{ message || geo?.message }}
      </p>
      <section v-else-if="geo?.available" class="ip-geolocation">
        <h3>Геолокация по локальной базе</h3>
        <dl class="ip-fields">
          <div>
            <dt>Страна</dt>
            <dd>{{ [geo.country, geo.countryCode].filter(Boolean).join(' · ') || 'Нет данных' }}</dd>
          </div>
          <div><dt>Регион</dt><dd>{{ geo.region || 'Нет данных' }}</dd></div>
          <div v-if="geo.city"><dt>Город</dt><dd>{{ geo.city }}</dd></div>
        </dl>
        <p class="ip-note">
          <a v-if="geoSource" class="source-link" :href="geoSource" rel="noopener noreferrer" target="_blank">{{ geo.dataset }}</a>
          <span v-if="geo.databaseDate"> · База от {{ geo.databaseDate }}</span>
        </p>
      </section>
      <div v-if="geo?.scope === 'public'" class="ip-registration-heading">
        <h3>Регистрация сети</h3>
        <button v-if="!info?.available" type="button" class="secondary-button" :disabled="rdapLoading" @click="loadRegistration">
          {{ rdapLoading ? 'Запрашиваем…' : 'Запросить RDAP' }}
        </button>
      </div>
      <p v-if="rdapMessage || info?.message" class="ip-notice" role="status">
        <HugeiconsIcon :icon="Shield01Icon" :size="18" />{{ rdapMessage || info?.message }}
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
      </template>
    </div>
  </dialog>
</template>
