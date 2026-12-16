import assert from 'node:assert/strict'
import { randomBytes } from 'node:crypto'
import { setTimeout as delay } from 'node:timers/promises'
import { api, origin, query, request, tools, upload } from './release-tools.mjs'

const axe = tools('axe-core')
const header = 'reference,gross_amount,currency,payment_status,occurred_at\n'
const providerHeader = 'reference,gross_amount,currency,provider_status,settled_at\n'
const start = '2026-12-14T00:00:00Z'
const end = '2026-12-15T00:00:00Z'

export async function accessibility(page, screen) {
  for (const width of [1440, 1280, 768, 390]) {
    await page.setViewportSize({ width, height: 900 })
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), `${screen} overflows at ${width}px`)
    if (width === 390 && await page.getByRole('button', { name: 'Open navigation' }).isVisible()) {
      await page.getByRole('button', { name: 'Open navigation' }).click()
      assert.ok(await page.getByRole('navigation', { name: 'Workspace' }).isVisible())
      await page.getByRole('button', { name: 'Close navigation' }).click()
    }
    if (width === 1440) {
      if (!(await page.evaluate(() => Boolean(window.axe)))) await page.addScriptTag({ content: axe.source })
      const scan = page.evaluate(() => window.axe.run({
        runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'] },
      }))
      const result = await Promise.race([scan, delay(25_000, undefined, { ref: false }).then(() => {
        throw new Error(`Accessibility scan timed out on ${screen}`)
      })])
      const rules = result.violations.map(({ id, nodes }) => `${id}(${nodes.length})`)
      console.log(`Accessibility ${screen} ${width}px: ${rules.join(', ') || 'zero violations'}`)
    }
  }
  await page.setViewportSize({ width: 1440, height: 900 })
  console.log(`Responsive ${screen}: 1440, 1280, 768 and 390px checked`)
}

export async function csvBoundaries(page, token) {
  const valid = `RELEASE,10.00,INR,CAPTURED,${start}\n`
  const cases = [
    ['empty', '', 422], ['header', 'wrong,header\n100,200\n', 422],
    ['encoding', Buffer.from([0xc3, 0x28]), 422], ['quotes', header + '"unclosed,10.00,INR,CAPTURED,' + start, 422],
    ['amount', header + valid.replace('10.00', 'oops'), 422],
    ['status', header + valid.replace('CAPTURED', 'UNSUPPORTED'), 422],
    ['time', header + valid.replace(start, 'not-a-date'), 422],
    ['currency', header + valid.replace('INR', 'USD'), 422],
    ['precision', header + valid.replace('10.00', '10.000'), 422],
    ['missing', header + valid.replace('10.00,', ','), 422],
    ['bytes', Buffer.alloc(5 * 1024 * 1024 + 1, 120), 413],
    ['records', header + valid.repeat(10_001), 422],
  ]
  const count = "SELECT (SELECT count(*) FROM import_batches) || ':' || (SELECT count(*) FROM internal_transactions) || ':' || (SELECT count(*) FROM provider_statement_rows)"
  const before = query(count)
  for (const [name, bytes, status] of cases) {
    const result = await request('/imports/internal', { method: 'POST', token, form: upload(bytes, `${name}.csv`) })
    assert.equal(result.status, status, name)
    assert.match(result.headers.get('content-type') ?? '', /application\/problem\+json/)
    assert.equal((await result.json()).code, status === 413 ? 'FILE_TOO_LARGE' : 'INVALID_CSV')
  }
  const input = page.getByLabel('Internal payments CSV')
  await input.setInputFiles({ name: 'wrong-currency.csv', mimeType: 'text/csv', buffer: Buffer.from(header + valid.replace('INR', 'USD')) })
  await page.getByRole('button', { name: 'Upload internal CSV' }).click()
  await page.getByRole('list', { name: 'CSV validation errors' }).filter({ hasText: /Row 2.*currency/ }).waitFor()
  await input.setInputFiles({ name: 'empty.csv', mimeType: 'text/csv', buffer: Buffer.alloc(0) })
  await page.getByRole('button', { name: 'Upload internal CSV' }).click()
  await page.getByRole('alert').filter({ hasText: 'Choose a nonempty CSV file' }).waitFor()
  assert.equal(query(count), before)
  console.log('Twelve actual API CSV failures, browser row/field error and empty-file guidance, unchanged batch and source counts')
}

