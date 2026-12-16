import assert from 'node:assert/strict'
import { performance } from 'node:perf_hooks'
import { randomBytes } from 'node:crypto'
import { writeFile, mkdir } from 'node:fs/promises'
import { adminPassword, query, request, stopBackend, upload, verifyFreshDatabase } from './release-tools.mjs'

const output = process.env.SETTLEGUARD_BENCHMARK_OUTPUT ?? '.cache/performance-baseline.json'
const windowStart = '2026-12-14T00:00:00Z'
const windowEnd = '2026-12-15T00:00:00Z'
const results = []

function dataset(size, sequence, maximum = false) {
  const internal = ['reference,gross_amount,currency,payment_status,occurred_at']
  const provider = ['reference,gross_amount,currency,provider_status,settled_at']
  for (let index = 0; index < size; index++) {
    const reference = `B${sequence}_${index}`
    internal.push(`${reference},100.00,INR,CAPTURED,${windowStart}`)
    if (maximum) continue
    const kind = index % 10
    const providerReference = index === size - 1 ? `B${sequence}_${index - 1}`
      : kind === 0 ? `P${sequence}_${index}` : reference
    provider.push(`${providerReference},${kind === 1 ? '99.00' : '100.00'},INR,SETTLED,${windowStart}`)
  }
  if (maximum) {
    for (let index = 0; index < size; index++) provider.push(`P${sequence}_${index},100.00,INR,SETTLED,${windowStart}`)
  }
  return [Buffer.from(internal.join('\n') + '\n'), Buffer.from(provider.join('\n') + '\n')]
}

async function timed(label, operation, accepted = 200) {
  const start = performance.now()
  const response = await operation()
  const milliseconds = performance.now() - start
  assert.equal(response.status, accepted, `${label} status`)
  return { milliseconds, response }
}

