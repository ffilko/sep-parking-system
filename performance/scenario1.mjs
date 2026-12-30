// Scenario 1: many buyers pay for parking by card at the same moment.
// Run from the repository root: node --env-file=.env performance/scenario1.mjs
// It adds test buyers, accounts and cards (named load-...) to the three databases, so use a copy of the data.
import { spawnSync } from 'node:child_process'
import { createHmac, randomBytes, randomUUID } from 'node:crypto'
import { existsSync, readFileSync } from 'node:fs'
import { setDefaultCACertificates, getCACertificates } from 'node:tls'

const env = process.env
const BUYERS = Number(env.LOAD_BUYERS ?? 2000)
const SHARED = Math.floor(BUYERS / 10) // these buyers share one account that can pay for only half of them
const PARKING = env.LOAD_PARKING_URL ?? 'https://localhost:8444'
const PSP = env.LOAD_PSP_URL ?? 'https://localhost:8443'
const TLS = env.LOAD_TLS_DIR ?? '.docker-tls'
const PSQL = (env.LOAD_PSQL ?? 'docker compose exec -T db psql -U postgres').split(' ')
const DB = { parking: env.LOAD_PARKING_DB ?? 'parking_db', psp: env.LOAD_PSP_DB ?? 'psp_db', bank: env.LOAD_BANK_DB ?? 'bank_db' }
const WAIT_MS = Number(env.LOAD_WAIT_SECONDS ?? 300) * 1000
const run = `load-${Date.now().toString(36)}`

setDefaultCACertificates([...getCACertificates(), ...['parking', 'psp', 'bank'].map((name) => `${TLS}/${name}-backend.crt`)
  .filter(existsSync).map((file) => readFileSync(file, 'utf8'))])

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
function sql(database, text) {
  const result = spawnSync(PSQL[0], [...PSQL.slice(1), '-d', DB[database], '-Atq', '-v', 'ON_ERROR_STOP=1'],
    { input: text, encoding: 'utf8', maxBuffer: 1e8 })
  if (result.status !== 0) throw new Error(`${database} database: ${result.stderr || result.error}`)
  return result.stdout.trim().split(/\r?\n/).filter(Boolean).map((line) => line.split('|'))
}
const values = (rows) => rows.map((row) => `(${row.map((value) => `'${value}'`).join(',')})`).join(',')
const cents = (amount) => Math.round(Number(amount) * 100)

// ---------- buyers, accounts and cards
const cardKey = Buffer.from(env.BANK_CARD_HMAC_KEY ?? '', 'base64')
if (cardKey.length !== 32) throw new Error('Set BANK_CARD_HMAC_KEY to the key of the running bank')
const hmac = (text) => createHmac('sha256', cardKey).update(text).digest()
const cvv = (pan) => String(((hmac(`cvv:${pan}|12/30`).readInt32BE(0) % 1000) + 1000) % 1000).padStart(3, '0')
function visa(number) {
  const start = `4${String(number).padStart(14, '0')}`
  const sum = [...start].reduce((total, digit, i) => {
    const value = i % 2 === 0 ? digit * 2 : Number(digit)
    return total + (value > 9 ? value - 9 : value)
  }, 0)
  return start + ((10 - (sum % 10)) % 10)
}

async function api(method, url, body, headers = {}) {
  const response = await fetch(url, {
    method, redirect: 'manual', headers: { ...(body && !(body instanceof URLSearchParams) && { 'Content-Type': 'application/json' }), ...headers },
    body: body instanceof URLSearchParams ? body : body && JSON.stringify(body),
  })
  const text = await response.text()
  if (response.status >= 400) throw Object.assign(new Error(text.slice(0, 200)), { status: response.status })
  return text.startsWith('{') || text.startsWith('[') ? JSON.parse(text) : text
}

