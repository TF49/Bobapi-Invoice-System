import { test, expect, request as playwrightRequest, type APIRequestContext, type Page } from '@playwright/test'
import path from 'path'
import { fileURLToPath } from 'url'

/**
 * 扣费与充值全流程 E2E（余额以人民币计价）：
 * 1. 余额检查（页面 + OpenAPI）
 * 2. 充值：页面提交 1:1 充值申请 → 管理员审核通过 → 余额按 1:1 增加
 * 3. 手动申请开票：税率下拉标注扣除费率、下方显示计算公式，提交后按「开票金额 × (税率 + 加点)」扣费
 * 4. API Key 申请开票：单张 / 批量 / 余额不足 / 取消退款
 * 测试结束后取消本次创建的发票并冲回本次充值，余额恢复到测试前。
 */

const API_URL = process.env.PLAYWRIGHT_API_URL || 'http://localhost:9090/api'
// 管理员账号从环境变量读取（本地 admin 密码已由 V9 迁移改为高强度密码，不写入代码）
const ADMIN_USER = { username: process.env.E2E_ADMIN_USERNAME || 'admin', password: process.env.E2E_ADMIN_PASSWORD || 'admin123' }
const TEST_USER = { username: 'user', password: 'user123' }
const FIXTURE_PNG = path.resolve(path.dirname(fileURLToPath(import.meta.url)), 'fixtures/test_invoice.png')

const RUN_ID = Date.now().toString(36)
const COMPANY_PREFIX = `E2E扣费_${RUN_ID}`
const RECHARGE_FEE = 30

// 各步骤按顺序执行（workers=1）；某步失败不跳过后续步骤
test.describe.configure({ mode: 'default' })

let api: APIRequestContext
let userToken = ''
let adminToken = ''
let userId = 0
let apiKey = ''
let startBalance = 0
let rechargeApproved = false
const createdInvoiceIds: number[] = []

const money = (value: number) => Math.round(value * 100) / 100
const idem = (tag: string) => `e2e-${RUN_ID}-${tag}-${Math.random().toString(36).slice(2, 8)}`

async function login(username: string, password: string) {
  const res = await api.post(`${API_URL}/auth/login`, { data: { username, password } })
  const body = await res.json()
  expect(body.code, `登录 ${username}`).toBe(200)
  return body.data.token as string
}

async function getBalance(): Promise<number> {
  const res = await api.get(`${API_URL}/users/quota`, { headers: { Authorization: `Bearer ${userToken}` } })
  const body = await res.json()
  return Number(body.data.balance)
}

async function openInvoice(data: Record<string, unknown>) {
  const res = await api.post(`${API_URL}/open/v1/invoices`, {
    headers: { 'X-API-KEY': apiKey, 'Idempotency-Key': idem('open') },
    data: { companyName: `${COMPANY_PREFIX}_API`, amount: 100, invoiceType: '技术服务费', ...data }
  })
  return res.json()
}

async function loginUi(page: Page, user: { username: string; password: string }) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(user.username)
  await page.getByLabel('密码').fill(user.password)
  await page.getByRole('button', { name: '登录系统' }).click()
  await expect(page).not.toHaveURL(/\/login/)
}

const invoiceBalanceCard = (page: Page) => page.locator('.balance-card', { hasText: '开票钱包余额' })

const yuan = (value: number) => `¥${value.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`

test.beforeAll(async () => {
  api = await playwrightRequest.newContext()
  userToken = await login(TEST_USER.username, TEST_USER.password)
  const keyRes = await api.get(`${API_URL}/users/api-key`, { headers: { Authorization: `Bearer ${userToken}` } })
  apiKey = (await keyRes.json()).data.apiKey
  expect(apiKey, '测试用户需已开通 API Key').toBeTruthy()
  startBalance = await getBalance()
})

test.afterAll(async () => {
  // 取消本次创建、仍待开票的发票（按开票时实际扣除金额退还）
  for (const id of createdInvoiceIds) {
    await api.post(`${API_URL}/open/v1/invoices/${id}/cancel`, { headers: { 'X-API-KEY': apiKey } })
  }
  // 冲回本次充值，让本地测试账户余额恢复到测试前
  if (rechargeApproved && adminToken) {
    await api.put(`${API_URL}/users/admin/${userId}/quota/adjust`, {
      headers: { Authorization: `Bearer ${adminToken}`, 'Idempotency-Key': idem('revert') },
      data: { amount: -RECHARGE_FEE, remark: `E2E 测试结束冲回充值 (${RUN_ID})` }
    })
  }
  const endBalance = await getBalance()
  console.log(`[E2E] 余额：测试前 ¥${startBalance.toFixed(2)}，清理后 ¥${endBalance.toFixed(2)}`)
  await api.dispose()
})