try {
  await verifyFreshDatabase()
  const admin = await request('/auth/login', { method: 'POST', body: { username: 'workflow_admin', password: adminPassword } })
  assert.equal(admin.status, 200)
  const adminToken = (await admin.json()).accessToken
  const password = randomBytes(24).toString('base64url')
  const created = await request('/users', { method: 'POST', token: adminToken, body: { username: 'benchmark_operator', password } })
  assert.equal(created.status, 201)
  const login = await request('/auth/login', { method: 'POST', body: { username: 'benchmark_operator', password } })
  assert.equal(login.status, 200)
  const token = (await login.json()).accessToken
  let sequence = 0
  const scenarios = process.env.SETTLEGUARD_BENCHMARK_QUICK
    ? [process.env.SETTLEGUARD_BENCHMARK_TRACE ? [1000, false, 1] : [10000, true, 1]]
    : [[1000, false, 3], [5000, false, 3], [10000, false, 3], [10000, true, 3]]
  for (const [size, maximum, repetitions] of scenarios) {
    for (let repetition = 0; repetition < repetitions; repetition++) {
      sequence++
      const [internal, provider] = dataset(size, sequence, maximum)
      assert.ok(internal.length <= 5 * 1024 * 1024 && provider.length <= 5 * 1024 * 1024)
      const first = await timed('internal import', () => request('/imports/internal', { method: 'POST', token, form: upload(internal, 'internal.csv') }), 201)
      const second = await timed('provider import', () => request('/imports/provider', { method: 'POST', token, form: upload(provider, 'provider.csv') }), 201)
      const internalId = (await first.response.json()).id
      const providerId = (await second.response.json()).id
      const replay = await timed('import replay', () => request('/imports/internal', { method: 'POST', token, form: upload(internal, 'internal.csv') }))
      assert.equal((await replay.response.json()).id, internalId)
      const body = { internalBatchId: internalId, providerBatchId: providerId, windowStart, windowEnd }
      const run = await timed('reconciliation', () => request('/reconciliations', { method: 'POST', token, body }), 201)
      const runId = (await run.response.json()).id
      const runReplay = await timed('run replay', () => request('/reconciliations', { method: 'POST', token, body }))
      const page = await timed('result page', () => request(`/reconciliations/${runId}/results?page=0&size=25`, { token }))
      const report = await timed('report', () => request(`/reports/reconciliations/${runId}.csv`, { token }))
      const bytes = (await report.response.arrayBuffer()).byteLength
      const rowCount = maximum ? size * 2 : size + size / 10
      assert.equal((await page.response.json()).totalElements, rowCount)
      assert.equal((await runReplay.response.json()).id, runId)
      results.push({ size, maximum, repetition, rowCount, bytes, timings: {
        internal: first.milliseconds, provider: second.milliseconds, importReplay: replay.milliseconds,
        reconciliation: run.milliseconds, runReplay: runReplay.milliseconds,
        page: page.milliseconds, report: report.milliseconds,
      } })
      console.log(`BENCH ${size}${maximum ? '+disjoint' : ''} repeat ${repetition + 1} completed`)
    }
  }
  const representative = results[0]
  const firstRun = query('SELECT id FROM reconciliation_runs ORDER BY created_at LIMIT 1')
  const finding = await request(`/reconciliations/${firstRun}/results?page=0&size=25`, { token })
  assert.equal(finding.status, 200)
  const resultId = (await finding.json()).items[0].id
  const opened = await request('/investigations', { method: 'POST', token, body: { resultId } })
  assert.equal(opened.status, 201)
  query('ANALYZE')
  const plans = {}
  const statements = {
    fingerprint: "SELECT id FROM import_batches WHERE organization_id=(SELECT id FROM organizations WHERE slug='demo') AND source_type='INTERNAL' AND file_sha256=decode(repeat('0',64),'hex')",
    imports: "SELECT id FROM import_batches WHERE organization_id=(SELECT id FROM organizations WHERE slug='demo') ORDER BY created_at DESC,id DESC LIMIT 25",
    source: "SELECT * FROM internal_transactions WHERE organization_id=(SELECT id FROM organizations LIMIT 1) AND batch_id=(SELECT id FROM import_batches WHERE source_type='INTERNAL' LIMIT 1) AND occurred_at >= '2026-12-14' AND occurred_at < '2026-12-15'",
    identity: 'SELECT id FROM reconciliation_runs WHERE organization_id=(SELECT id FROM organizations LIMIT 1) AND internal_batch_id=(SELECT id FROM import_batches LIMIT 1) AND completed_at IS NOT NULL',
    page: 'SELECT id FROM reconciliation_results WHERE organization_id=(SELECT id FROM organizations LIMIT 1) AND run_id=(SELECT id FROM reconciliation_runs ORDER BY created_at DESC LIMIT 1) ORDER BY ordinal LIMIT 25',
    category: "SELECT id FROM reconciliation_results WHERE organization_id=(SELECT id FROM organizations LIMIT 1) AND run_id=(SELECT id FROM reconciliation_runs ORDER BY created_at DESC LIMIT 1) AND category='MISSING_EXTERNAL' ORDER BY ordinal LIMIT 25",
    investigations: 'SELECT id FROM investigation_cases WHERE organization_id=(SELECT id FROM organizations LIMIT 1) ORDER BY created_at DESC LIMIT 25',
    audit: 'SELECT id FROM audit_events WHERE case_id=(SELECT id FROM investigation_cases LIMIT 1) ORDER BY case_version LIMIT 25',
    report: 'SELECT ordinal,reference,category,rule_code,expected_amount,actual_amount,amount_delta,evidence_json FROM reconciliation_results WHERE organization_id=(SELECT id FROM organizations LIMIT 1) AND run_id=(SELECT id FROM reconciliation_runs ORDER BY created_at DESC LIMIT 1) ORDER BY ordinal',
  }
  for (const [name, statement] of Object.entries(statements)) {
    try { plans[name] = query(`EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) ${statement}`) }
    catch { plans[name] = 'Unavailable for this schema' }
  }
  await mkdir('.cache', { recursive: true })
  await writeFile(output, JSON.stringify({ results, plans, platform: { node: process.version, arch: process.arch, platform: process.platform } }, null, 2))
  console.log(`BENCHMARK_OUTPUT ${output}`)
} catch (error) {
  console.error(`Benchmark failed: ${error.name}: ${error.message}`)
  process.exitCode = 1
} finally {
  await stopBackend()
  process.exit(process.exitCode ?? 0)
}
