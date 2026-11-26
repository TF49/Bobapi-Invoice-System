import { test, expect, request as playwrightRequest, type APIRequestContext } from '@playwright/test'
import fs from 'fs'
import path from 'path'
import { fileURLToPath } from 'url'

/**
 * 盖章服务费分档 E2E：服务费 = max(¥10, 文件金额 × 1%)，不设上限。
 * 1. 页面：未填文件金额不能上传；填写金额后实时显示服务费公式；上传后按金额扣费，列表显示文件金额与服务费
 * 2. OpenAPI：sealAmount 必填；按 1% 扣费；同幂等键重放不重复扣费、改金额返回 40903；撤销原样退款
 * 测试前由管理员给盖章钱包临时充值，结束后撤销本次工单并冲回，盖章余额恢复到测试前。
 */

const API_URL = process.env.PLAYWRIGHT_API_URL || 'http://localhost:9090/api'
const ADMIN_USER = { username: process.env.E2E_ADMIN_USERNAME || 'admin', password: process.env.E2E_ADMIN_PASSWORD || 'admin123' }
const TEST_USER = { username: 'user', password: 'user123' }
const FIXTURE_PNG = path.resolve(path.dirname(fileURLToPath(import.meta.url)), 'fixtures/test_invoice.png')
const RUN_ID = Date.now().toString(36)
const TOP_UP = 100

test.describe.configure({ mode: 'default' })

let api: APIRequestContext
let userToken = ''
let adminToken = ''
let apiKey = ''
let userId = 0
let startSealBalance = 0
let toppedUp = false
const createdDocumentIds: number[] = []

const money = (value: number) => Math.round(value * 100) / 100
const idem = (tag: string) => `e2e-seal-${RUN_ID}-${tag}-${Math.random().toString(36).slice(2, 8)}`

async function login(username: string, password: string) {
  const res = await api.post(`${API_URL}/auth/login`, { data: { username, password } })
  const body = await res.json()
  expect(body.code, `登录 ${username}`).toBe(200)
  return body.data.token as string
}

async function sealQuota() {
  const res = await api.get(`${API_URL}/documents/quota`, { headers: { Authorization: `Bearer ${userToken}` } })
  return (await res.json()).data as { userId: number; balance: number }
}

async function sealBalance() {
  return Number((await sealQuota()).balance)
}

async function myDocuments() {
  const res = await api.get(`${API_URL}/documents/my`, { headers: { Authorization: `Bearer ${userToken}` } })
  return (await res.json()).data as Array<{ id: number; sourceFileName: string; sealAmount: number | null; feeAmount: number; status: string }>
}

function uploadFixture(name: string) {
  return { name, mimeType: 'image/png', buffer: fs.readFileSync(FIXTURE_PNG) }
}

async function openUpload(fileName: string, sealAmount: string | undefined, key: string) {
  const multipart: Record<string, string | { name: string; mimeType: string; buffer: Buffer }> = { file: uploadFixture(fileName) }
  if (sealAmount !== undefined) multipart.sealAmount = sealAmount
  const res = await api.post(`${API_URL}/open/v1/documents`, {
    headers: { 'X-API-KEY': apiKey, 'Idempotency-Key': key },
    multipart
  })
  return res.json()
}

test.beforeAll(async () => {
  api = await playwrightRequest.newContext()
  userToken = await login(TEST_USER.username, TEST_USER.password)
  adminToken = await login(ADMIN_USER.username, ADMIN_USER.password)
  const keyRes = await api.get(`${API_URL}/users/api-key`, { headers: { Authorization: `Bearer ${userToken}` } })
  apiKey = (await keyRes.json()).data.apiKey
  const quota = await sealQuota()
  userId = Number(quota.userId)
  startSealBalance = Number(quota.balance)

  // 管理员临时给盖章钱包充值，保证有足够余额测试 ¥50 档
  const res = await api.post(`${API_URL}/documents/admin/quota/adjust?userId=${userId}`, {
    headers: { Authorization: `Bearer ${adminToken}` },
    data: { amount: TOP_UP, remark: `E2E 盖章分档计费测试充值 (${RUN_ID})` }
  })
  expect((await res.json()).code).toBe(200)
  toppedUp = true
})

test.afterAll(async () => {
  for (const id of createdDocumentIds) {
    await api.post(`${API_URL}/open/v1/documents/${id}/cancel`, { headers: { 'X-API-KEY': apiKey } })
  }
  if (toppedUp) {
    await api.post(`${API_URL}/documents/admin/quota/adjust?userId=${userId}`, {
      headers: { Authorization: `Bearer ${adminToken}` },
      data: { amount: -TOP_UP, remark: `E2E 盖章分档计费测试结束冲回 (${RUN_ID})` }
    })
  }
  console.log(`[E2E] 盖章余额：测试前 ¥${startSealBalance.toFixed(2)}，清理后 ¥${(await sealBalance()).toFixed(2)}`)
  await api.dispose()
})