// ─── 1. 余额检查 ────────────────────────────────────────────────────────────
test('1. 余额检查：页面与 OpenAPI 显示同一人民币余额', async ({ page }) => {
  const openRes = await api.get(`${API_URL}/open/v1/quota`, { headers: { 'X-API-KEY': apiKey } })
  const openQuota = (await openRes.json()).data
  expect(Number(openQuota.balance)).toBe(startBalance)

  await loginUi(page, TEST_USER)
  await page.goto('/user/quota')
  await expect(invoiceBalanceCard(page).locator('.quota-stat')).toHaveText(yuan(startBalance))
  await expect(page.getByText('我的余额').first()).toBeVisible()
})

// ─── 2. 充值 1:1 ────────────────────────────────────────────────────────────
test('2. 充值：1:1 到账，管理员审核通过后余额增加同等金额', async ({ page }) => {
  await loginUi(page, TEST_USER)
  await page.goto('/user/quota')
  await invoiceBalanceCard(page).locator('.balance-recharge-btn').click()

  const dialog = page.locator('.recharge-dialog')
  await expect(dialog).toBeVisible()
  const feeInput = dialog.locator('.el-input-number input')
  await feeInput.click({ clickCount: 3 })
  await feeInput.fill(String(RECHARGE_FEE))
  await feeInput.blur()
  await expect(dialog.locator('.quota-conversion')).toContainText('1 : 1')
  await expect(dialog.locator('.conversion-result strong')).toHaveText(yuan(RECHARGE_FEE))

  await dialog.locator('.screenshot-uploader input[type="file"]').setInputFiles(FIXTURE_PNG)
  await expect(dialog.locator('.proof-preview-card')).toBeVisible()
  await dialog.getByRole('button', { name: '确认提交' }).click()
  await expect(page.locator('.el-message--success')).toBeVisible()

  // 管理员审核通过（需要 E2E_ADMIN_PASSWORD）
  adminToken = await login(ADMIN_USER.username, ADMIN_USER.password)
  const pendingRes = await api.get(`${API_URL}/recharge-requests/admin/pending`, { headers: { Authorization: `Bearer ${adminToken}` } })
  const pending = ((await pendingRes.json()).data as Array<Record<string, unknown>>)
    .filter(r => r.username === TEST_USER.username && Number(r.feeAmount) === RECHARGE_FEE)
    .sort((a, b) => Number(b.id) - Number(a.id))[0]
  expect(pending, '应存在刚提交的充值申请').toBeTruthy()
  expect(Number(pending.amount), '到账金额 = 充值金额（1:1）').toBe(RECHARGE_FEE)
  userId = Number(pending.userId)

  const reviewRes = await api.put(`${API_URL}/recharge-requests/admin/${pending.id}/review`, {
    headers: { Authorization: `Bearer ${adminToken}` },
    data: { status: 'APPROVED', adminRemark: `E2E 1:1 充值验证 (${RUN_ID})` }
  })
  expect((await reviewRes.json()).code).toBe(200)
  rechargeApproved = true

  expect(await getBalance()).toBe(money(startBalance + RECHARGE_FEE))
  await page.reload()
  await expect(invoiceBalanceCard(page).locator('.quota-stat')).toHaveText(yuan(startBalance + RECHARGE_FEE))
})

