import type { PathFilters, PathTraffic } from '@/api/analyses.ts'
import { DAY, emptyCounters, HOUR, type LogBucket, type LogEntry, type LogReport, type Threat } from './log-analysis.ts'

const paths = ['/api/v1/catalog', '/dashboard', '/api/v1/search', '/auth/login', '/assets/main.css', '/api/v1/orders']
const signals: { path: string; threat: Threat }[] = [
  { path: '/api/v1/search?q=[скрыто]', threat: { type: 'sqli', reason: 'SQL-конструкция UNION SELECT' } },
  { path: '/auth/login?user=[скрыто]', threat: { type: 'sqli', reason: 'SQL-подобное условие сравнения' } },
  { path: '/api/v1/catalog?sort=[скрыто]', threat: { type: 'sqli', reason: 'Характерная функция SQL' } },
  { path: '/api/v1/search?preview=[скрыто]', threat: { type: 'xss', reason: 'Активная HTML-разметка в адресе' } },
  { path: '/static/download?file=[скрыто]', threat: { type: 'traversal', reason: 'Последовательность перехода в родительский каталог' } },
  { path: '/api/v1/task?arg=[скрыто]', threat: { type: 'command', reason: 'Признаки системной команды в параметре запроса' } },
  { path: '/config/[скрыто]', threat: { type: 'scan', reason: 'Обращение к служебному ресурсу' } },
  { path: '/auth/login', threat: { type: 'bruteforce', reason: 'Повторяющиеся отказы при входе с одного адреса' } },
  { path: '/api/v1/orders', threat: { type: 'dos', reason: 'Всплеск запросов к одному ресурсу' } },
  { path: '/api/v1/catalog', threat: { type: 'automation', reason: 'Серия однотипных запросов с малым интервалом', score: 82 } },
]

function createDemo() {
  const entries: LogEntry[] = []
  const alerts: LogEntry[] = []
  const buckets = new Map<number, LogBucket>()
  const start = Date.UTC(2026, 10, 11)
  const volumes = [150, 178, 135, 192, 184, 225, 175, 218, 198, 250, 213, 269, 247, 301]
  let line = 0
  let seed = 116
  function random() {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0
    return seed / 2 ** 32
  }

  volumes.forEach((volume, day) => {
    for (let hour = 0; hour < 24; hour++) {
      const load = 0.3 + 0.5 * (1 + Math.cos((hour - 15) / 24 * Math.PI * 2))
      const requests = Math.round(volume * load * (0.8 + random() * 0.4) / 2)
      const regularRequests = hour === 23 && day >= 12 ? requests - 3 : requests
      for (let index = 0; index < requests; index++) {
        const roll = random()
        const signal = index >= regularRequests || roll < 0.0016 ? signals[Math.floor(random() * signals.length)] : undefined
        const entry: LogEntry = {
          line: ++line,
          time: start + day * DAY + hour * HOUR + Math.floor(index / requests * HOUR),
          ip: signal ? '198.51.100.' + (10 + Math.floor(random() * 24)) : '192.0.2.' + (1 + Math.floor(random() * 150)),
          method: roll > 0.88 ? 'POST' : 'GET',
          target: signal?.path ?? paths[Math.floor(random() * paths.length)] ?? '/',
          status: signal ? (index % 4 === 0 ? 200 : 403) : roll > 0.996 ? 500 : roll > 0.977 ? 404 : roll > 0.915 ? 302 : 200,
          bytes: Math.floor(400 + random() * 6_000),
          threat: signal?.threat ?? null,
        }
        entries.push(entry)
        const hourStart = Math.floor(entry.time / HOUR) * HOUR
        let bucket = buckets.get(hourStart)
        if (!bucket) {
          bucket = { time: hourStart, ...emptyCounters() }
          buckets.set(hourStart, bucket)
        }
        const statusIndex = (Math.floor(entry.status / 100) + 3) % 5
        bucket.statuses[statusIndex] = (bucket.statuses[statusIndex] ?? 0) + 1
        bucket.requests++
        bucket.bytes += entry.bytes
        if (entry.threat) {
          bucket.alerts++
          bucket.threats[entry.threat.type]++
          alerts.push(entry)
        }
      }
    }
  })
  const report: LogReport = {
    name: 'demo-access.log', size: 0, first: entries[0]!.time, last: entries.at(-1)!.time, skipped: 0,
    buckets: [...buckets.values()], requests: entries.slice(-2_000).reverse(), alerts: alerts.reverse(),
  }
  return { entries, report }
}

let demo: ReturnType<typeof createDemo> | undefined

export function demoReport() {
  return (demo ??= createDemo()).report
}

export function demoTopIps(from: number, to: number, limit: number) {
  const counts = new Map<string, number>()
  for (const { ip, time } of (demo ??= createDemo()).entries) {
    if (time >= from && time <= to) counts.set(ip, (counts.get(ip) ?? 0) + 1)
  }

  return [...counts].sort(([left, a], [right, b]) => b - a || left.localeCompare(right))
    .slice(0, limit).map(([ip, count]) => ({ ip, count }))
}

export function demoPaths(filters: PathFilters): PathTraffic {
  const counts = new Map<string, number>()
  let total = 0
  for (const entry of (demo ??= createDemo()).entries) {
    if (entry.time < (filters.from ?? -Infinity) || entry.time >= (filters.to ?? Infinity)) continue
    if (filters.method && entry.method !== filters.method) continue
    if (filters.statusClass && Math.floor(entry.status / 100) !== filters.statusClass) continue
    const path = entry.target.split('?')[0] || '/'
    const prefix = filters.prefix?.replace(/\/+$/, '')
    if (prefix && path !== prefix && !path.startsWith(prefix + '/')) continue
    const category = filters.directory ? '/' + (path.split('/')[1] ?? '') : path
    counts.set(category, (counts.get(category) ?? 0) + 1)
    total++
  }
  const items = [...counts].sort(([left, a], [right, b]) => b - a || left.localeCompare(right))
    .slice(0, filters.limit).map(([path, count]) => ({ path, count }))
  return { total, distinct: counts.size, items }
}
