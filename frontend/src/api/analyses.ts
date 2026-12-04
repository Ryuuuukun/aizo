import { isAxiosError } from 'axios'
import client from './axios.ts'
import type { LogEntry, LogReport } from '@/lib/log-analysis.ts'

export interface AnalysisSummary {
  id: string
  name: string
  size: number
  importedAt: string
  requestCount: number
  alertCount: number
}

export interface RequestPage {
  entries: LogEntry[]
  total: number
  offset: number
  limit: number
}

export interface PathFilters {
  from?: number
  to?: number
  directory: boolean
  prefix?: string
  method?: string
  statusClass?: number
  limit: number
}

export interface PathTraffic {
  total: number
  distinct: number
  items: { path: string; count: number }[]
}

export interface IpStats {
  ip: string
  count: number
}

export interface IpCountry {
  countryCode: string
  country: string
  ipCount: number
}

export interface TopIpsResponse {
  items: IpStats[]
  countries: IpCountry[]
}

export interface IpInfo {
  address: string
  scope: 'public' | 'private' | 'special'
  countryCode?: string
  country?: string
  organization?: string
  networkName?: string
  handle?: string
  ipVersion?: string
  networkType?: string
  parentHandle?: string
  startAddress?: string
  endAddress?: string
  cidrs: string[]
  statuses: string[]
  descriptions: string[]
  entities: { handle?: string; name?: string; roles: string[] }[]
  events: { action: string; date: string }[]
  registry?: string
  source?: string
  available: boolean
  message?: string
}

export interface IpLocation {
  scope: IpInfo['scope']
  countryCode?: string
  country?: string
  region?: string
  city?: string
  dataset?: string
  databaseDate?: string
  source?: string
  available: boolean
  message?: string
}

const resource = (id: string) => `/analyses/${encodeURIComponent(id)}`

export async function uploadAnalysis(file: File, onProgress: (progress: number) => void, signal: AbortSignal) {
  const form = new FormData()
  form.append('file', file)
  const response = await client.post<AnalysisSummary>('/analyses', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    signal,
    onUploadProgress: ({ progress }) => {
      if (progress !== undefined) onProgress(Math.round(progress * 100))
    },
  })
  return response.data
}

export async function getAnalyses(signal: AbortSignal) {
  return (await client.get<AnalysisSummary[]>('/analyses', { signal })).data
}

export async function getAnalysis(id: string, signal: AbortSignal) {
  return (await client.get<LogReport>(resource(id), { signal })).data
}

export async function getRequests(id: string, params: {
  from?: number; to?: number; q?: string; statusClass?: number; offset: number; limit: number
}, signal: AbortSignal) {
  return (await client.get<RequestPage>(resource(id) + '/requests', { params, signal })).data
}

export async function getPaths(id: string, params: PathFilters, signal: AbortSignal) {
  return (await client.get<PathTraffic>(resource(id) + '/paths', { params, signal })).data
}

export async function getTopIps(id: string, params: {
  from?: number; to?: number; limit: number; countryCode?: string
}, signal: AbortSignal) {
  return (await client.get<TopIpsResponse>(resource(id) + '/top-ips', { params, signal })).data
}

export async function getIp(address: string, signal: AbortSignal) {
  return (await client.get<IpInfo>('/ip', { params: { address }, signal })).data
}

export async function getIpLocation(address: string, signal: AbortSignal) {
  return (await client.get<IpLocation>('/ip/location', { params: { address }, signal })).data
}

export function apiError(error: unknown, fallback: string, notFoundFallback = fallback) {
  if (!isAxiosError(error)) return fallback
  switch (error.response?.status) {
    case 400: return 'Сервер отклонил параметры запроса.'
    case 401: return 'Сессия истекла. Войдите в профиль снова.'
    case 404: return notFoundFallback
    case 413: return 'Файл превышает лимит загрузки.'
    case 422: {
      const detail = error.response.data?.detail
      return typeof detail === 'string' ? detail : 'В файле нет записей поддерживаемого формата Apache или Nginx.'
    }
    case 429: return 'На сервере уже выполняется анализ. Повторите запрос чуть позже.'
    default: return fallback
  }
}
