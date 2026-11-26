import { test, expect, request as playwrightRequest, type APIRequestContext, type Page } from '@playwright/test'
import crypto from 'crypto'
import fs from 'fs'
import path from 'path'
import { fileURLToPath } from 'url'

/**
 * 接口文档发布 E2E：
 * 1. 管理员在「接口文档」页上传仓库里的 OPENAPI.md（填写版本号与更新说明），成为当前版本
 * 2. 普通用户在「我的余额 → OpenAPI 开发者密钥」看到当前版本、在线查看渲染后的文档、查看更新记录
 * 3. 下游程序凭 API Key 拉取：/version 返回版本信息；/openapi.md 返回原文、ETag，If-None-Match 命中 304
 * 为避免测试公告弹窗干扰其他用例，本用例上传时不勾选「同时发布公告」（公告逻辑由后端单元测试覆盖）。
 */

const API_URL = process.env.PLAYWRIGHT_API_URL || 'http://localhost:9090/api'
const ADMIN_USER = { username: process.env.E2E_ADMIN_USERNAME || 'admin', password: process.env.E2E_ADMIN_PASSWORD || 'admin123' }
const TEST_USER = { username: 'user', password: 'user123' }
const OPENAPI_MD = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../OPENAPI.md')
const RUN_ID = Date.now().toString(36)
const VERSION = `e2e-${RUN_ID}`
const SUMMARY = `E2E 发布测试 ${RUN_ID}：盖章上传新增 sealAmount；新增接口文档拉取接口`

test.describe.configure({ mode: 'serial' })

let api: APIRequestContext
let apiKey = ''
let adminToken = ''
let previousCurrentId: number | null = null

async function login(username: string, password: string) {
  const res = await api.post(`${API_URL}/auth/login`, { data: { username, password } })
  const body = await res.json()
  expect(body.code, `登录 ${username}`).toBe(200)
  return body.data.token as string
}

async function loginUi(page: Page, user: { username: string; password: string }) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(user.username)
  await page.getByLabel('密码').fill(user.password)
  await page.getByRole('button', { name: '登录系统' }).click()
  await expect(page).not.toHaveURL(/\/login/)
}

test.beforeAll(async () => {
  api = await playwrightRequest.newContext()
  const userToken = await login(TEST_USER.username, TEST_USER.password)
  adminToken = await login(ADMIN_USER.username, ADMIN_USER.password)
  apiKey = (await (await api.get(`${API_URL}/users/api-key`, { headers: { Authorization: `Bearer ${userToken}` } })).json()).data.apiKey
  const versions = (await (await api.get(`${API_URL}/api-docs/versions`, { headers: { Authorization: `Bearer ${adminToken}` } })).json()).data as Array<{ id: number; current: boolean }>
  previousCurrentId = versions.find(v => v.current)?.id ?? null
})

test.afterAll(async () => {
  // 测试前已有当前版本时恢复它，避免把测试版本留作对外发布版本
  if (previousCurrentId !== null) {
    await api.put(`${API_URL}/api-docs/admin/versions/${previousCurrentId}/current`, { headers: { Authorization: `Bearer ${adminToken}` } })
  }
  await api.dispose()
})

test('1. 管理员上传 OPENAPI.md 并发布为当前版本', async ({ page }) => {
  await loginUi(page, ADMIN_USER)
  await page.goto('/admin/api-docs')
  await expect(page.getByRole('link', { name: '接口文档' })).toBeVisible()

  await page.locator('[data-testid="api-doc-file"] input[type="file"]').setInputFiles(OPENAPI_MD)
  await expect(page.locator('[data-testid="api-doc-file-name"]')).toContainText('OPENAPI.md')
  await page.locator('[data-testid="api-doc-version"]').fill(VERSION)
  await page.locator('[data-testid="api-doc-summary"]').fill(SUMMARY)
  await page.locator('[data-testid="api-doc-announce"]').click() // 取消「同时发布公告」
  await page.locator('[data-testid="api-doc-submit"]').click()
  await expect(page.locator('.el-message--success')).toContainText(`已发布 ${VERSION}`)

  const row = page.locator('[data-testid="api-doc-versions"] tr', { hasText: VERSION })
  await expect(row).toContainText('当前版本')

  // 版本号重复：拒绝
  const dup = await api.post(`${API_URL}/api-docs/admin/upload`, {
    headers: { Authorization: `Bearer ${adminToken}` },
    multipart: {
      file: { name: 'OPENAPI.md', mimeType: 'text/markdown', buffer: Buffer.from('# dup') },
      version: VERSION, summary: '重复版本', publishAnnouncement: 'false'
    }
  })
  expect((await dup.json()).code).toBe(40903)
})

test('2. 用户在「我的余额 → OpenAPI 开发者密钥」查看当前版本与更新记录', async ({ page }) => {
  await loginUi(page, TEST_USER)
  await page.goto('/user/quota')
  await page.locator('.tab-btn', { hasText: 'OpenAPI 开发者密钥' }).click()

  const panel = page.locator('[data-testid="api-doc-panel"]')
  await expect(panel.locator('[data-testid="api-doc-current-version"]')).toHaveText(`当前版本 ${VERSION}`)
  await expect(panel.locator('[data-testid="api-doc-current-summary"]')).toHaveText(SUMMARY)
  await expect(panel).toContainText('/api/open/v1/docs/version')

  await panel.getByRole('button', { name: '在线查看' }).click()
  const content = page.locator('[data-testid="api-doc-content"]')
  await expect(content.locator('h2', { hasText: 'API 接口详细说明' })).toBeVisible()
  await expect(content).toContainText('sealAmount')
  // 目录锚点在弹窗内跳转到对应章节
  await content.locator('a', { hasText: '5.4 接口文档获取' }).first().click()
  await expect(content.locator('h3', { hasText: '5.4 接口文档获取' })).toBeInViewport()
  expect(page.context().pages()).toHaveLength(1)
  await page.keyboard.press('Escape')

  await panel.getByRole('button', { name: '更新记录' }).click()
  await expect(page.locator('[data-testid="api-doc-history"] tr', { hasText: VERSION })).toContainText('当前')
})

test('3. 下游程序凭 API Key 拉取文档：版本信息、全文、ETag 与 304', async () => {
  const fileText = fs.readFileSync(OPENAPI_MD, 'utf8').replace(/^﻿/, '')
  const sha = crypto.createHash('sha256').update(fileText, 'utf8').digest('hex')

  const versionBody = await (await api.get(`${API_URL}/open/v1/docs/version`, { headers: { 'X-API-KEY': apiKey } })).json()
  expect(versionBody.code).toBe(200)
  expect(versionBody.data).toMatchObject({ version: VERSION, summary: SUMMARY, contentSha256: sha, downloadPath: '/api/open/v1/docs/openapi.md' })

  const full = await api.get(`${API_URL}/open/v1/docs/openapi.md`, { headers: { 'X-API-KEY': apiKey } })
  expect(full.status()).toBe(200)
  expect(full.headers()['content-type']).toContain('text/markdown')
  expect(full.headers()['x-doc-version']).toBe(VERSION)
  expect(full.headers()['etag']).toBe(`"${sha}"`)
  expect(await full.text()).toBe(fileText)

  const notModified = await api.get(`${API_URL}/open/v1/docs/openapi.md`, {
    headers: { 'X-API-KEY': apiKey, 'If-None-Match': `"${sha}"` }
  })
  expect(notModified.status()).toBe(304)

  // 没有 API Key：拒绝
  const noKey = await api.get(`${API_URL}/open/v1/docs/version`)
  expect(noKey.status()).toBe(401)
})
