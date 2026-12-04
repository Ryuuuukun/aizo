export const HOUR = 3_600_000
export const DAY = 24 * HOUR

export const statusGroups = [
  { label: '2xx', description: 'Успешные', color: '#4964ed' },
  { label: '3xx', description: 'Перенаправления', color: '#91a5fc' },
  { label: '4xx', description: 'Ошибки клиента', color: '#eda548' },
  { label: '5xx', description: 'Ошибки сервера', color: '#e16b7d' },
  { label: '1xx', description: 'Информационные', color: '#50aaad' },
] as const

export const threatTypes = {
  sqli: { label: 'SQL-инъекция', severity: 'Высокий', color: '#e16b7d' },
  traversal: { label: 'Обход пути', severity: 'Средний', color: '#8b75e8' },
  command: { label: 'Командная инъекция', severity: 'Высокий', color: '#c64469' },
  xss: { label: 'XSS', severity: 'Высокий', color: '#eda548' },
  scan: { label: 'Сканирование', severity: 'Средний', color: '#2c989b' },
  bruteforce: { label: 'Подбор паролей', severity: 'Высокий', color: '#d18136' },
  dos: { label: 'Возможная DoS', severity: 'Высокий', color: '#d95c61' },
  automation: { label: 'Похоже на автоматизацию', severity: 'Средний', color: '#546ce3' },
} as const

export type ThreatType = keyof typeof threatTypes
export type Threat = { type: ThreatType; reason: string; score?: number | null }

export interface LogEntry {
  line: number
  time: number
  ip: string
  method: string
  target: string
  status: number
  bytes: number
  threat: Threat | null
  signals?: Threat[]
}

export function entrySignals(entry: LogEntry) {
  return entry.signals?.length ? entry.signals : entry.threat ? [entry.threat] : []
}

export interface Counters {
  requests: number
  bytes: number
  alerts: number
  statuses: number[]
  threats: Record<ThreatType, number>
}

export interface LogBucket extends Counters {
  time: number
}

export interface LogReport {
  name: string
  size: number
  first: number
  last: number
  skipped: number
  buckets: LogBucket[]
  requests: LogEntry[]
  alerts: LogEntry[]
}

export function emptyCounters(): Counters {
  return {
    requests: 0, bytes: 0, alerts: 0, statuses: [0, 0, 0, 0, 0],
    threats: { sqli: 0, traversal: 0, command: 0, xss: 0, scan: 0, bruteforce: 0, dos: 0, automation: 0 },
  }
}

export function addCounters(total: Counters, value: Counters) {
  total.requests += value.requests
  total.bytes += value.bytes
  total.alerts += value.alerts
  value.statuses.forEach((count, i) => { total.statuses[i] = (total.statuses[i] ?? 0) + count })
  for (const type of Object.keys(threatTypes) as ThreatType[]) {
    total.threats[type] += value.threats[type] ?? 0
  }
}