test('1. 页面上传：必须填写文件金额，实时显示服务费公式，按金额分档扣费', async ({ page }) => {
  const before = await sealBalance()
  const fileName = `e2e-seal-${RUN_ID}.png`

  await page.goto('/login')
  await page.getByLabel('用户名').fill(TEST_USER.username)
  await page.getByLabel('密码').fill(TEST_USER.password)
  await page.getByRole('button', { name: '登录系统' }).click()
  await expect(page).not.toHaveURL(/\/login/)
  await page.goto('/user/documents')

  const hint = page.locator('[data-testid="seal-fee-hint"]')
  const amountInput = page.locator('[data-testid="seal-amount-input"] input')
  const fileInput = page.locator('.direct-document-uploader input[type="file"]')
  await expect(page.locator('.fee-badge')).toContainText('起步 ¥10，文件金额 ¥1,000 以上按 1%')
  await expect(hint).toContainText('请先填写文件金额')

  // 未填写文件金额：拦截上传，不扣费
  await fileInput.setInputFiles(FIXTURE_PNG)
  await expect(page.locator('.el-message--warning')).toContainText('请先填写需盖章文件的金额')
  expect(await sealBalance()).toBe(before)

  // 不足 ¥1,000：起步价 ¥10
  await amountInput.fill('800')
  await amountInput.blur()
  await expect(hint).toContainText('预计服务费：¥10.00')
  await expect(hint).toContainText('文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥10.00')

  // ¥1,000 及以上：按 1%
  await amountInput.fill('5000')
  await amountInput.blur()
  await expect(hint).toContainText('预计服务费：¥50.00')
  await expect(hint).toContainText('文件金额 ¥5,000.00 × 1% = ¥50.00')

  await fileInput.setInputFiles({ name: fileName, mimeType: 'image/png', buffer: fs.readFileSync(FIXTURE_PNG) })
  await expect(page.locator('.el-message--success')).toContainText('已成功上传并扣除服务费 ¥50.00')

  const doc = (await myDocuments()).find(d => d.sourceFileName === fileName)
  expect(doc, '应能查到刚上传的工单').toBeTruthy()
  createdDocumentIds.push(doc!.id)
  expect(Number(doc!.sealAmount)).toBe(5000)
  expect(Number(doc!.feeAmount)).toBe(50)
  expect(await sealBalance()).toBe(money(before - 50))

  // 列表显示文件金额与服务费
  const row = page.locator('.document-table tr', { hasText: fileName }).first()
  await expect(row).toContainText('¥ 5000.00')
  await expect(row).toContainText('¥ 50.00')

  // 撤销：按工单实际服务费原样退还
  const cancelRes = await api.post(`${API_URL}/documents/${doc!.id}/cancel`, { headers: { Authorization: `Bearer ${userToken}` } })
  expect((await cancelRes.json()).code).toBe(200)
  expect(await sealBalance()).toBe(before)
})

test('2. OpenAPI 上传：sealAmount 必填，按 1% 扣费，幂等与撤销退款', async () => {
  const before = await sealBalance()

  // 不传文件金额：40003，不扣费
  const missing = await openUpload(`e2e-open-missing-${RUN_ID}.png`, undefined, idem('missing'))
  expect(missing.code).toBe(40003)
  expect(missing.message).toContain('文件金额不能为空')
  const invalid = await openUpload(`e2e-open-invalid-${RUN_ID}.png`, '12.345', idem('invalid'))
  expect(invalid.code).toBe(40003)
  expect(await sealBalance()).toBe(before)

  // ¥1,234.56 × 1% = ¥12.35
  const key = idem('ok')
  const fileName = `e2e-open-${RUN_ID}.png`
  const created = await openUpload(fileName, '1234.56', key)
  expect(created.code).toBe(200)
  createdDocumentIds.push(Number(created.data.id))
  expect(Number(created.data.sealAmount)).toBe(1234.56)
  expect(Number(created.data.feeAmount)).toBe(12.35)
  expect(await sealBalance()).toBe(money(before - 12.35))

  // 同幂等键、同文件、同金额：返回首次记录，不重复扣费
  const replay = await openUpload(fileName, '1234.56', key)
  expect(replay.code).toBe(200)
  expect(replay.data.id).toBe(created.data.id)
  expect(await sealBalance()).toBe(money(before - 12.35))

  // 同幂等键但金额不同：40903
  const conflict = await openUpload(fileName, '9999', key)
  expect(conflict.code).toBe(40903)

  // 不足 ¥10 的金额也按 ¥10 起步价
  const tiny = await openUpload(`e2e-open-tiny-${RUN_ID}.png`, '5', idem('tiny'))
  expect(tiny.code).toBe(200)
  createdDocumentIds.push(Number(tiny.data.id))
  expect(Number(tiny.data.feeAmount)).toBe(10)
  expect(await sealBalance()).toBe(money(before - 22.35))

  // 撤销：分别原样退还 ¥12.35 与 ¥10
  for (const id of [created.data.id, tiny.data.id]) {
    const res = await api.post(`${API_URL}/open/v1/documents/${id}/cancel`, { headers: { 'X-API-KEY': apiKey } })
    expect((await res.json()).code).toBe(200)
  }
  expect(await sealBalance()).toBe(before)
})