export async function precisionAndPages(page, token) {
  const large = '99999999999999999.99'
  const rows = Array.from({ length: 26 }, (_, i) => `PAGE${String(i).padStart(2, '0')}`)
  const internal = header + rows.map((ref) => `${ref},2.00,INR,CAPTURED,${start}\n`).join('')
    + `ZZTOP,${large},INR,CAPTURED,${start}\nBOUNDARY,50.00,INR,CAPTURED,${end}\n`
  const provider = providerHeader + rows.map((ref) => `${ref},2.00,INR,SETTLED,${start}\n`).join('')
    + `ZZTOP,99999999999999999.98,INR,SETTLED,${start}\nBOUNDARY,50.00,INR,SETTLED,${end}\n`
  const internalResponse = await request('/imports/internal', { method: 'POST', token, form: upload(internal, 'precision-internal.csv') })
  const providerResponse = await request('/imports/provider', { method: 'POST', token, form: upload(provider, 'precision-provider.csv') })
  assert.equal(internalResponse.status, 201)
  assert.equal(providerResponse.status, 201)
  const internalBatchId = (await internalResponse.json()).id
  const providerBatchId = (await providerResponse.json()).id
  async function run(windowStart, windowEnd) {
    const response = await request('/reconciliations', { method: 'POST', token, body: { internalBatchId, providerBatchId, windowStart, windowEnd } })
    assert.equal(response.status, 201)
    return response.json()
  }
  const completed = await run(start, end)
  assert.equal(completed.totalReferences, 27)
  assert.equal(completed.counts.MATCHED, 26)
  assert.equal(completed.counts.AMOUNT_MISMATCH, 1)
  const results = await (await request(`/reconciliations/${completed.id}/results?page=1`, { token })).json()
  assert.deepEqual(results.items.map(({ reference }) => reference), ['PAGE25', 'ZZTOP'])
  assert.equal(results.items[1].expectedAmount, large)
  assert.equal(results.items[1].amountDelta, '-0.01')
  await page.evaluate((id) => { history.pushState(null, '', `/reconciliation/${id}`); window.dispatchEvent(new PopStateEvent('popstate')) }, completed.id)
  await page.getByText(/Page 1 of 2/).waitFor()
  await page.getByRole('button', { name: 'Next', exact: true }).click()
  await page.getByText(/Page 2 of 2/).waitFor()
  await page.getByText('ZZTOP', { exact: true }).click()
  await page.getByText('99,99,99,99,99,99,99,999.99 INR', { exact: true }).waitFor()
  await page.getByText('-0.01 INR', { exact: true }).first().waitFor()
  const past = await (await request(`/reconciliations/${completed.id}/results?page=9`, { token })).json()
  assert.equal(past.items.length, 0)
  const empty = await run('2026-12-16T00:00:00Z', '2026-12-17T00:00:00Z')
  assert.equal(empty.totalReferences, 0)
  await page.evaluate((id) => { history.pushState(null, '', `/reconciliation/${id}`); window.dispatchEvent(new PopStateEvent('popstate')) }, empty.id)
  await page.getByText('No results on this page.').waitFor()
  console.log('Browser result page 2: exact 17-digit INR amount and -0.01; UTC end boundary excluded; out-of-range and empty runs verified')
}

