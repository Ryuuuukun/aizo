import { createLogAnalysis, parseLogLine } from './log-analysis.ts'

const MAX_LINE_LENGTH = 256 * 1024

export async function scanLog(file: File, onProgress: (percent: number) => void) {
  const analysis = createLogAnalysis(file.name, file.size)
  const reader = file.stream().getReader()
  const decoder = new TextDecoder()
  let bytesRead = 0
  let lineNumber = 0
  let pending = ''
  let oversized = false
  let percent = 0

  function readLines(text: string, last = false) {
    const parts = text.split('\n')
    pending = parts.pop() ?? ''
    for (const part of parts) {
      lineNumber++
      if (oversized || part.length > MAX_LINE_LENGTH) {
        oversized = false
        analysis.skip()
      } else if (part.trim()) {
        const entry = parseLogLine(part, lineNumber)
        if (entry) analysis.add(entry)
        else analysis.skip()
      }
    }

    if (pending.length > MAX_LINE_LENGTH) {
      pending = ''
      oversized = true
    }
    if (last && (pending || oversized)) readLines(pending + '\n')
  }

  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      readLines(pending + decoder.decode(value, { stream: true }))
      bytesRead += value.byteLength
      const next = Math.floor(bytesRead / file.size * 100)
      if (next > percent) {
        percent = next
        onProgress(percent)
      }
    }
    readLines(pending + decoder.decode(), true)
  } finally {
    reader.releaseLock()
  }
  return analysis.report()
}