// ─── 3. 手动申请开票 ─────────────────────────────────────────────────────────
test('3. 手动申请开票：下拉标注扣除费率、显示公式，提交后按 金额 × (税率 + 加点) 扣费', async ({ page }) => {
  const before = await getBalance()
  const companyName = `${COMPANY_PREFIX}_手动`

  await loginUi(page, TEST_USER)
  await page.goto('/user')
  await page.getByRole('button', { name: '提交申请' }).first().click()
  const dialog = page.locator('.submit-invoice-dialog')
  await expect(dialog).toBeVisible()

  await dialog.getByPlaceholder('请输入公司名称').fill(companyName)
  const amountInput = dialog.locator('.amount-input input')
  await amountInput.click({ clickCount: 3 })
  await amountInput.fill('100')
  await amountInput.blur()

  const hint = dialog.locator('[data-testid="deduct-hint"]')
  // 默认：普通公司 · 普票 · 免税 → 3%
  await expect(hint).toContainText('预计扣除金额：¥3.00')
  await expect(hint).toContainText('扣除费率 = 免税 + 3%')

  // 普通公司普票下拉：每项标注扣除费率
  const taxSelect = dialog.locator('[data-testid="tax-rate-select"]')
  await taxSelect.click()
  const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
  await expect(options).toHaveText([
    '免税（扣 3%）', '6%（扣 9%）', '7%（扣 10%）', '8%（扣 11%）', '9%（扣 12%）',
    '10%（扣 13%）', '11%（扣 14%）', '12%（扣 15%）', '13%（扣 16%）'
  ])
  await options.filter({ hasText: '6%（扣 9%）' }).click()
  await expect(hint).toContainText('预计扣除金额：¥9.00')
  await expect(hint).toContainText('开票金额 ¥100.00')
  await expect(hint).toContainText('扣除费率 9%')
  await expect(hint).toContainText('扣除费率 = 税率 6% + 3%')

  // 切到专票：免税不可选，6% 仍可选并改为 +4%
  await dialog.locator('.el-radio', { hasText: '专票' }).click()
  await expect(hint).toContainText('预计扣除金额：¥10.00')
  await expect(hint).toContainText('扣除费率 = 税率 6% + 4%')
  await taxSelect.click()
  await expect(options.first()).toHaveText('6%（扣 10%）')
  await expect(options.filter({ hasText: '免税' })).toHaveCount(0)
  await page.keyboard.press('Escape')

  // 切到科技公司专票：仅支持 1%、3%，6% 被清空，需重新选择
  await dialog.locator('.el-radio', { hasText: '科技公司' }).click()
  await expect(hint).toContainText('请选择税率后显示预计扣除金额')
  await taxSelect.click()
  await expect(options).toHaveText(['1%（扣 6%）', '3%（扣 8%）'])
  await page.keyboard.press('Escape')

  // 切回科技公司普票：税率为空，自动回落为免税 → 4%
  await dialog.locator('.el-radio', { hasText: '普票' }).click()
  await expect(hint).toContainText('预计扣除金额：¥4.00')
  await expect(hint).toContainText('扣除费率 = 免税 + 4%')

  // 最终提交：科技公司专票 1% → 100 × 6% = 6.00
  await dialog.locator('.el-radio', { hasText: '专票' }).click()
  await expect(hint).toContainText('请选择税率后显示预计扣除金额')
  await taxSelect.click()
  await options.filter({ hasText: /^1%（扣 6%）$/ }).click()
  await expect(hint).toContainText('预计扣除金额：¥6.00')

  await dialog.getByRole('button', { name: '提交申请' }).click()
  await expect(page.locator('.el-message--success')).toBeVisible()

  const listRes = await api.get(`${API_URL}/invoices/my`, { headers: { Authorization: `Bearer ${userToken}` } })
  const invoice = ((await listRes.json()).data as Array<Record<string, unknown>>).find(i => i.companyName === companyName)
  expect(invoice, '应能查到刚提交的发票').toBeTruthy()
  createdInvoiceIds.push(Number(invoice!.id))
  expect(invoice).toMatchObject({ sellerCompany: 'TECH', invoiceCategory: 'VAT_SPECIAL', taxRate: '1%' })
  expect(Number(invoice!.feeRate)).toBe(0.06)
  expect(Number(invoice!.deductedQuota)).toBe(6)
  expect(await getBalance()).toBe(money(before - 6))

  // 列表「开票金额」下方显示实际扣款
  const deducted = page.locator('tr', { hasText: companyName }).first().locator('[data-testid="deducted-amount"]')
  await expect(deducted).toHaveText('扣: ¥6.00')
  await expect(deducted).not.toHaveClass(/is-refunded/)
})

