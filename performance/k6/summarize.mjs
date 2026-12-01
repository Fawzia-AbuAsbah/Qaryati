import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

const [directory] = process.argv.slice(2)
if (!directory) throw new Error('Usage: node performance/k6/summarize.mjs <run-directory>')

function summarize(mode, seconds, endpoints) {
  const base = resolve(directory, mode)
  const [startedAt, endedAt, exitCode] = readFileSync(`${base}-window.txt`, 'utf8').trim().split('|')
  if (exitCode !== '0') throw new Error(`Cannot summarize aborted ${mode} run`)
  const samples = new Map(endpoints.map(endpoint => [endpoint, {
    endpoint, latencies: [], attempts: 0, httpErrors: 0, httpSamples: 0, contractErrors: 0, contractSamples: 0,
  }]))
  const attempts = mode === 'read' ? 'village_read_requests' : 'village_write_attempts'
  for (const line of readFileSync(`${base}.ndjson`, 'utf8').split(/\r?\n/)) {
    if (!line.trim()) continue
    const point = JSON.parse(line)
    if (point.type !== 'Point' || point.data.tags.phase !== 'load') continue
    const row = samples.get(point.data.tags.endpoint)
    if (!row) continue
    const { value } = point.data
    switch (point.metric) {
      case attempts: row.attempts += value; break
      case `village_${mode}_duration`: row.latencies.push(value); break
      case 'http_req_failed': row.httpErrors += value; row.httpSamples++; break
      case `village_${mode}_errors`: row.contractErrors += value; row.contractSamples++; break
    }
  }
  const rows = [...samples.values()]
  return {
    mode, startedAt, endedAt, configuredSeconds: seconds,
    endpoints: [...rows, {
      endpoint: 'all',
      latencies: rows.flatMap(row => row.latencies),
      attempts: rows.reduce((total, row) => total + row.attempts, 0),
      httpErrors: rows.reduce((total, row) => total + row.httpErrors, 0),
      httpSamples: rows.reduce((total, row) => total + row.httpSamples, 0),
      contractErrors: rows.reduce((total, row) => total + row.contractErrors, 0),
      contractSamples: rows.reduce((total, row) => total + row.contractSamples, 0),
    }].map(row => {
      const durations = row.latencies.sort((a, b) => a - b)
      const completed = durations.length
      if (!completed || !row.httpSamples || !row.contractSamples) throw new Error(`No samples for ${row.endpoint}`)
      const position = (completed - 1) * 0.95
      const low = Math.floor(position)
      const p95 = durations[low] + (durations[Math.ceil(position)] - durations[low]) * (position - low)
      return {
        endpoint: row.endpoint, attempts: row.attempts, completed,
        meanMs: durations.reduce((sum, value) => sum + value, 0) / completed,
        p95Ms: p95, requestsPerConfiguredSecond: completed / seconds,
        httpErrorPercent: row.httpErrors / row.httpSamples * 100,
        contractErrorPercent: row.contractErrors / row.contractSamples * 100,
      }
    }),
  }
}

console.log(JSON.stringify([
  summarize('read', 60, ['list', 'search', 'detail']),
  summarize('write', 30, ['create', 'update']),
], null, 2))
