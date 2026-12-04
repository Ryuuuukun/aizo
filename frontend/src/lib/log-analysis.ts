export const HOUR = 3_600_000
export const DAY = 24 * HOUR
const RETAINED_REQUESTS = 2_000
const RETAINED_ALERTS = 10_000

export const statusGroups = [
  { label: '2xx', description: 'Успешные', color: '#4964ed' },
  { label: '3xx', description: 'Перенаправления', color: '#91a5fc' },
  { label: '4xx', description: 'Ошибки клиента', color: '#eda548' },
  { label: '5xx', description: 'Ошибки сервера', color: '#e16b7d' },
  { label: '1xx', description: 'Информационные', color: '#50aaad' },
] as const

export const threatTypes = {
  sqli: { label: 'SQL-инъекция', severity: 'Высокий', color: '#e16b7d' },
  xss: { label: 'XSS', severity: 'Высокий', color: '#eda548' },
  traversal: { label: 'Обход пути', severity: 'Средний', color: '#8b75e8' },
} as const

type ThreatType = keyof typeof threatTypes
export type Threat = { type: ThreatType; reason: string }

export interface LogEntry {
  line: number
  time: number
  ip: string
  method: string
  target: string
  status: number
  bytes: number
  threat: Threat | null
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

export type ScanMessage =
  | { kind: 'progress'; percent: number }
  | { kind: 'complete'; report: LogReport }
  | { kind: 'error'; message: string }

const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
const accessLine = /^(\S+)[^\r\n]*?\[(\d{2})\/([A-Za-z]{3})\/(\d{4}):(\d{2}):(\d{2}):(\d{2}) ([+-])(\d{2})(\d{2})\]\s+"((?:[^"\\]|\\.)*)"\s+([1-5]\d{2})\s+(\d+|-)(?:\s|$)/
const rules: { type: ThreatType; reason: string; pattern: RegExp }[] = [
  { type: 'sqli', reason: 'SQL-конструкция UNION SELECT', pattern: /\bunion\s+(?:(?:all|distinct)\s+)?select\b/i },
  { type: 'sqli', reason: 'SQL-подобное условие сравнения', pattern: /(?:['"`]|\d)\s*\)?\s+\b(?:or|and)\s+(?:['"`]?[\w.-]+['"`]?)\s*=\s*(?:['"`]?[\w.-]+['"`]?)(?:\s|[&#;'"\])]|$)/i },
  { type: 'sqli', reason: 'Характерная функция SQL', pattern: /\b(?:pg_sleep|benchmark|extractvalue|updatexml)\s*\(|\bwaitfor\s+delay\b/i },
  { type: 'sqli', reason: 'Дополнительная SQL-команда', pattern: /;\s*(?:select\s+|drop\s+(?:table|database)\b|insert\s+into\b|delete\s+from\b|update\s+[\w.]+`?\s+set\b)/i },
  { type: 'xss', reason: 'Активная HTML-разметка в адресе', pattern: /<\s*(?:script|iframe)\b|<[^>]{0,300}\s+on[a-z]+\s*=/i },
  { type: 'traversal', reason: 'Последовательность перехода в родительский каталог', pattern: /(?:^|[\/\\?=&])\.\.[\/\\]/ },
]

function detectThreat(target: string): Threat | null {
  if (!/[?%<+.\\\s;]/.test(target)) return null

  let decoded = target.replace(/\+/g, ' ')
  for (let pass = 0; pass < 2 && /%[0-9a-f]{2}/i.test(decoded); pass++) {
    try {
      decoded = decodeURIComponent(decoded)
    } catch {
      decoded = decoded.replace(/%([0-7][\da-f])/gi, (_, bytes: string) => String.fromCharCode(parseInt(bytes, 16)))
    }
  }
  decoded = decoded.replace(/\/\*[^]*?\*\//g, ' ')
  const rule = rules.find(({ pattern }) => pattern.test(decoded))
  return rule ? { type: rule.type, reason: rule.reason } : null
}

export function parseLogLine(line: string, lineNumber: number): LogEntry | null {
  const match = accessLine.exec(line)
  if (!match) return null

  const [, ip = '', day, month, year, hour, minute, second, sign, offsetHours, offsetMinutes, request = '', status, bytes] = match
  const monthIndex = months.indexOf(month ?? '')
  if (monthIndex < 0 || Number(hour) > 23 || Number(minute) > 59 || Number(second) > 59 ||
      Number(day) < 1 || Number(offsetHours) > 23 || Number(offsetMinutes) > 59) return null

  const localTime = Date.UTC(Number(year), monthIndex, Number(day), Number(hour), Number(minute), Number(second))
  if (new Date(localTime).getUTCDate() !== Number(day)) return null
  const offset = (Number(offsetHours) * 60 + Number(offsetMinutes)) * (sign === '-' ? -1 : 1)
  const time = localTime - offset * 60_000
  const requestParts = /^(\S+)\s+(.+?)(?:\s+HTTP\/\d(?:\.\d)?)?$/.exec(request)
  const target = requestParts?.[2] ?? ''
  const bodySize = bytes === '-' ? 0 : Number(bytes)

  return {
    line: lineNumber, time, ip, method: requestParts?.[1] ?? '—', target: target || '—',
    status: Number(status), bytes: Number.isSafeInteger(bodySize) ? bodySize : 0,
    threat: target ? detectThreat(target) : null,
  }
}

export function emptyCounters(): Counters {
  return { requests: 0, bytes: 0, alerts: 0, statuses: [0, 0, 0, 0, 0], threats: { sqli: 0, xss: 0, traversal: 0 } }
}

export function addCounters(total: Counters, value: Counters) {
  total.requests += value.requests
  total.bytes += value.bytes
  total.alerts += value.alerts
  value.statuses.forEach((count, i) => { total.statuses[i] = (total.statuses[i] ?? 0) + count })
  total.threats.sqli += value.threats.sqli
  total.threats.xss += value.threats.xss
  total.threats.traversal += value.threats.traversal
}

function latestEntries(limit: number) {
  const entries: LogEntry[] = []
  let count = 0
  return {
    add(entry: LogEntry) { entries[count++ % limit] = entry },
    list() {
      const start = count > limit ? count % limit : 0
      return [...entries.slice(start), ...entries.slice(0, start)].reverse()
    },
  }
}

export function createLogAnalysis(name: string, size: number) {
  const buckets = new Map<number, LogBucket>()
  const requests = latestEntries(RETAINED_REQUESTS)
  const alerts = latestEntries(RETAINED_ALERTS)
  let first = Infinity
  let last = -Infinity
  let skipped = 0

  return {
    add(entry: LogEntry) {
      first = Math.min(first, entry.time)
      last = Math.max(last, entry.time)
      const time = Math.floor(entry.time / HOUR) * HOUR
      let bucket = buckets.get(time)
      if (!bucket) {
        bucket = { time, ...emptyCounters() }
        buckets.set(time, bucket)
      }

      bucket.requests++
      bucket.bytes += entry.bytes
      const group = (Math.floor(entry.status / 100) + 3) % 5
      bucket.statuses[group] = (bucket.statuses[group] ?? 0) + 1
      // Counters use the full entry, while the detail table keeps bounded previews.
      const preview = entry.target.length > 4_096 ? { ...entry, target: entry.target.slice(0, 4_096) + '…' } : entry
      requests.add(preview)
      if (entry.threat) {
        bucket.alerts++
        bucket.threats[entry.threat.type]++
        alerts.add(preview)
      }
    },
    skip() { skipped++ },
    report(): LogReport {
      return {
        name, size, first, last, skipped, buckets: Array.from(buckets.values()).sort((a, b) => a.time - b.time),
        requests: requests.list(), alerts: alerts.list(),
      }
    },
  }
}
