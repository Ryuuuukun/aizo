import { scanLog } from './scan-log.ts'
import type { ScanMessage } from './log-analysis.ts'

const send = (message: ScanMessage) => self.postMessage(message)

self.onmessage = async ({ data }: MessageEvent<File>) => {
  try {
    const report = await scanLog(data, percent => send({ kind: 'progress', percent }))
    if (!report.buckets.length) {
      send({ kind: 'error', message: 'Не удалось прочитать ни одной записи. Проверьте формат access-лога Apache или Nginx.' })
      return
    }
    send({ kind: 'complete', report })
  } catch {
    send({ kind: 'error', message: 'Не удалось прочитать файл. Выберите его повторно.' })
  }
}
