// @vitest-environment happy-dom

import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus, { ElMessage } from 'element-plus'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import UserDocument from './UserDocument.vue'
import { sealDocumentApi, type SealDocument } from '@/api/sealDocument'

vi.mock('@/api/sealDocument', () => ({
  sealDocumentApi: {
    getMySealQuota: vi.fn(),
    getMyDocuments: vi.fn(),
    uploadDocument: vi.fn(),
    cancelDocument: vi.fn(),
    downloadSourceFile: vi.fn(),
    downloadSealedFile: vi.fn(),
    previewSealedFile: vi.fn()
  }
}))

vi.mock('@/api/rechargeRequest', () => ({
  rechargeRequestApi: {
    createRequest: vi.fn(),
    uploadScreenshot: vi.fn()
  }
}))

const CULTURE = '成都毗朵文化传播有限公司'
const TECH = '成都宇联山海科技有限公司'
const mockedApi = vi.mocked(sealDocumentApi)
let wrapper: VueWrapper | null = null

const techDoc: SealDocument = {
  id: 9,
  userId: 2,
  sourceFileName: 'contract.pdf',
  sourceFileSize: 1024,
  sealCompany: TECH,
  sealAmount: 5000,
  feeAmount: 100,
  status: 'PENDING',
  isProcessed: false,
  createdAt: '2026-12-03T10:00:00',
  updatedAt: '2026-12-03T10:00:00'
}

const legacyDoc: SealDocument = {
  ...techDoc,
  id: 8,
  sourceFileName: 'old.pdf',
  sealCompany: null,
  sealAmount: null,
  feeAmount: 10
}

async function mountPage() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/user/documents', component: UserDocument }]
  })
  await router.push('/user/documents')
  await router.isReady()
  wrapper = mount(UserDocument, {
    attachTo: document.body,
    global: {
      plugins: [createPinia(), router, ElementPlus],
      stubs: { AppHeader: { template: '<header>证明文件盖章管理</header>' } }
    }
  })
  await flushPromises()
  return wrapper
}

async function fillAmount(page: VueWrapper, value: string) {
  const input = page.find('[data-testid="seal-amount-input"] input')
  await input.setValue(value)
  await input.trigger('change')
  await flushPromises()
}

async function chooseCompany(page: VueWrapper, name: string) {
  const option = page.findAll('[data-testid="seal-company-select"] .el-radio').find(el => el.text().includes(name))
  expect(option, name).toBeTruthy()
  await option!.find('input').setValue(true)
  await flushPromises()
}

function selectFile(page: VueWrapper) {
  const upload = page.findComponent({ name: 'ElUpload' })
  const onChange = upload.props('onChange') as (file: { raw: File }) => Promise<void>
  return onChange({ raw: new File(['%PDF'], 'contract.pdf', { type: 'application/pdf' }) })
}

describe('UserDocument 盖章公司', () => {
  beforeEach(() => {
    mockedApi.getMySealQuota.mockResolvedValue({
      id: 1, userId: 2, balance: 500, totalRecharged: 500, totalDeducted: 0, availableCount: 50, updatedAt: ''
    })
    mockedApi.getMyDocuments.mockResolvedValue([techDoc, legacyDoc])
    mockedApi.uploadDocument.mockResolvedValue(techDoc)
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => undefined as never)
    vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
  })

  afterEach(() => {
    wrapper?.unmount()
    wrapper = null
    document.body.innerHTML = ''
    vi.clearAllMocks()
  })

  it('offers the two companies with their fee rules and nothing pre-selected', async () => {
    const page = await mountPage()
    const options = page.findAll('[data-testid="seal-company-select"] .el-radio')
    expect(options).toHaveLength(2)
    expect(options[0].text()).toContain(CULTURE)
    expect(options[0].text()).toContain('起步 ¥10，文件金额 ¥1,000 以上按 1%')
    expect(options[1].text()).toContain(TECH)
    expect(options[1].text()).toContain('起步 ¥20，文件金额 ¥1,000 以上按 2%')
    expect(page.findAll('[data-testid="seal-company-select"] input:checked')).toHaveLength(0)
    expect(page.find('[data-testid="seal-fee-hint"]').text()).toContain('请先选择盖章公司')
  })

  it('previews the fee using the selected company', async () => {
    const page = await mountPage()
    const hint = () => page.find('[data-testid="seal-fee-hint"]').text()

    await chooseCompany(page, CULTURE)
    expect(hint()).toContain('不足 ¥1,000 按起步价 ¥10')
    await fillAmount(page, '800')
    expect(hint()).toContain('预计服务费：¥10.00')

    await chooseCompany(page, TECH)
    expect(hint()).toContain('预计服务费：¥20.00')
    expect(hint()).toContain('文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥20.00')

    await fillAmount(page, '5000')
    expect(hint()).toContain('预计服务费：¥100.00')
    expect(hint()).toContain('文件金额 ¥5,000.00 × 2% = ¥100.00')
  })

  it('blocks upload until a company is chosen, then sends the company name', async () => {
    const page = await mountPage()
    await fillAmount(page, '5000')

    await selectFile(page)
    expect(ElMessage.warning).toHaveBeenCalledWith('请先选择盖章公司')
    expect(mockedApi.uploadDocument).not.toHaveBeenCalled()

    await chooseCompany(page, TECH)
    await selectFile(page)
    await flushPromises()
    expect(mockedApi.uploadDocument).toHaveBeenCalledWith(expect.any(File), 5000, TECH)
    expect(ElMessage.success).toHaveBeenCalledWith(expect.stringContaining('扣除服务费 ¥100.00'))
  })

  it('shows the company column, with a placeholder for legacy records', async () => {
    const page = await mountPage()
    const rows = page.findAll('.document-table .el-table__body tr')
    expect(rows[0].text()).toContain(TECH)
    expect(rows[1].text()).toContain('未指定')
  })
})