export async function verifyAdminChanges(page, bearer, oldPassword, username, operator) {
  for (let cursor = 0; cursor < 24; cursor++) {
    const response = await request('/users', { method: 'POST', token: bearer, body: {
      username: `zz_release_${String(cursor).padStart(2, '0')}`, password: randomBytes(24).toString('base64url'),
    } })
    assert.equal(response.status, 201)
  }
  await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'User management' }).click()
  await page.getByText(/Page 1 of 2/).waitFor()
  await page.getByRole('button', { name: 'Next', exact: true }).click()
  await page.getByText(/Page 2 of 2/).waitFor()
  await page.getByRole('button', { name: 'Previous', exact: true }).click()
  await page.getByLabel('Operator username').fill(operator.name)
  await page.getByLabel('Initial password', { exact: true }).fill(randomBytes(24).toString('base64url'))
  await page.getByRole('button', { name: 'Create operator' }).click()
  await page.getByRole('alert').filter({ hasText: 'That username is already in use.' }).waitFor()
  await page.getByLabel('Operator username').fill('x')
  await page.getByRole('button', { name: 'Create operator' }).click()
  await page.getByRole('alert').filter({ hasText: /Use 3/ }).waitFor()
  const access = await request('/auth/login', { method: 'POST', body: { username: operator.name, password: operator.password } })
  assert.equal(access.status, 200)
  const operatorToken = (await access.json()).accessToken
  await page.getByRole('link', { name: operator.name }).click()
  await page.getByRole('button', { name: 'Deactivate operator' }).click()
  await page.waitForFunction(() => document.activeElement?.textContent?.trim() === 'Cancel')
  await page.keyboard.press('Enter')
  await page.waitForFunction(() => document.activeElement?.textContent?.trim() === 'Deactivate operator')
  await page.keyboard.press('Enter')
  await page.waitForFunction(() => document.activeElement?.textContent?.trim() === 'Cancel')
  await page.getByRole('button', { name: 'Confirm deactivation' }).click()
  await page.getByText('Operator deactivated.').waitFor()
  await page.waitForFunction((name) => document.activeElement?.textContent?.trim() === name, operator.name)
  assert.equal((await request('/auth/me', { token: operatorToken })).status, 401)
  const updated = await (await request(`/users/${operator.id}`, { token: bearer })).json()
  assert.equal(updated.active, false)
  assert.deepEqual(Object.keys(updated).sort(), ['active', 'createdAt', 'id', 'role', 'updatedAt', 'username'])
  const next = randomBytes(24).toString('base64url')
  await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Account settings' }).click()
  await page.getByLabel('Current password', { exact: true }).fill(oldPassword)
  await page.getByLabel('New password', { exact: true }).fill(next)
  await page.getByLabel('Confirm new password', { exact: true }).fill(next)
  await page.getByRole('button', { name: 'Change password' }).click()
  await page.getByText('Password changed. Sign in with your new password.').waitFor()
  assert.equal((await request('/auth/me', { token: bearer })).status, 401)
  const relogin = await request('/auth/login', { method: 'POST', body: { username, password: next } })
  assert.equal(relogin.status, 200)
  assert.equal(query("SELECT count(*) FROM users WHERE role='ADMIN' AND credential_version=1"), '1')
  assert.equal(query("SELECT count(*) FROM users WHERE role='OPERATOR' AND NOT active AND credential_version=1"), '1')
  console.log('Browser ADMIN list page 2, duplicate and invalid username, deactivation, password change and sign-out verified')
}

export async function verifyBrowserFailures(page, runId) {
  await page.evaluate(() => { history.pushState(null, '', '/reports'); window.dispatchEvent(new PopStateEvent('popstate')) })
  await page.getByRole('heading', { name: 'Reports', exact: true }).waitFor()
  const report = `${api}/reports/reconciliations/${runId}.csv`
  let downloads = 0
  const listener = () => { downloads++ }
  page.on('download', listener)
  try {
    for (const scenario of [{ status: 404, text: 'This record is unavailable.' }, { status: 500, text: 'The request could not be completed.' }]) {
      await page.route(report, (route) => {
        if (route.request().method() === 'OPTIONS') return route.continue()
        return route.fulfill({ status: scenario.status, contentType: 'application/problem+json',
          headers: { 'access-control-allow-origin': origin }, body: JSON.stringify({ code: 'REQUEST_FAILED', detail: 'internal test marker' }) })
      })
      const row = page.getByRole('row').filter({ hasText: runId })
      await row.getByRole('button', { name: 'Download CSV' }).click()
      await row.getByRole('alert').filter({ hasText: scenario.text }).waitFor()
      assert.equal(await page.getByText('internal test marker').count(), 0)
      await page.unroute(report)
    }
    assert.equal(downloads, 0)
    await page.route('**/api/v1/imports?**', async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 12_000))
      await route.abort().catch(() => {})
    })
    await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Data imports' }).click()
    await page.getByRole('alert').filter({ hasText: 'The request timed out.' }).waitFor({ timeout: 15_000 })
    await page.unroute('**/api/v1/imports?**')
  } finally {
    page.off('download', listener)
  }
  console.log('Browser simulations: report 404 and 500 failed safely, no download or raw detail, actual Axios deadline fired on delayed discovery')
}
