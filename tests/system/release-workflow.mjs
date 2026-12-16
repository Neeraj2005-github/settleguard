import assert from 'node:assert/strict'
import { mkdir, readFile } from 'node:fs/promises'
import { randomBytes } from 'node:crypto'
import { adminPassword, api, base, migrationHistory, origin, query, request, startBackend, stopBackend,
  tools, verifyFreshDatabase } from './release-tools.mjs'
import { accessibility, csvBoundaries, precisionAndPages, verifyAdminChanges, verifyBrowserFailures } from './release-checks.mjs'

const { chromium } = tools('playwright-core')
const { parse } = tools('csv-parse/sync')
const artifacts = '.cache/release-verification-evidence'
const first = { name: 'workflow_operator_one', password: randomBytes(24).toString('base64url') }
const second = { name: 'workflow_operator_two', password: randomBytes(24).toString('base64url') }
const fixture = 'backend/src/test/resources/imports/'
let browser
let phase = 'startup'

function response(page, endpoint, method = 'GET') {
  return page.waitForResponse((result) => result.url().startsWith(api + endpoint) && result.request().method() === method)
}

async function login(page, name, password, role, destination) {
  const profile = response(page, '/auth/me')
  const loginResponse = response(page, '/auth/login', 'POST')
  await page.getByLabel('Username', { exact: true }).fill(name)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  const accountResponse = await profile
  assert.equal(accountResponse.status(), 200)
  const account = await accountResponse.json()
  assert.equal(account.role, role)
  assert.equal(account.username, name)
  assert.deepEqual(Object.keys(account).sort(), ['id', 'organizationId', 'role', 'username'])
  await page.getByRole('heading', { name: destination, exact: true }).waitFor()
  const { accessToken } = await (await loginResponse).json()
  return { account, accessToken }
}

async function shot(page, name) {
  await page.screenshot({ path: `${artifacts}/${name}.png`, animations: 'disabled', fullPage: name === '09-stale-version-conflict' })
}

function databaseSnapshot() {
  return query(`SELECT md5(string_agg(to_jsonb(t)::text, ',' ORDER BY id)) FROM internal_transactions t
    UNION ALL SELECT md5(string_agg(to_jsonb(p)::text, ',' ORDER BY id)) FROM provider_statement_rows p
    UNION ALL SELECT md5(string_agg(to_jsonb(r)::text, ',' ORDER BY id)) FROM reconciliation_results r`)
}

async function submitCase(page, label, method, status, suffix = '') {
  const sent = response(page, casePath + suffix, method)
  await page.getByRole('button', { name: label, exact: true }).click()
  const result = await sent
  assert.equal(result.status(), status)
  return result.json()
}

async function displayedVersion(page, version) {
  await page.locator('dl.metadata').filter({ hasText: 'Case version' }).locator('dd').filter({ hasText: new RegExp(`^${version}$`) }).waitFor()
}