async function prepare() {
  const zone = (await api('GET', `${PARKING}/api/parking-zones`)).find(({ currency }) => currency === 'RSD')
  if (!zone) throw new Error('Add a parking zone with prices in RSD')
  const price = Math.ceil(zone.minDurationMinutes / 60) * Number(zone.hourlyRate)
  const password = randomBytes(12).toString('hex')
  const email = (i) => `${run}-${i}@example.test`
  await api('POST', `${PARKING}/api/auth/register`, { email: email(0), password })
  sql('parking', `
    INSERT INTO parking_users (email, password_hash, created_at)
      SELECT '${run}-' || i || '@example.test', password_hash, now() FROM parking_users, generate_series(1, ${BUYERS - 1}) i
      WHERE email = '${email(0)}';
    INSERT INTO vehicles (owner_id, registration_plate) SELECT id, 'LOAD-' || id FROM parking_users WHERE email LIKE '${run}-%';`)
  const vehicles = new Map(sql('parking', `SELECT u.email, v.id FROM vehicles v JOIN parking_users u ON u.id = v.owner_id
    WHERE u.email LIKE '${run}-%'`))

  const shared = randomUUID()
  const funds = new Map([[shared, (SHARED / 2) * price]])
  const base = Date.now() * 10
  const buyers = Array.from({ length: BUYERS }, (_, i) => {
    const account = i < SHARED ? shared : randomUUID()
    if (i >= SHARED) funds.set(account, price * 2)
    return { i, account, pan: visa((base + i) % 1e14), vehicleId: Number(vehicles.get(email(i))), steps: {}, retries: 0 }
  })
  sql('bank', `
    INSERT INTO bank_accounts (id, username, password_hash, available_rsd)
      VALUES ${values([...funds].map(([id, amount]) => [id, `${run}-${id}`, 'unused', amount]))};
    INSERT INTO payment_cards (id, account_id, pan_hmac, pan_last4, expiry)
      VALUES ${values(buyers.map(({ account, pan }) => [randomUUID(), account, hmac(`pan:${pan}`).toString('hex'), pan.slice(-4), '12/30']))};`)

  // Passwords are slow to check on purpose, so buyers log in before the measured part, a few at a time.
  const queue = [...buyers]
  await Promise.all(Array.from({ length: 16 }, async () => {
    for (let buyer; (buyer = queue.pop());) {
      const { accessToken } = await api('POST', `${PARKING}/api/auth/login`, { email: email(buyer.i), password })
      buyer.auth = { Authorization: `Bearer ${accessToken}` }
    }
  }))
  return { buyers, funds, zone }
}

// ---------- one buyer
const errors = {}
async function step(buyer, name, action) {
  const start = performance.now()
  for (let attempt = 1; ; attempt++) {
    try {
      const result = await action()
      buyer.steps[name] = performance.now() - start
      return result
    } catch (error) {
      const key = `${name}: ${error.status ?? error.cause?.code ?? error.message}`
      errors[key] = (errors[key] ?? 0) + 1
      // Like a buyer who clicks again; an answer such as 400 or 409 would not change.
      if (attempt === 5 || (error.status && error.status < 500)) throw error
      buyer.retries++
      await sleep(1000 + Math.random() * 2000)
    }
  }
}

async function buy(buyer, zone) {
  const order = await step(buyer, '1 parking: nalog', () => api('POST', `${PARKING}/api/parking-orders`,
    { zoneId: zone.id, vehicleId: buyer.vehicleId, durationMinutes: zone.minDurationMinutes }, buyer.auth))
  buyer.orderId = order.id
  const { paymentUrl } = await step(buyer, '2 parking -> PSP: init', () => api('POST',
    `${PARKING}/api/parking-orders/${order.id}/payment`, undefined, buyer.auth))
  const id = paymentUrl.split('/').pop()
  await step(buyer, '3 PSP: stranica', () => api('GET', `${PSP}/api/public/payments/${id}`))
  const bank = await step(buyer, '4 PSP -> banka: izbor kartice', () => api('POST',
    `${PSP}/api/public/payments/${id}/method`, { method: 'CARD' }))
  await step(buyer, '5 banka: forma', () => api('GET', bank.paymentUrl))
  await step(buyer, '6 banka: naplata', () => api('POST', bank.paymentUrl, new URLSearchParams({
    pan: buyer.pan, expiry: '12/30', securityCode: cvv(buyer.pan), holderName: 'Test Kupac' })))
  buyer.submittedAt = Date.now()
}