// ─── 4. API Key 申请开票 ────────────────────────────────────────────────────
test('4. API Key 申请开票：单张、批量、余额不足与取消退款', async () => {
  let balance = await getBalance()

  const cases: Array<{ data: Record<string, unknown>; feeRate: number; deduct: number; label: string }> = [
    { label: '普通公司普票 免税', data: { sellerCompany: 'DEFAULT', invoiceCategory: 'NORMAL' }, feeRate: 0.03, deduct: 3 },
    { label: '普通公司普票 9%', data: { sellerCompany: 'DEFAULT', invoiceCategory: 'NORMAL', taxRate: '9%' }, feeRate: 0.12, deduct: 12 },
    { label: '普通公司专票 13%', data: { sellerCompany: 'DEFAULT', invoiceCategory: 'VAT_SPECIAL', taxRate: '13%' }, feeRate: 0.17, deduct: 17 },
    { label: '科技公司普票 5%', data: { sellerCompany: 'TECH', invoiceCategory: 'NORMAL', taxRate: '0.05' }, feeRate: 0.09, deduct: 9 },
    { label: '科技公司专票 1%', data: { sellerCompany: 'TECH', invoiceCategory: 'VAT_SPECIAL', taxRate: '1' }, feeRate: 0.06, deduct: 6 },
    { label: '科技公司专票 3%，金额 20.50', data: { sellerCompany: 'TECH', invoiceCategory: 'VAT_SPECIAL', taxRate: '3%', amount: 20.5 }, feeRate: 0.08, deduct: 1.64 }
  ]
  for (const c of cases) {
    const body = await openInvoice({ ...c.data, outTradeNo: idem('otn') })
    expect(body.code, c.label).toBe(200)
    createdInvoiceIds.push(Number(body.data.id))
    expect(Number(body.data.feeRate), `${c.label} 扣除费率`).toBe(c.feeRate)
    expect(Number(body.data.deductedQuota), `${c.label} 扣除金额`).toBe(c.deduct)
    balance = money(balance - c.deduct)
    expect(await getBalance(), `${c.label} 后余额`).toBe(balance)
  }

  // 批量：普通专票 6% (100 → 10.00) + 科技普票免税 (100 → 4.00) = 14.00
  const batchRes = await api.post(`${API_URL}/open/v1/invoices/batch`, {
    headers: { 'X-API-KEY': apiKey, 'Idempotency-Key': idem('batch') },
    data: {
      items: [
        { rowNumber: 1, companyName: `${COMPANY_PREFIX}_批量1`, amount: '100.00', invoiceType: '技术服务费', invoiceCategory: 'VAT_SPECIAL', sellerCompany: 'DEFAULT', taxRate: '6%' },
        { rowNumber: 2, companyName: `${COMPANY_PREFIX}_批量2`, amount: '100.00', invoiceType: '技术服务费', invoiceCategory: 'NORMAL', sellerCompany: 'TECH' }
      ]
    }
  })
  const batch = await batchRes.json()
  expect(batch.code).toBe(200)
  const batchIds = (batch.data.items as Array<{ invoiceId: number }>).map(i => i.invoiceId)
  createdInvoiceIds.push(...batchIds)
  const batchDetails = await Promise.all(batchIds.map(async id =>
    (await (await api.get(`${API_URL}/open/v1/invoices/${id}`, { headers: { 'X-API-KEY': apiKey } })).json()).data))
  expect(batchDetails.map(d => Number(d.deductedQuota))).toEqual([10, 4])
  balance = money(balance - 14)
  expect(await getBalance(), '批量后余额').toBe(balance)

  // 余额不足：整笔拒绝，余额不变
  const tooMuch = await openInvoice({ sellerCompany: 'TECH', invoiceCategory: 'VAT_SPECIAL', taxRate: '3%', amount: 99999999, outTradeNo: idem('big') })
  expect(tooMuch.code).toBe(40002)
  expect(tooMuch.message).toContain('余额不足')
  expect(await getBalance()).toBe(balance)

  // 取消：按开票时实际扣除金额原样退还（科技专票 3% 的 1.64）
  const cancelId = createdInvoiceIds[createdInvoiceIds.length - 3]
  const cancelRes = await api.post(`${API_URL}/open/v1/invoices/${cancelId}/cancel`, { headers: { 'X-API-KEY': apiKey } })
  expect((await cancelRes.json()).code).toBe(200)
  expect(await getBalance(), '取消后退还 1.64').toBe(money(balance + 1.64))

  // 余额流水备注写明扣费公式
  const txRes = await api.get(`${API_URL}/users/quota/transactions`, { headers: { Authorization: `Bearer ${userToken}` } })
  const remarks = ((await txRes.json()).data as Array<{ remark?: string }>).map(t => t.remark || '')
  expect(remarks.some(r => r.includes('科技公司专票，税率 1% + 5% = 扣除费率 6%'))).toBe(true)
  expect(remarks.some(r => r.includes('普通公司普票，税率 9% + 3% = 扣除费率 12%'))).toBe(true)
})
