import assert from 'node:assert/strict'
import { spawn, spawnSync } from 'node:child_process'
import { closeSync, openSync } from 'node:fs'
import { createRequire } from 'node:module'
import { resolve } from 'node:path'
import { setTimeout as delay } from 'node:timers/promises'

export const tools = createRequire(resolve('.cache/frontend-browser-tools/package.json'))
export const suite = process.env.SETTLEGUARD_RELEASE_VERIFY
export const origin = 'http://localhost:5173'
export const base = 'http://127.0.0.1:8080'
export const api = `${base}/api/v1`
export const adminPassword = process.env.SETTLEGUARD_BROWSER_ADMIN_PASSWORD
const java = process.env.SETTLEGUARD_RELEASE_JAVA ?? 'C:\\Program Files\\Java\\jdk-21\\bin\\java.exe'
const psql = process.env.SETTLEGUARD_RELEASE_PSQL ?? 'C:\\Program Files\\PostgreSQL\\17\\bin\\psql.exe'
const jar = 'backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar'
let backend
let backendLog

function javaEnvironment() {
  return Object.fromEntries(Object.entries(process.env).filter(([key]) =>
    !/^(SPRING_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|SERVER_|MANAGEMENT_)/i.test(key)))
}

export function query(sql) {
  assert.equal(suite, 'isolated-local')
  assert.ok(Number(process.env.SETTLEGUARD_DB_PORT) >= 55452)
  assert.equal(process.env.SETTLEGUARD_DB_USER, 'sg_release')
  const result = spawnSync(psql, ['-XAtw', '-v', 'ON_ERROR_STOP=1', '-h', '127.0.0.1', '-p',
    process.env.SETTLEGUARD_DB_PORT, '-U', 'sg_release', '-d', 'settleguard', '-c', sql], {
    encoding: 'utf8', env: { ...process.env, PGPASSWORD: process.env.SETTLEGUARD_DB_PASSWORD }, timeout: 15_000,
  })
  assert.equal(result.status, 0, 'Isolated PostgreSQL query failed')
  return result.stdout.trim()
}

export async function startBackend() {
  const readiness = await fetch(`${base}/actuator/health`, { signal: AbortSignal.timeout(2_000) }).catch(() => null)
  assert.equal(readiness, null, 'A process is already using the local backend port')
  const trace = Boolean(process.env.SETTLEGUARD_BENCHMARK_TRACE)
  if (trace) backendLog = openSync('.cache/performance-batches.log', 'w')
  backend = spawn(java, ['-jar', jar, '--spring.config.location=classpath:/application.yml',
    ...(trace ? ['--spring.jpa.properties.hibernate.generate_statistics=true', '--logging.level.org.hibernate.stat=DEBUG',
      '--logging.level.org.hibernate.orm.jdbc.batch=TRACE'] : [])], {
    env: javaEnvironment(), stdio: trace ? ['ignore', backendLog, backendLog] : 'ignore', windowsHide: true,
  })
  let spawnError
  backend.once('error', (error) => { spawnError = error })
  for (let attempt = 0; attempt < 180; attempt++) {
    if (spawnError || backend.exitCode !== null) throw new Error('Packaged backend exited during startup')
    const response = await fetch(`${base}/actuator/health`, { signal: AbortSignal.timeout(1_000) }).catch(() => null)
    if (response?.ok && (await response.json()).status === 'UP') return
    await delay(500)
  }
  throw new Error('Packaged backend readiness timed out')
}

export async function stopBackend() {
  const process = backend
  backend = undefined
  if (!process?.pid || process.exitCode !== null || process.signalCode !== null) return
  const stopped = new Promise((resolve) => process.once('exit', resolve))
  process.kill()
  await Promise.race([stopped, delay(10_000, undefined, { ref: false }).then(() => { throw new Error('Packaged backend did not stop') })])
  if (backendLog !== undefined) { closeSync(backendLog); backendLog = undefined }
}