let casePath
try {
  assert.ok(adminPassword)
  await mkdir(artifacts, { recursive: true })
  const history = await verifyFreshDatabase()
  const denied = await request('/auth/me')
  assert.equal(denied.status, 401)
  assert.equal((await fetch(`${base}/actuator/env`)).status, 401)
  assert.equal((await fetch(`${api}/auth/me`)).status, 401)
  browser = await chromium.launch({ executablePath: process.env.SETTLEGUARD_RELEASE_CHROME ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe', headless: true })
  const errors = []
  async function newPage() {
    const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, acceptDownloads: true })
    page.setDefaultTimeout(20_000)
    page.on('pageerror', (error) => errors.push(error.name))
    return page
  }

  phase = 'administrator login and operator provisioning'
  const admin = await newPage()
  await admin.goto(`${origin}/login`)
  await admin.getByRole('heading', { name: 'Sign in to SettleGuard' }).waitFor()
  await admin.keyboard.press('Tab')
  assert.equal(await admin.getByLabel('Username', { exact: true }).evaluate((control) =>
    control === document.activeElement && getComputedStyle(control).outlineStyle !== 'none'), true)
  await accessibility(admin, 'login')
  await shot(admin, '01-login')
  await admin.getByLabel('Username', { exact: true }).fill('workflow_admin')
  await admin.getByLabel('Password', { exact: true }).fill(randomBytes(24).toString('base64url'))
  await admin.getByRole('button', { name: 'Sign in', exact: true }).click()
  await admin.getByRole('alert').filter({ hasText: 'The username or password is incorrect.' }).waitFor()
  const adminIdentity = await login(admin, 'workflow_admin', adminPassword, 'ADMIN', 'User management')
  for (const operator of [first, second]) {
    await admin.getByLabel('Operator username').fill(operator.name)
    await admin.getByLabel('Initial password', { exact: true }).fill(operator.password)
    const created = response(admin, '/users', 'POST')
    await admin.getByRole('button', { name: 'Create operator' }).click()
    const account = await created
    assert.equal(account.status(), 201)
    operator.id = (await account.json()).id
    await admin.getByText(`Created operator ${operator.name}.`).waitFor()
  }
  await admin.getByRole('link', { name: second.name }).waitFor()
  await accessibility(admin, 'administrator')
  await shot(admin, '10-admin-user-management')
  assert.equal((await fetch(`${api}/imports`, { headers: { Authorization: `Bearer ${adminIdentity.accessToken}` } })).status, 403)
  await admin.evaluate(() => { history.pushState(null, '', '/imports'); window.dispatchEvent(new PopStateEvent('popstate')) })
  await admin.getByRole('heading', { name: 'Access denied' }).waitFor()
  console.log('ADMIN profile 200, operator creation 201/201, financial access 403 and browser route denied')

  phase = 'operator dashboard and import workflow'
  const operator = await newPage()
  await operator.goto(`${origin}/login`)
  const firstLogin = await login(operator, first.name, first.password, 'OPERATOR', 'Overview')
  await operator.getByText('No completed runs.', { exact: false }).waitFor()
  await operator.getByRole('link', { name: 'Import data', exact: true }).click()
  await csvBoundaries(operator, firstLogin.accessToken)
  await operator.getByLabel('Internal payments CSV').setInputFiles(`${fixture}internal-payments.csv`)
  let upload = response(operator, '/imports/internal', 'POST')
  await operator.getByRole('button', { name: 'Upload internal CSV' }).click()
  let sent = await upload
  assert.equal(sent.status(), 201)
  const internal = await sent.json()
  await operator.getByText('CSV imported.', { exact: false }).first().waitFor()
  upload = response(operator, '/imports/internal', 'POST')
  await operator.getByRole('button', { name: 'Upload internal CSV' }).click()
  sent = await upload
  assert.equal(sent.status(), 200)
  assert.equal((await sent.json()).id, internal.id)
  await operator.getByText('Identical file already imported. Reused batch.', { exact: false }).waitFor()
  await operator.getByLabel('Provider settlements CSV').setInputFiles(`${fixture}provider-settlements.csv`)
  upload = response(operator, '/imports/provider', 'POST')
  await operator.getByRole('button', { name: 'Upload provider CSV' }).click()
  sent = await upload
  assert.equal(sent.status(), 201)
  const provider = await sent.json()
  await operator.getByRole('link', { name: 'provider-settlements.csv' }).waitFor()
  await accessibility(operator, 'imports')
  await shot(operator, '03-import-workflow')
  console.log('Internal/provider uploads 201, byte-identical internal replay 200 with the original ID, both listed')

  phase = 'reconciliation form, run summary, filtering and duplicate evidence'
  await operator.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Reconciliation' }).click()
  await operator.getByRole('link', { name: 'Start reconciliation' }).first().click()
  await operator.getByLabel('Internal payments batch').selectOption(internal.id)
  await operator.getByLabel('Provider settlements batch').selectOption(provider.id)
  await operator.getByLabel('Window start (UTC)').fill('2026-12-14T00:00')
  await operator.getByLabel('Window end (UTC)').fill('2026-12-15T00:00')
  await shot(operator, '04-reconciliation-creation')
  const started = response(operator, '/reconciliations', 'POST')
  await operator.getByRole('button', { name: 'Run reconciliation' }).click()
  const completed = await started
  assert.equal(completed.status(), 201)
  const run = await completed.json()
  assert.equal(run.totalReferences, 4)
  for (const category of ['MATCHED', 'AMOUNT_MISMATCH', 'MISSING_EXTERNAL', 'DUPLICATE_REFERENCE']) assert.equal(run.counts[category], 1)
  await operator.getByRole('heading', { name: 'Run summary' }).waitFor()
  for (const ref of ['PAY101','PAY102','PAY103','PAY104']) await operator.getByText(ref, { exact: true }).waitFor()
  const baselineResults = await (await request(`/reconciliations/${run.id}/results`, { token: firstLogin.accessToken })).json()
  assert.deepEqual(baselineResults.items.map(({ reference, category, amountDelta }) => [reference, category, amountDelta]), [
    ['PAY101','MATCHED','0.00'], ['PAY102','AMOUNT_MISMATCH','-100.00'],
    ['PAY103','MISSING_EXTERNAL',null], ['PAY104','DUPLICATE_REFERENCE',null],
  ])
  assert.equal(Object.values(run.counts).reduce((sum, value) => sum + value, 0), 4)
  await accessibility(operator, 'results')
  await shot(operator, '05-reconciliation-summary')
  await operator.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Reconciliation' }).click()
  await operator.getByRole('link', { name: 'Start reconciliation' }).first().click()
  await operator.getByLabel('Internal payments batch').selectOption(internal.id)
  await operator.getByLabel('Provider settlements batch').selectOption(provider.id)
  await operator.getByLabel('Window start (UTC)').fill('2026-12-14T00:00')
  await operator.getByLabel('Window end (UTC)').fill('2026-12-15T00:00')
  const replay = response(operator, '/reconciliations', 'POST')
  await operator.getByRole('button', { name: 'Run reconciliation' }).click()
  const repeated = await replay
  assert.equal(repeated.status(), 200)
  assert.equal((await repeated.json()).id, run.id)
  await operator.getByText('Reused the existing completed run.').waitFor()
  const filtered = operator.waitForResponse((result) => {
    const url = new URL(result.url())
    return url.pathname === `/api/v1/reconciliations/${run.id}/results`
      && url.searchParams.get('category') === 'DUPLICATE_REFERENCE'
  })
  await operator.getByLabel('Category').selectOption('DUPLICATE_REFERENCE')
  const duplicates = await (await filtered).json()
  assert.equal(duplicates.items.length, 1)
  assert.equal(duplicates.items[0].providerCandidates.length, 2)
  await operator.getByText('PAY104', { exact: true }).click()
  await operator.getByRole('heading', { name: 'Provider candidates (2)' }).waitFor()
  await operator.locator('.evidence').filter({ hasText: 'Provider candidates (2)' }).screenshot({ path: `${artifacts}/06-duplicate-evidence.png` })
  await operator.getByLabel('Category').selectOption('AMOUNT_MISMATCH')
  await operator.getByText('PAY102', { exact: true }).click()
  await operator.getByText('-100.00 INR', { exact: true }).last().waitFor()
  const before = await databaseSnapshot()
  console.log('Run 201 and identical replay 200; four persisted categories; filter and PAY104 two-candidate evidence verified; PAY102 -100.00 INR')

  phase = 'case creation, assignment, review, notes, resolve and reopen'
  const open = response(operator, '/investigations', 'POST')
  await operator.getByRole('button', { name: 'Open investigation' }).click()
  const opened = await open
  assert.equal(opened.status(), 201)
  const openedCase = await opened.json()
  casePath = `/investigations/${openedCase.id}`
  await operator.getByRole('heading', { name: 'Investigation case' }).waitFor()
  await displayedVersion(operator, 0)
  const duplicate = await request('/investigations', { method: 'POST', token: firstLogin.accessToken, body: { resultId: openedCase.resultId } })
  assert.equal(duplicate.status, 200)
  assert.equal((await duplicate.json()).id, openedCase.id)
  await operator.getByLabel('Eligible operator').selectOption(second.id)
  const assigned = await submitCase(operator, 'Save assignment', 'PATCH', 200)
  assert.equal(assigned.assigneeId, second.id)
  await displayedVersion(operator, 1)
  assert.equal((await submitCase(operator, 'Move to review', 'PATCH', 200)).status, 'IN_REVIEW')
  await displayedVersion(operator, 2)
  await operator.getByLabel('Note', { exact: true }).fill('Compared the gross amount with the provider rows.')
  assert.equal((await submitCase(operator, 'Add note', 'POST', 201, '/notes')).caseVersion, 3)
  await displayedVersion(operator, 3)
  await operator.getByLabel('Transition reason').fill('Documented the gross difference.')
  assert.equal((await submitCase(operator, 'Resolve case', 'PATCH', 200)).status, 'RESOLVED')
  await displayedVersion(operator, 4)
  await operator.getByLabel('Transition reason').fill('Review the provider evidence again.')
  assert.equal((await submitCase(operator, 'Reopen case', 'PATCH', 200)).status, 'REOPENED')
  await displayedVersion(operator, 5)
  await operator.getByText('Compared the gross amount with the provider rows.').waitFor()
  await accessibility(operator, 'case and audit')
  await shot(operator, '07-investigation-detail')
  await operator.getByRole('region', { name: 'Audit events' }).screenshot({ path: `${artifacts}/08-audit-history.png` })
  console.log('Case opened 201, assignment/review/resolve/reopen 200, note 201; case reached version 5')

  phase = 'report download and rediscovery after sign-out'
  const nav = operator.getByRole('navigation', { name: 'Workspace' })
  await nav.getByRole('link', { name: 'Reports' }).click()
  const report = operator.waitForEvent('download')
  await operator.getByRole('button', { name: 'Download CSV' }).click()
  const csv = await report
  assert.equal(csv.suggestedFilename(), `reconciliation-${run.id}.csv`)
  const records = parse(await readFile(await csv.path()), { columns: true })
  assert.deepEqual(records.map((row) => row.reference), ['PAY101', 'PAY102', 'PAY103', 'PAY104'])
  assert.equal(records[1].amount_delta, '-100.00')
  assert.equal(records[3].amount_delta, '')
  await operator.getByRole('button', { name: 'Sign out' }).click()
  await login(operator, first.name, first.password, 'OPERATOR', 'Reports')
  await nav.getByRole('link', { name: 'Overview' }).click()
  await operator.getByRole('heading', { name: 'Selected run summary' }).waitFor()
  await operator.getByRole('link', { name: 'internal-payments.csv' }).waitFor()
  await operator.getByRole('link', { name: 'PAY102' }).waitFor()
  await shot(operator, '02-operator-dashboard')
  await operator.getByRole('link', { name: 'PAY102' }).click()
  await displayedVersion(operator, 5)
  console.log('Downloaded and parsed four-row CSV; sign-out and fresh login rediscovered batches, run and case')

  phase = 'two operator contexts, database stale conflict and deliberate retry'
  const competing = await newPage()
  await competing.goto(`${origin}${casePath}`)
  await login(competing, second.name, second.password, 'OPERATOR', 'Investigation case')
  await displayedVersion(competing, 5)
  await competing.getByLabel('Note', { exact: true }).fill('Second operator draft preserved across the conflict.')
  assert.equal((await submitCase(operator, 'Move to review', 'PATCH', 200)).version, 6)
  assert.equal((await submitCase(competing, 'Add note', 'POST', 409, '/notes')).code, 'STALE_VERSION')
  await competing.getByRole('heading', { name: 'Case version conflict' }).waitFor()
  await displayedVersion(competing, 6)
  assert.equal(await competing.getByLabel('Note', { exact: true }).inputValue(), 'Second operator draft preserved across the conflict.')
  await shot(competing, '09-stale-version-conflict')
  await competing.getByRole('button', { name: 'Refresh case' }).click()
  await competing.getByRole('button', { name: 'I reviewed version 6' }).click()
  assert.equal((await submitCase(competing, 'Add note', 'POST', 201, '/notes')).caseVersion, 7)
  await competing.getByText('Second operator draft preserved across the conflict.').waitFor()
  const events = await (await fetch(`${api}${casePath}/audit`, { headers: { Authorization: `Bearer ${firstLogin.accessToken}` } })).json()
  assert.deepEqual(events.items.map((item) => item.caseVersion), [0, 1, 2, 3, 4, 5, 6, 7])
  assert.equal(events.items.filter((item) => item.action === 'NOTE_ADDED').length, 2)
  assert.deepEqual(events.items.slice(0, 7).map((event) => event.actorId), Array(7).fill(first.id))
  assert.equal(events.items[7].actorId, second.id)
  const resolvedAudit = await request(`${casePath}/audit?page=4&size=1`, { token: firstLogin.accessToken })
  assert.equal(resolvedAudit.status, 200)
  const resolution = (await resolvedAudit.json()).items[0]
  assert.equal(resolution.beforeState.status, 'IN_REVIEW')
  assert.equal(resolution.afterState.status, 'RESOLVED')
  assert.equal(resolution.afterState.resolutionReason, 'Documented the gross difference.')
  const invalid = await request(casePath, { method: 'PATCH', token: firstLogin.accessToken, body: { status: 'REOPENED', reason: 'Invalid test transition', expectedVersion: 7 } })
  assert.equal(invalid.status, 409)
  assert.equal((await invalid.json()).code, 'INVALID_TRANSITION')
  assert.equal(await databaseSnapshot(), before)
  console.log('Both sessions read version 5; winner 200/version 6; stale request 409; reviewed retry 201/version 7; audit 0–7; financial rows unchanged')

  phase = 'precision bounds and result pagination'
  await precisionAndPages(operator, firstLogin.accessToken)
  phase = 'browser failure states'
  await verifyBrowserFailures(operator, run.id)
  phase = 'packaged restart and production preview persistence'
  await stopBackend()
  await operator.reload()
  await operator.getByRole('heading', { name: 'Sign in to SettleGuard' }).waitFor()
  await operator.getByLabel('Username', { exact: true }).fill(first.name)
  await operator.getByLabel('Password', { exact: true }).fill(first.password)
  await operator.getByRole('button', { name: 'Sign in', exact: true }).click()
  await operator.getByRole('alert').filter({ hasText: 'Could not reach SettleGuard' }).waitFor()
  await startBackend()
  assert.equal(migrationHistory(), history)
  await operator.goto(`${origin}${casePath}`)
  const afterRestart = await login(operator, first.name, first.password, 'OPERATOR', 'Investigation case')
  await displayedVersion(operator, 7)
  assert.equal((await request(`/imports/${internal.id}`, { token: afterRestart.accessToken })).status, 200)
  assert.deepEqual((await (await request(`/reconciliations/${run.id}/results`, { token: afterRestart.accessToken })).json()).items, baselineResults.items)
  const persistedReport = await request(`/reports/reconciliations/${run.id}.csv`, { token: afterRestart.accessToken })
  assert.equal(persistedReport.status, 200)
  assert.deepEqual(parse(await persistedReport.text(), { columns: true }), records)
  console.log('Packaged backend stop showed real browser network error; restart retained Flyway history, import, run, case version and report')
  phase = 'administrator validation, pagination, deactivation and password change'
  await verifyAdminChanges(admin, adminIdentity.accessToken, adminPassword, 'workflow_admin', second)

  phase = 'responsive layout and final browser checks'
  await operator.setViewportSize({ width: 390, height: 844 })
  await operator.getByRole('button', { name: 'Open navigation' }).click()
  await operator.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Data imports' }).click()
  await operator.getByRole('heading', { name: 'Data imports' }).waitFor()
  assert.ok(await operator.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  assert.deepEqual(errors, [])
  console.log('390px workflow layout verified; ten sanitized screenshots saved')
} catch (error) {
  console.error(`Workflow verification failed in ${phase} (${error.name})`)
  if (error.name === 'AssertionError' && /^\w.* overflows at \d+px$/.test(error.message)) console.error(error.message)
  const site = error.stack?.split('\n').find((line) => /(?:release-workflow|release-checks|release-tools)\.mjs:\d+/.test(line))
  if (site) console.error(site.trim())
  process.exitCode = 1
} finally {
  try { await browser?.close() } finally { await stopBackend() }
}

// The Windows ConPTY addon can retain a native handle after its child exits.
process.exit(process.exitCode ?? 0)