// ---------- what the three systems agreed on
function verify(buyers, funds, startedAt) {
  const orders = sql('parking', `SELECT o.id, o.payment_reference, o.status, o.total_price, s.id FROM parking_orders o
    JOIN parking_users u ON u.id = o.owner_id LEFT JOIN parking_sessions s ON s.order_id = o.id WHERE u.email LIKE '${run}-%'`)
  const psp = new Map(sql('psp', `SELECT merchant_order_id, id, status FROM transactions
    WHERE created_at >= '${startedAt}'`).map(([reference, ...rest]) => [reference, rest]))
  const bank = new Map(sql('bank', `SELECT p.psp_transaction_id, r.result, r.amount_rsd, r.account_id FROM payment_results r
    JOIN acquirer_payments p ON p.id = r.payment_id WHERE r.decided_at >= '${startedAt}'`).map(([id, ...rest]) => [id, rest]))
  const left = new Map(sql('bank', `SELECT id, available_rsd FROM bank_accounts WHERE username LIKE '${run}-%'`))
  const submitted = new Set(buyers.filter(({ submittedAt }) => submittedAt).map(({ orderId }) => String(orderId)))
  const charged = new Map()
  const count = { PAID: 0, PAYMENT_FAILED: 0, undecided: 0, mismatch: 0, wrongBalance: 0, sharedPaid: 0 }
  const shared = buyers[0]?.account
  for (const [id, reference, status, price, session] of orders) {
    const [transactionId, pspStatus] = psp.get(reference) ?? []
    const [result, amount, account] = bank.get(transactionId) ?? []
    if (result === 'SUCCESS') {
      charged.set(account, (charged.get(account) ?? 0) + cents(amount))
      if (account === shared) count.sharedPaid++
    }
    if (status in count) count[status]++
    else if (submitted.has(id)) count.undecided++
    const paid = status === 'PAID'
    if (paid !== Boolean(session) || paid !== (pspStatus === 'SUCCESS') || paid !== (result === 'SUCCESS')
        || (paid && cents(amount) !== cents(price))) count.mismatch++
  }
  for (const [account, amount] of funds) {
    const now = cents(left.get(account))
    if (now < 0 || cents(amount) - now !== (charged.get(account) ?? 0)) count.wrongBalance++
  }
  return count
}

const percentile = (sorted, p) => sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * p))] ?? 0
const seconds = (ms) => (ms / 1000).toFixed(1)

console.log(`Priprema ${BUYERS} kupaca (${SHARED} deli jedan račun sa novcem za ${SHARED / 2})…`)
const { buyers, funds, zone } = await prepare()
const [[startedAt]] = sql('parking', 'SELECT now()')
console.log('Svi kupuju u istom trenutku.')
const start = Date.now()
const results = await Promise.allSettled(buyers.map((buyer) => buy(buyer, zone)))
const bought = Date.now() - start
const pending = () => Number(sql('parking', `SELECT count(*) FROM parking_orders o JOIN parking_users u ON u.id = o.owner_id
  WHERE u.email LIKE '${run}-%' AND o.status = 'PENDING_PAYMENT' AND o.id IN (${[0, ...buyers.filter((b) => b.submittedAt).map((b) => b.orderId)]})`)[0][0])
let open
while ((open = pending()) > 0 && Date.now() - start - bought < WAIT_MS) await sleep(1000)
const confirmed = Date.now() - start
const count = verify(buyers, funds, startedAt)

const names = [...new Set(buyers.flatMap(({ steps }) => Object.keys(steps)))].sort()
console.table(Object.fromEntries(names.map((name) => {
  const times = buyers.map(({ steps }) => steps[name]).filter((time) => time !== undefined).sort((a, b) => a - b)
  return [name, { uspelo: times.length, 'p50 (s)': seconds(percentile(times, 0.5)), 'p95 (s)': seconds(percentile(times, 0.95)), 'max (s)': seconds(times.at(-1)) }]
})))
console.log('Greške po koraku:', errors)
console.log(`Do kraja plaćanja stiglo: ${results.filter(({ status }) => status === 'fulfilled').length}/${BUYERS} za ${seconds(bought)} s, ponovljenih klikova: ${buyers.reduce((sum, { retries }) => sum + retries, 0)}`)
console.log(`Parking potvrdio sve posle ${seconds(confirmed)} s, bez potvrde ostalo: ${open}`)
console.log('Slaganje parking / PSP / banka:', count)
const ok = results.every(({ status }) => status === 'fulfilled') && open === 0 && count.mismatch === 0 && count.wrongBalance === 0
  && count.undecided === 0 && count.sharedPaid === SHARED / 2 && count.PAID === BUYERS - SHARED / 2
console.log(ok ? 'USPEŠNO: niko nije naplaćen dvaput i nijedna uplata nije izgubljena.' : 'NEUSPEŠNO')
process.exitCode = ok ? 0 : 1