export async function bootstrap() {
  const terminal = tools('node-pty').spawn(java, ['-jar', jar, '--bootstrap-admin', 'workflow_admin'], {
    name: 'xterm', cols: 120, rows: 30, cwd: process.cwd(), env: javaEnvironment(),
  })
  const result = await new Promise((resolve, reject) => {
    let output = ''
    let sent = false
    const timer = setTimeout(() => { terminal.kill(); reject(new Error('Offline bootstrap timed out')) }, 90_000)
    terminal.onData((chunk) => {
      output = (output + chunk).slice(-16_384)
      if (!sent && output.includes('Password for initial administrator:')) {
        sent = true
        terminal.write(`${adminPassword}\r`)
      }
    })
    terminal.onExit(({ exitCode }) => {
      clearTimeout(timer)
      resolve({ exitCode, sent, created: output.includes('Initial administrator created.'), echoed: output.includes(adminPassword) })
    })
  })
  assert.deepEqual(result, { exitCode: 0, sent: true, created: true, echoed: false })
}

export function migrationHistory() {
  return query("SELECT version || ':' || success || ':' || checksum FROM flyway_schema_history ORDER BY installed_rank")
}

export async function verifyFreshDatabase() {
  assert.equal(query("SELECT count(*) FROM information_schema.tables WHERE table_schema='public'"), '0')
  await startBackend()
  const history = migrationHistory()
  assert.deepEqual(history.split(/\r?\n/).map((line) => line.split(':').slice(0, 2).join(':')), ['1:true', '2:true', '3:true', '4:true', '5:true'])
  assert.equal(query("SELECT count(*) FROM organizations WHERE slug='demo'"), '1')
  assert.equal(query('SELECT count(*) FROM users'), '0')
  const tables = query("SELECT tablename FROM pg_tables WHERE schemaname='public' ORDER BY tablename").split(/\r?\n/)
  assert.deepEqual(tables, ['audit_events', 'case_notes', 'flyway_schema_history', 'import_batches', 'internal_transactions',
    'investigation_cases', 'organizations', 'provider_statement_rows', 'reconciliation_results', 'reconciliation_runs', 'users'])
  const constraints = query("SELECT contype::text || ':' || count(*) FROM pg_constraint WHERE connamespace='public'::regnamespace AND contype IN ('p','f','u','c') GROUP BY contype ORDER BY contype")
  for (const type of ['p', 'f', 'u', 'c']) assert.match(constraints, new RegExp(`^${type}:[1-9]`, 'm'))
  for (const name of ['uq_import_batches_fingerprint', 'uq_reconciliation_run_identity', 'uq_reconciliation_result_reference',
    'ck_reconciliation_result_amounts', 'fk_case_result', 'uq_case_result', 'uq_audit_case_version']) {
    assert.equal(query(`SELECT count(*) FROM pg_constraint WHERE conname='${name}'`), '1')
  }
  assert.equal(query("SELECT numeric_precision || ':' || numeric_scale FROM information_schema.columns WHERE table_name='reconciliation_results' AND column_name='amount_delta'"), '19:2')
  console.log(`Fresh database: tables ${tables.length}, constraints ${constraints.replace(/\s+/g, ' ')}, migrations ${history.replace(/\s+/g, ' ')}, one demo organization, zero users, health UP`)
  await stopBackend()
  await bootstrap()
  assert.equal(query("SELECT count(*) FROM users WHERE role='ADMIN' AND active AND password_hash LIKE '$2b$12$%'"), '1')
  await startBackend()
  assert.equal(migrationHistory(), history)
  console.log('Packaged offline bootstrap prompted without echo and created one active BCrypt-cost-12 ADMIN')
  return history
}

export async function request(path, { method = 'GET', token, body, form } = {}) {
  const headers = token ? { Authorization: `Bearer ${token}` } : {}
  if (body) headers['Content-Type'] = 'application/json'
  const timeout = process.env.SETTLEGUARD_BENCHMARK_OUTPUT ? 180_000 : 30_000
  return fetch(`${api}${path}`, { method, headers, body: form ?? (body ? JSON.stringify(body) : undefined), signal: AbortSignal.timeout(timeout) })
}

export function upload(bytes, name) {
  const form = new FormData()
  form.set('file', new Blob([bytes], { type: 'text/csv' }), name)
  return form
}
