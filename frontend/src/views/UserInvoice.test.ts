// @vitest-environment happy-dom

import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus, { ElMessage, ElMessageBox } from 'element-plus'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import UserInvoice from './UserInvoice.vue'
import { invoiceApi, type Invoice } from '@/api/invoice'
import { quotaApi } from '@/api/quota'
import { useUserStore } from '@/stores/user'
import { ApiRequestError } from '@/utils/request'

vi.mock('@/api/invoice', () => ({
  invoiceApi: {
    getMyInvoices: vi.fn(),
    createInvoice: vi.fn(),
    createInvoicesBatch: vi.fn(),
    previewInvoice: vi.fn(),
    downloadInvoice: vi.fn(),
    parseInvoiceText: vi.fn(),
    verifyInvoiceText: vi.fn(),
    updateProcessed: vi.fn(),
    batchUpdateProcessed: vi.fn(),
    cancelInvoice: vi.fn(),
    applyRedFlush: vi.fn(),
    confirmRedFlush: vi.fn(),
    rejectRedFlush: vi.fn(),
    getPendingRedFlushCount: vi.fn()
  }
}))

vi.mock('@/api/quota', () => ({
  quotaApi: {
    getMyQuota: vi.fn()
  }
}))

vi.mock('@/stores/user', () => ({
  useUserStore: vi.fn()
}))

const mockedQuotaApi = vi.mocked(quotaApi)
const mockedUseUserStore = vi.mocked(useUserStore)

const mockedApi = vi.mocked(invoiceApi)
let wrapper: VueWrapper | null = null

const completedInvoice: Invoice = {
  id: 1,
  companyName: '测试公司',
  taxNumber: '91410100MAE5H38A0F',
  amount: 300.01,
  invoiceType: '技术服务费',
  remark: '',
  status: 'COMPLETED',
  userId: 2,
  createdAt: '2026-08-19T21:52:00',
  updatedAt: '2026-08-19T21:53:00',
  downloadable: true,
  fileExists: true,
  fileName: 'invoice.png'
}

/** 开票类目输入框（el-autocomplete：可选常用类目，也可手动输入） */
function findInvoiceTypeInput(page: ReturnType<typeof mount>) {
  return page.findAllComponents({ name: 'ElAutocomplete' })
    .find(c => c.find('[data-testid="invoice-type-select"]').exists())
}

async function mountPage() {
  wrapper = mount(UserInvoice, {
    attachTo: document.body,
    global: {
      plugins: [ElementPlus, createPinia()],
      stubs: {
        AppHeader: { template: '<header>我的发票</header>' },
        AnimatedContent: { template: '<section><slot /></section>' },
        SpotlightCard: { template: '<div><slot /></div>' },
        CountUp: { props: ['value', 'decimals', 'prefix'], template: '<span>{{ prefix }}{{ value }}</span>' },
        InvoiceBatchImportDialog: { template: '<div />' }
      }
    }
  })
  await flushPromises()
  return wrapper
}

async function selectTaxRate(page: VueWrapper, taxRate: string) {
  const taxRateSelect = page.findAllComponents({ name: 'ElSelect' }).find(c =>
    c.attributes('data-testid') === 'tax-rate-select' || c.find('[data-testid="tax-rate-select"]').exists())
  expect(taxRateSelect).toBeTruthy()
  await taxRateSelect!.setValue(taxRate)
  await flushPromises()
}

describe('UserInvoice', () => {
  beforeEach(() => {
    mockedUseUserStore.mockReturnValue({
      user: { id: 2, username: 'test_user', role: 'USER' }
    } as never)
    mockedApi.getMyInvoices.mockResolvedValue([])
    mockedApi.createInvoice.mockResolvedValue({} as never)
    mockedApi.createInvoicesBatch.mockResolvedValue({} as never)
    // 默认提供足够的额度，避免提交时被额度检查拦截
    mockedQuotaApi.getMyQuota.mockResolvedValue({
      userId: 1,
      balance: 99999,
      totalRecharged: 99999,
      totalDeducted: 0
    })
    vi.stubGlobal('crypto', {
      getRandomValues: (values: Uint32Array) => {
        values.set([11, 22, 33, 44])
        return values
      }
    })
    vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
  })

  afterEach(() => {
    wrapper?.unmount()
    wrapper = null
    document.body.innerHTML = ''
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    vi.clearAllMocks()
  })

  it('submits successfully when randomUUID is unavailable', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    expect(openSubmitBtn).toBeDefined()
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')

    await inputs[0].setValue(' 测试公司 ')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('300.01')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    expect(submit).toBeDefined()
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      {
        companyName: '测试公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 300.01,
        invoiceType: '技术服务费',
        invoiceCategory: 'NORMAL',
        sellerCompany: 'DEFAULT',
        taxRate: 'EXEMPT',
        remark: undefined
      },
      expect.stringMatching(/^invoice-[a-z0-9]+-[a-z0-9]+$/)
    )
    expect(ElMessage.success).toHaveBeenCalledWith('提交成功')
    expect(mockedApi.getMyInvoices).toHaveBeenCalledTimes(2)
  })

  it('submits a new invoice successfully without tax number', async () => {
    mockedApi.getMyInvoices.mockResolvedValue([completedInvoice])
    mockedApi.createInvoice.mockResolvedValue(completedInvoice)

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    expect(openSubmitBtn).toBeDefined()
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('个人抬头')
    await inputs[1].setValue('')
    await inputs[6].setValue('100.00')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      {
        companyName: '个人抬头',
        taxNumber: undefined,
        amount: 100,
        invoiceType: '技术服务费',
        invoiceCategory: 'NORMAL',
        sellerCompany: 'DEFAULT',
        taxRate: 'EXEMPT',
        remark: undefined
      },
      expect.stringMatching(/^invoice-[a-z0-9]+-[a-z0-9]+$/)
    )
    expect(ElMessage.success).toHaveBeenCalledWith('提交成功')
  })

  it('filters invoices by status and upload time date range', async () => {
    const pendingInvoice: Invoice = {
      id: 2,
      companyName: '待开票公司',
      taxNumber: '91410100MAE5H38A0F',
      amount: 150.00,
      invoiceType: '技术服务费',
      remark: '',
      status: 'PENDING',
      userId: 2,
      createdAt: '2026-08-24T10:00:00',
      updatedAt: '2026-08-24T10:00:00',
      downloadable: false,
      fileExists: false,
      fileName: ''
    }
    const olderCompletedInvoice: Invoice = {
      ...completedInvoice,
      id: 3,
      companyName: '较早公司',
      createdAt: '2026-07-01T10:00:00'
    }

    mockedApi.getMyInvoices.mockResolvedValue([completedInvoice, pendingInvoice, olderCompletedInvoice])

    const page = await mountPage()
    expect(page.find('.result-count').text()).toContain('3 条记录')

    // 筛选状态为 PENDING (待开票)
    const statusComponent = page.findComponent({ name: 'ElSelect' })
    await statusComponent.setValue('PENDING')
    await flushPromises()

    expect(page.find('.result-count').text()).toContain('1 条记录')
    expect(page.text()).toContain('待开票公司')
    expect(page.text()).not.toContain('较早公司')

    // 重置状态筛选，按时间段筛选
    await statusComponent.setValue('ALL')
    await flushPromises()
    expect(page.find('.result-count').text()).toContain('3 条记录')

    // 设置日期范围 2026-08-15 至 2026-08-25
    const datePickerComponent = page.findComponent({ name: 'ElDatePicker' })
    await datePickerComponent.setValue(['2026-08-15', '2026-08-25'])
    await flushPromises()

    expect(page.find('.result-count').text()).toContain('2 条记录')
    expect(page.text()).not.toContain('较早公司')
  })

  it('filters invoices by keyword search and search button', async () => {
    const invoiceA: Invoice = {
      id: 101,
      companyName: '阿里巴巴云计算有限公司',
      taxNumber: '913301007432123456',
      amount: 1000.00,
      invoiceType: '云服务费',
      remark: '8月份账单',
      status: 'COMPLETED',
      userId: 2,
      createdAt: '2026-08-20T10:00:00',
      updatedAt: '2026-08-20T10:00:00',
      downloadable: true,
      fileExists: true,
      fileName: 'ali.png'
    }
    const invoiceB: Invoice = {
      id: 102,
      companyName: '腾讯云计算有限责任公司',
      taxNumber: '91440300123456789X',
      amount: 2000.00,
      invoiceType: '技术服务费',
      remark: '服务器代付',
      status: 'PENDING',
      userId: 2,
      createdAt: '2026-08-22T10:00:00',
      updatedAt: '2026-08-22T10:00:00',
      downloadable: false,
      fileExists: false,
      fileName: ''
    }

    mockedApi.getMyInvoices.mockResolvedValue([invoiceA, invoiceB])

    const page = await mountPage()
    expect(page.find('.result-count').text()).toContain('2 条记录')

    // 1. 按公司名称搜索
    const searchInput = page.find('.search-input input')
    expect(searchInput.exists()).toBe(true)
    await searchInput.setValue('阿里')
    await flushPromises()

    expect(page.find('.result-count').text()).toContain('1 条记录')
    expect(page.text()).toContain('阿里巴巴云计算有限公司')
    expect(page.text()).not.toContain('腾讯云计算有限责任公司')

    // 2. 按税号搜索
    await searchInput.setValue('123456789X')
    await flushPromises()
    expect(page.find('.result-count').text()).toContain('1 条记录')
    expect(page.text()).toContain('腾讯云计算有限责任公司')
    expect(page.text()).not.toContain('阿里巴巴云计算有限公司')

    // 3. 按备注搜索
    await searchInput.setValue('8月份账单')
    await flushPromises()
    expect(page.find('.result-count').text()).toContain('1 条记录')
    expect(page.text()).toContain('阿里巴巴云计算有限公司')

    // 4. 按开票编号搜索 (如 #0102 或 102)
    await searchInput.setValue('#0102')
    await flushPromises()
    expect(page.find('.result-count').text()).toContain('1 条记录')
    expect(page.text()).toContain('腾讯云计算有限责任公司')

    // 5. 测试点击搜索按钮及回车键
    const searchButton = page.findAll('button').find(btn => btn.text().includes('搜索'))
    expect(searchButton?.exists()).toBe(true)
    await searchButton?.trigger('click')
    await flushPromises()
    expect(page.find('.result-count').text()).toContain('1 条记录')

    // 6. 清空搜索关键字
    await searchInput.setValue('')
    await flushPromises()
    expect(page.find('.result-count').text()).toContain('2 条记录')
  })

  it('renders aligned record actions for desktop and mobile layouts', async () => {
    mockedApi.getMyInvoices.mockResolvedValue([completedInvoice])

    const page = await mountPage()

    expect(page.find('.result-count').text()).toContain('1 条记录')
    expect(page.find('.invoice-id').text()).toBe('#0001')
    expect(page.findAll('.record-actions .record-action-button')).toHaveLength(4)
    expect(page.findAll('.mobile-record-actions button')).toHaveLength(4)
    expect(page.find('.mobile-records').text()).toContain('¥300.01')
  })

  it('extracts, verifies, confirms and submits when using AI smart parse', async () => {
    mockedApi.parseInvoiceText.mockResolvedValue({
      companyName: '某某智能科技有限公司',
      taxNumber: '91110108MA01TEST99',
      amount: 888.5,
      invoiceType: null,
      confidence: 'HIGH',
      hint: null
    })
    mockedApi.verifyInvoiceText.mockResolvedValue({
      companyName: '某某智能科技有限公司（核查）',
      taxNumber: '91110108MA01TEST99',
      amount: 888.5,
      invoiceType: null,
      confidence: 'HIGH',
      hint: null
    })

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    // 点击展开 AI 识别
    const aiToggleBtn = page.find('.ai-parse-header')
    expect(aiToggleBtn.exists()).toBe(true)
    await aiToggleBtn.trigger('click')
    await flushPromises()

    // 输入原始发票文本
    const aiTextarea = page.find('.ai-parse-body textarea')
    expect(aiTextarea.exists()).toBe(true)
    await aiTextarea.setValue('请开具发票，抬头：某某智能科技有限公司，税号：91110108MA01TEST99，金额：888.5元')

    // 点击识别按钮
    vi.useFakeTimers()
    const aiParseBtn = page.findAll('.ai-parse-actions button').find(b => b.text().includes('识别'))
    expect(aiParseBtn).toBeDefined()
    await aiParseBtn!.trigger('click')

    // 阶段 1：推进 2000ms 动画，刷新 Promise 启动阶段 2
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()

    // 阶段 2：推进 2000ms 动画，刷新 Promise 启动完成阶段
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()

    // 完成阶段 100% 动画：推进 1000ms 动画
    await vi.advanceTimersByTimeAsync(1000)
    await flushPromises()

    // 完成阶段 200ms 延迟：推进 500ms 触发 setTimeout 延迟并弹出确认弹窗
    await vi.advanceTimersByTimeAsync(500)
    await flushPromises()

    vi.useRealTimers()
    await flushPromises()

    // 验证确认弹窗已出现
    expect(document.body.innerHTML).toContain('AI 识别结果')

    // 点击「填入表单」按钮回填表单
    const buttons = Array.from(document.querySelectorAll<HTMLButtonElement>('button'))
    const fillBtn = buttons.find(b => b.textContent?.includes('填入表单'))
    expect(fillBtn).toBeDefined()
    fillBtn!.click()
    await flushPromises()

    // 点击表单的「提交申请」按钮提交发票
    const submitBtn = Array.from(document.querySelectorAll<HTMLButtonElement>('.submit-invoice-dialog .dialog-footer button'))
      .find(b => b.textContent?.includes('提交申请'))
    expect(submitBtn).toBeDefined()
    submitBtn!.click()
    await flushPromises()

    // 验证发票申请提交成功
    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某智能科技有限公司（核查）',
        taxNumber: '91110108MA01TEST99',
        amount: 888.5
      }),
      expect.any(String)
    )
    expect(ElMessage.success).toHaveBeenCalledWith('提交成功')
  })

  it('fills AI-recognized invoiceType into form when AI returns a non-default type', async () => {
    // AI 识别出文本中包含「AI订阅服务费」
    mockedApi.parseInvoiceText.mockResolvedValue({
      companyName: '某某AI科技有限公司',
      taxNumber: '91110108MA01TEST99',
      amount: 500.0,
      invoiceType: 'AI订阅服务费',
      confidence: 'HIGH',
      hint: null
    })
    mockedApi.verifyInvoiceText.mockResolvedValue({
      companyName: '某某AI科技有限公司',
      taxNumber: '91110108MA01TEST99',
      amount: 500.0,
      invoiceType: 'AI订阅服务费',
      confidence: 'HIGH',
      hint: null
    })

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const aiToggleBtn = page.find('.ai-parse-header')
    await aiToggleBtn.trigger('click')
    await flushPromises()

    const aiTextarea = page.find('.ai-parse-body textarea')
    await aiTextarea.setValue('AI订阅服务费 某某AI科技有限公司 税号：91110108MA01TEST99 金额：500元')

    vi.useFakeTimers()
    const aiParseBtn = page.findAll('.ai-parse-actions button').find(b => b.text().includes('识别'))
    await aiParseBtn!.trigger('click')

    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(1000)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(500)
    await flushPromises()

    vi.useRealTimers()
    await flushPromises()

    // 验证确认弹窗显示了正确的 AI 识别类型
    expect(document.body.innerHTML).toContain('AI订阅服务费')

    // 点击「填入表单」
    const fillBtn = Array.from(document.querySelectorAll<HTMLButtonElement>('button'))
      .find(b => b.textContent?.includes('填入表单'))
    expect(fillBtn).toBeDefined()
    fillBtn!.click()
    await flushPromises()

    // 验证 verifyInvoiceText 第二阶段调用时携带了第一阶段识别的 invoiceType
    expect(mockedApi.verifyInvoiceText).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({ invoiceType: 'AI订阅服务费' })
    )

    // 提交申请，验证最终提交时使用的是 AI 识别出的 invoiceType
    const submitBtn = Array.from(document.querySelectorAll<HTMLButtonElement>('.submit-invoice-dialog .dialog-footer button'))
      .find(b => b.textContent?.includes('提交申请'))
    submitBtn!.click()
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某AI科技有限公司',
        taxNumber: '91110108MA01TEST99',
        amount: 500.0,
        invoiceType: 'AI订阅服务费'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with AI订阅服务费 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某AI科技有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('500.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('AI订阅服务费')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某AI科技有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 500.00,
        invoiceType: 'AI订阅服务费'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with 计算服务费 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某算力科技有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('1000.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('计算服务费')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某算力科技有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 1000.00,
        invoiceType: '计算服务费'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with 研发和技术服务 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某研发科技有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('2000.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('研发和技术服务')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某研发科技有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 2000.00,
        invoiceType: '研发和技术服务'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with 信息系统服务 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某信息系统有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('1500.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('信息系统服务')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某信息系统有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 1500.00,
        invoiceType: '信息系统服务'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with AI算力 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某算力科技有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('2000.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('AI算力')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某算力科技有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 2000.00,
        invoiceType: 'AI算力'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with 网络技术服务 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某网络科技有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('1800.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('网络技术服务')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某网络科技有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 1800.00,
        invoiceType: '网络技术服务'
      }),
      expect.any(String)
    )
  })

  it('allows submitting with 资料打印服务费 invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某文印服务有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('600.00')

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    await typeInput!.setValue('资料打印服务费')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某文印服务有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 600.00,
        invoiceType: '资料打印服务费'
      }),
      expect.any(String)
    )
  })

  it('defaults invoice type to 技术服务费, shows red tip for custom input, and submits custom invoice type', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const typeInput = findInvoiceTypeInput(page)
    expect(typeInput).toBeTruthy()
    expect(typeInput!.props('modelValue')).toBe('技术服务费')
    expect(page.find('.invoice-type-tip').classes()).not.toContain('invoice-type-tip--warning')

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('某某咨询有限公司')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('900.00')

    await typeInput!.setValue('  咨询服务费  ')
    await flushPromises()

    const tip = page.find('.invoice-type-tip')
    expect(tip.classes()).toContain('invoice-type-tip--warning')
    expect(tip.text()).toContain('非默认类目')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '某某咨询有限公司',
        taxNumber: '91410100MAE5H38A0F',
        amount: 900.00,
        invoiceType: '咨询服务费'
      }),
      expect.any(String)
    )
  })

  it('renders pagination and paginates items when multiple pages exist', async () => {
    const manyInvoices: Invoice[] = Array.from({ length: 25 }, (_, i) => ({
      ...completedInvoice,
      id: i + 1,
      companyName: `测试公司_${i + 1}`
    }))
    mockedApi.getMyInvoices.mockResolvedValue(manyInvoices)

    const page = await mountPage()
    expect(page.find('.result-count').text()).toContain('25 条记录')
    expect(page.find('.pagination-bar').exists()).toBe(true)
    // 默认每页 10 条
    expect(page.text()).toContain('测试公司_1')
    expect(page.text()).toContain('测试公司_10')
    expect(page.text()).not.toContain('测试公司_11')
  }, 30000)

  it('renders warning danger tag for non-default invoiceType and warning text for remark', async () => {
    mockedApi.getMyInvoices.mockResolvedValue([
      {
        ...completedInvoice,
        id: 10,
        companyName: '自定义类目公司',
        invoiceType: 'AI订阅服务费',
        remark: '请加急开具'
      }
    ])

    const page = await mountPage()
    const warningTag = page.find('.warning-type-tag')
    expect(warningTag.exists()).toBe(true)
    expect(warningTag.text()).toContain('AI订阅服务费')

    const remarkWarning = page.find('.remark-warning-text')
    expect(remarkWarning.exists()).toBe(true)
    expect(remarkWarning.text()).toContain('请加急开具')
  })

  it('renders processed indicator when isProcessed is true and not when false', async () => {
    mockedApi.getMyInvoices.mockResolvedValue([
      {
        ...completedInvoice,
        id: 101,
        companyName: '已处理公司',
        isProcessed: true
      },
      {
        ...completedInvoice,
        id: 102,
        companyName: '未处理公司',
        isProcessed: false
      }
    ])

    const page = await mountPage()
    const indicators = page.findAll('.processed-row-indicator-btn.is-done')
    expect(indicators.length).toBe(1)
  })

  it('calls updateProcessed when checkbox is toggled in preview dialog', async () => {
    const invoice = {
      ...completedInvoice,
      id: 201,
      isProcessed: false
    }
    mockedApi.getMyInvoices.mockResolvedValue([invoice])
    mockedApi.previewInvoice.mockResolvedValue({
      data: new Blob(['fake-image'], { type: 'image/png' })
    } as never)
    mockedApi.updateProcessed.mockResolvedValue({
      ...invoice,
      isProcessed: true
    } as never)

    const page = await mountPage()
    const previewBtn = page.findAll('button').find(b => b.text().includes('查看'))
    expect(previewBtn).toBeDefined()
    await previewBtn!.trigger('click')
    await flushPromises()

    const checkbox = page.find('.preview-processed-check input[type="checkbox"]')
    expect(checkbox.exists()).toBe(true)
    await checkbox.setValue(true)
    await flushPromises()

    expect(mockedApi.updateProcessed).toHaveBeenCalledWith(201, true)
  })

  it('renders cancel button for pending invoices and does not render for completed invoices', async () => {
    const pendingInvoice: Invoice = {
      id: 122,
      companyName: '合肥工业大学',
      taxNumber: '12100000400016984P',
      amount: 420.00,
      invoiceType: '技术服务费',
      remark: '',
      status: 'PENDING',
      userId: 2,
      createdAt: '2026-08-28T15:01:00',
      updatedAt: '2026-08-28T15:01:00',
      downloadable: false,
      fileExists: false
    }

    mockedApi.getMyInvoices.mockResolvedValue([
      pendingInvoice,
      completedInvoice
    ])

    const page = await mountPage()
    const cancelButtons = page.findAll('.cancel-action-btn')
    expect(cancelButtons.length).toBe(1)
    expect(cancelButtons[0].text()).toContain('取消申请')

    // 已开票的发票包含下载/查看等按钮，但不包含取消按钮
    const allButtons = page.findAll('button')
    const completedCancelBtn = allButtons.find(b => b.text().includes('取消申请') && b.element.closest('tr')?.textContent?.includes('测试公司'))
    expect(completedCancelBtn).toBeUndefined()
  })

  it('handles cancellation confirmation and successfully calls cancelInvoice', async () => {
    const pendingInvoice: Invoice = {
      id: 122,
      companyName: '合肥工业大学',
      taxNumber: '12100000400016984P',
      amount: 420.00,
      invoiceType: '技术服务费',
      remark: '',
      status: 'PENDING',
      userId: 2,
      createdAt: '2026-08-28T15:01:00',
      updatedAt: '2026-08-28T15:01:00',
      downloadable: false,
      fileExists: false
    }

    mockedApi.getMyInvoices.mockResolvedValue([pendingInvoice])
    mockedApi.cancelInvoice.mockResolvedValue({
      ...pendingInvoice,
      status: 'CANCELLED'
    } as never)

    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)

    const page = await mountPage()
    const cancelBtn = page.find('.cancel-action-btn')
    expect(cancelBtn.exists()).toBe(true)

    await cancelBtn.trigger('click')
    await flushPromises()

    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(mockedApi.cancelInvoice).toHaveBeenCalledWith(122)
    expect(ElMessage.success).toHaveBeenCalledWith('发票申请已取消，金额已退还到账户余额')
  })

  it('does not cancel invoice if user cancels confirmation dialog', async () => {
    const pendingInvoice: Invoice = {
      id: 122,
      companyName: '合肥工业大学',
      taxNumber: '12100000400016984P',
      amount: 420.00,
      invoiceType: '技术服务费',
      remark: '',
      status: 'PENDING',
      userId: 2,
      createdAt: '2026-08-28T15:01:00',
      updatedAt: '2026-08-28T15:01:00',
      downloadable: false,
      fileExists: false
    }

    mockedApi.getMyInvoices.mockResolvedValue([pendingInvoice])
    vi.spyOn(ElMessageBox, 'confirm').mockRejectedValue('cancel')

    const page = await mountPage()
    const cancelBtn = page.find('.cancel-action-btn')
    await cancelBtn.trigger('click')
    await flushPromises()

    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(mockedApi.cancelInvoice).not.toHaveBeenCalled()
  })

  it('displays turnaround time notice in submit dialog footer', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    expect(openSubmitBtn).toBeDefined()
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const submitTip = page.find('.submit-invoice-dialog .submit-dialog-tip')
    expect(submitTip.exists()).toBe(true)
    expect(submitTip.text()).toContain('开发票需要 2 到 3 个工作日')
  })

  it('opens apply red flush dialog and submits red flush application', async () => {
    mockedApi.getMyInvoices.mockResolvedValue([completedInvoice])
    mockedApi.applyRedFlush.mockResolvedValue({
      ...completedInvoice,
      redFlushStatus: 'PENDING',
      redFlushReason: '抬头填写错误需重开'
    } as never)

    const page = await mountPage()
    const dropdown = page.findComponent({ name: 'ElDropdown' })
    if (dropdown.exists()) {
      dropdown.vm.$emit('command', 'applyRedFlush')
    } else {
      const redFlushBtn = page.find('.red-flush-action-btn')
      expect(redFlushBtn.exists()).toBe(true)
      await redFlushBtn.trigger('click')
    }
    await flushPromises()

    // 弹窗可见，输入申请原因
    const redFlushDialog = page.find('.red-flush-dialog')
    expect(redFlushDialog.exists()).toBe(true)
    const textarea = redFlushDialog.find('textarea')
    await textarea.setValue('企业抬头填写有误需重开')
    await flushPromises()

    // 点击提交红冲申请
    const submitRedFlushBtn = redFlushDialog.findAll('.dialog-footer button').find(b => b.text().includes('确认提交红冲申请'))
    expect(submitRedFlushBtn).toBeDefined()
    await submitRedFlushBtn!.trigger('click')
    await flushPromises()

    expect(mockedApi.applyRedFlush).toHaveBeenCalledWith(completedInvoice.id, expect.any(String))
    expect(ElMessage.success).toHaveBeenCalledWith('红冲申请已提交，请等待开票员核验标记')
  })

  it('renders submissionType tag properly for user invoices', async () => {
    const apiInvoice: Invoice = {
      ...completedInvoice,
      id: 88,
      submissionType: 'API'
    }
    const manualInvoice: Invoice = {
      ...completedInvoice,
      id: 89,
      submissionType: 'MANUAL'
    }
    mockedApi.getMyInvoices.mockResolvedValue([apiInvoice, manualInvoice])

    const page = await mountPage()
    expect(page.text()).toContain('API')
    expect(page.text()).toContain('手动')
  })

  it('renders golden badge with icon for VAT_SPECIAL invoice in user table', async () => {
    const vatSpecialInvoice: Invoice = {
      ...completedInvoice,
      id: 99,
      invoiceCategory: 'VAT_SPECIAL'
    }
    mockedApi.getMyInvoices.mockResolvedValue([vatSpecialInvoice])

    const page = await mountPage()
    const badge = page.find('.vat-special-badge')
    expect(badge.exists()).toBe(true)
    expect(badge.text()).toContain('专票')
    expect(badge.find('.vat-special-ico').exists()).toBe(true)
  })

  it('shows the actual deduction under the invoice amount', async () => {
    mockedApi.getMyInvoices.mockResolvedValue([
      { ...completedInvoice, id: 71, amount: 718, feeRate: 0.02, deductedQuota: 14.36 }
    ])

    const page = await mountPage()
    const deduction = page.find('[data-testid="deducted-amount"]')
    expect(deduction.text()).toBe('扣: ¥14.36')
    expect(deduction.attributes('title')).toContain('开票金额 ¥718.00')
  })

  it('renders normal badge with icon for NORMAL invoice in user table', async () => {
    const normalInvoice: Invoice = {
      ...completedInvoice,
      id: 100,
      invoiceCategory: 'NORMAL'
    }
    mockedApi.getMyInvoices.mockResolvedValue([normalInvoice])

    const page = await mountPage()
    const badge = page.find('.normal-badge')
    expect(badge.exists()).toBe(true)
    expect(badge.text()).toContain('普票')
    expect(badge.find('.normal-ico').exists()).toBe(true)
  })

  it('rejects VAT_SPECIAL invoice when balance cannot cover amount × (tax rate + 4%)', async () => {
    mockedQuotaApi.getMyQuota.mockResolvedValue({
      userId: 1,
      balance: 5,
      totalRecharged: 200,
      totalDeducted: 0
    })
    const errorSpy = vi.spyOn(ElMessage, 'error').mockImplementation(() => undefined as never)

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    expect(openSubmitBtn).toBeDefined()
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('测试企业')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('100.00')

    const radios = page.findAll('.submit-invoice-dialog .el-radio')
    const vatSpecialRadio = radios.find(r => r.text().includes('专票'))
    expect(vatSpecialRadio).toBeDefined()
    await vatSpecialRadio!.trigger('click')
    await flushPromises()
    await selectTaxRate(page, '6%')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).not.toHaveBeenCalled()
    expect(errorSpy).toHaveBeenCalledWith(expect.stringContaining('本次需扣除 ¥10.00（开票金额 × 扣除费率 10%）'))
  })

  it('submits multiple invoices successfully using createInvoicesBatch when count > 1', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    expect(openSubmitBtn).toBeDefined()
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('多开公司')
    await inputs[1].setValue('91110108MA01XXXXXX')
    await inputs[6].setValue('150.00')
    await inputs[7].setValue('3')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoicesBatch).toHaveBeenCalledWith(
      [
        {
          rowNumber: 1,
          companyName: '多开公司',
          taxNumber: '91110108MA01XXXXXX',
          amount: '150.00',
          invoiceType: '技术服务费',
          invoiceCategory: 'NORMAL',
          sellerCompany: 'DEFAULT',
          taxRate: 'EXEMPT',
          remark: undefined
        },
        {
          rowNumber: 2,
          companyName: '多开公司',
          taxNumber: '91110108MA01XXXXXX',
          amount: '150.00',
          invoiceType: '技术服务费',
          invoiceCategory: 'NORMAL',
          sellerCompany: 'DEFAULT',
          taxRate: 'EXEMPT',
          remark: undefined
        },
        {
          rowNumber: 3,
          companyName: '多开公司',
          taxNumber: '91110108MA01XXXXXX',
          amount: '150.00',
          invoiceType: '技术服务费',
          invoiceCategory: 'NORMAL',
          sellerCompany: 'DEFAULT',
          taxRate: 'EXEMPT',
          remark: undefined
        }
      ],
      expect.stringMatching(/^invoice-[a-z0-9]+-[a-z0-9]+$/),
      true
    )
    expect(ElMessage.success).toHaveBeenCalledWith('成功提交 3 笔发票申请')
    expect(mockedApi.getMyInvoices).toHaveBeenCalledTimes(2)
  })

  it('rejects multiple invoice submission when balance is insufficient', async () => {
    mockedQuotaApi.getMyQuota.mockResolvedValue({
      userId: 1,
      balance: 5,
      totalRecharged: 1000,
      totalDeducted: 800
    })
    const errorSpy = vi.spyOn(ElMessage, 'error').mockImplementation(() => undefined as never)

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('超额公司')
    await inputs[1].setValue('91110108MA01XXXXXX')
    await inputs[6].setValue('100.00')
    await inputs[7].setValue('3')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoicesBatch).not.toHaveBeenCalled()
    expect(mockedApi.createInvoice).not.toHaveBeenCalled()
    expect(errorSpy).toHaveBeenCalledWith(expect.stringContaining('共 3 张需扣除 ¥9.00（开票金额 × 扣除费率 3%）'))
  })

  it('submits tech company normal invoice with sellerCompany TECH', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('科技开票企业')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('1000.00')

    const radios = page.findAll('.submit-invoice-dialog .el-radio')
    const techRadio = radios.find(r => r.text().includes('科技公司'))
    expect(techRadio).toBeDefined()
    await techRadio!.trigger('click')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      {
        companyName: '科技开票企业',
        taxNumber: '91410100MAE5H38A0F',
        amount: 1000,
        invoiceType: '技术服务费',
        invoiceCategory: 'NORMAL',
        sellerCompany: 'TECH',
        taxRate: 'EXEMPT',
        remark: undefined
      },
      expect.stringMatching(/^invoice-[a-z0-9]+-[a-z0-9]+$/)
    )
  })

  it('rejects tech company normal invoice when balance is insufficient (免税 + 4%)', async () => {
    mockedQuotaApi.getMyQuota.mockResolvedValue({
      userId: 1,
      balance: 30,
      totalRecharged: 2000,
      totalDeducted: 700
    })
    const errorSpy = vi.spyOn(ElMessage, 'error')

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('科技超额企业')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('1000.00')

    const radios = page.findAll('.submit-invoice-dialog .el-radio')
    const techRadio = radios.find(r => r.text().includes('科技公司'))
    await techRadio!.trigger('click')
    await flushPromises()

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).not.toHaveBeenCalled()
    expect(errorSpy).toHaveBeenCalledWith(expect.stringContaining('本次需扣除 ¥40.00（开票金额 × 扣除费率 4%）'))
  })

  it('rejects tech company vat special invoice when balance is insufficient (3% + 5%)', async () => {
    mockedQuotaApi.getMyQuota.mockResolvedValue({
      userId: 1,
      balance: 50,
      totalRecharged: 5000,
      totalDeducted: 1700
    })
    const errorSpy = vi.spyOn(ElMessage, 'error')

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('科技专票超额企业')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[6].setValue('1000.00')

    const radios = page.findAll('.submit-invoice-dialog .el-radio')
    const techRadio = radios.find(r => r.text().includes('科技公司'))
    await techRadio!.trigger('click')
    const vatSpecialRadio = radios.find(r => r.text().includes('专票'))
    await vatSpecialRadio!.trigger('click')
    await flushPromises()
    await selectTaxRate(page, '3%')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).not.toHaveBeenCalled()
    expect(errorSpy).toHaveBeenCalledWith(expect.stringContaining('本次需扣除 ¥80.00（开票金额 × 扣除费率 8%）'))
  })

  it('shows tax-rate options with deduct rate and the deduction formula below the select', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[6].setValue('100.00')
    await flushPromises()

    const hint = () => page.find('[data-testid="deduct-hint"]').text()
    expect(hint()).toContain('预计扣除金额：¥3.00')
    expect(hint()).toContain('扣除费率 = 免税 + 3%')

    await selectTaxRate(page, '6%')
    expect(hint()).toContain('预计扣除金额：¥9.00')
    expect(hint()).toContain('开票金额 ¥100.00')
    expect(hint()).toContain('扣除费率 9%')
    expect(hint()).toContain('扣除费率 = 税率 6% + 3%')

    const taxRateSelect = page.findAllComponents({ name: 'ElSelect' })
      .find(c => c.attributes('data-testid') === 'tax-rate-select' || c.find('[data-testid="tax-rate-select"]').exists())
    const labels = taxRateSelect!.findAllComponents({ name: 'ElOption' }).map(option => option.props('label'))
    expect(labels).toEqual([
      '免税（扣 3%）', '6%（扣 9%）', '7%（扣 10%）', '8%（扣 11%）', '9%（扣 12%）',
      '10%（扣 13%）', '11%（扣 14%）', '12%（扣 15%）', '13%（扣 16%）'
    ])
  })

  it('starts clipboard write synchronously before previewInvoice resolves when copying completed invoice', async () => {
    let resolvePreview!: (value: { data: Blob }) => void
    mockedApi.getMyInvoices.mockResolvedValue([completedInvoice])
    mockedApi.previewInvoice.mockImplementation(
      () => new Promise((resolve) => {
        resolvePreview = resolve
      }) as never
    )

    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        this.types = Object.keys(items)
      }
    }
    const mockWrite = vi.fn().mockImplementation(async (items: MockClipboardItem[]) => {
      await items[0].items['image/png']
    })

    vi.stubGlobal('ClipboardItem', MockClipboardItem)
    vi.stubGlobal('navigator', {
      clipboard: { write: mockWrite }
    })

    const page = await mountPage()
    const copyBtn = page.findAll('button').find(b => b.text().trim() === '复制')
    expect(copyBtn).toBeDefined()

    await copyBtn!.trigger('click')
    expect(mockWrite).toHaveBeenCalledTimes(1)

    resolvePreview({ data: new Blob(['png-bytes'], { type: 'image/png' }) })
    await flushPromises()

    expect(ElMessage.success).toHaveBeenCalledWith('发票图片已复制到剪贴板')
  })

  it('warns before writing clipboard when invoice file is pdf', async () => {
    const warningSpy = vi.spyOn(ElMessage, 'warning').mockImplementation(() => undefined as never)
    const mockWrite = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('ClipboardItem', class { constructor(public items: any) {} })
    vi.stubGlobal('navigator', {
      clipboard: { write: mockWrite }
    })

    mockedApi.getMyInvoices.mockResolvedValue([
      { ...completedInvoice, id: 701, fileName: 'invoice.pdf' }
    ])

    const page = await mountPage()
    const copyBtn = page.findAll('button').find(b => b.text().trim() === '复制')
    expect(copyBtn).toBeDefined()

    await copyBtn!.trigger('click')
    await flushPromises()

    expect(mockedApi.previewInvoice).not.toHaveBeenCalled()
    expect(mockWrite).not.toHaveBeenCalled()
    expect(warningSpy).toHaveBeenCalledWith('该发票为 PDF 格式，暂不支持直接复制图片，请使用下载功能')
  })

  it('does not show duplicate error toast when previewInvoice rejects with ApiRequestError', async () => {
    const errorSpy = vi.spyOn(ElMessage, 'error').mockImplementation(() => undefined as never)
    const consoleSpy = vi.spyOn(console, 'error').mockImplementation(() => {})

    class MockClipboardItem {
      constructor(public items: Record<string, Blob | Promise<Blob>>) {}
    }
    const mockWrite = vi.fn().mockImplementation(async (items: MockClipboardItem[]) => {
      await items[0].items['image/png']
    })

    vi.stubGlobal('ClipboardItem', MockClipboardItem)
    vi.stubGlobal('navigator', {
      clipboard: { write: mockWrite }
    })

    mockedApi.getMyInvoices.mockResolvedValue([completedInvoice])
    mockedApi.previewInvoice.mockRejectedValue(new ApiRequestError('发票文件不存在', 404))

    const page = await mountPage()
    const copyBtn = page.findAll('button').find(b => b.text().trim() === '复制')
    await copyBtn!.trigger('click')
    await flushPromises()

    expect(errorSpy).not.toHaveBeenCalled()
    consoleSpy.mockRestore()
  })

  it('auto-calculates and locks amount when quantity and unitPrice are entered, and submits both', async () => {
    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    const inputs = page.find('.submit-invoice-dialog').findAll('input')
    await inputs[0].setValue('单价数量企业')
    await inputs[1].setValue('91410100MAE5H38A0F')
    await inputs[4].setValue('3')
    await inputs[5].setValue('120.50')
    await flushPromises()

    expect((inputs[6].element as HTMLInputElement).disabled).toBe(true)
    expect(page.find('.submit-invoice-dialog').text()).toContain('金额已自动计算并锁定')

    const submitButtons = page.findAll('button').filter(button => button.text().includes('提交申请'))
    const submit = submitButtons[submitButtons.length - 1]
    await submit!.trigger('click')
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '单价数量企业',
        quantity: 3,
        unitPrice: 120.5,
        amount: 361.5
      }),
      expect.any(String)
    )
  })

  it('fills all extended AI-recognized fields into the form after confirmation', async () => {
    const aiResult = {
      companyName: '智能科技公司',
      taxNumber: '91110108MA01TEST99',
      specification: '高级版',
      unit: '套',
      quantity: 2,
      unitPrice: 400.0,
      amount: 800.0,
      invoiceType: 'AI算力',
      invoiceCategory: 'VAT_SPECIAL',
      sellerCompany: 'TECH',
      taxRate: '3%',
      remark: '项目二期',
      confidence: 'HIGH' as const,
      hint: null
    }
    mockedApi.parseInvoiceText.mockResolvedValue(aiResult)
    mockedApi.verifyInvoiceText.mockResolvedValue(aiResult)

    const page = await mountPage()
    const openSubmitBtn = page.findAll('button').find(button => button.text().includes('提交申请'))
    await openSubmitBtn!.trigger('click')
    await flushPromises()

    await page.find('.ai-parse-header').trigger('click')
    await flushPromises()
    await page.find('.ai-parse-body textarea').setValue('智能科技公司 规格高级版 2套 单价400 金额800 AI算力 科技公司专票 3% 备注项目二期')

    vi.useFakeTimers()
    const aiParseBtn = page.findAll('.ai-parse-actions button').find(b => b.text().includes('识别'))
    await aiParseBtn!.trigger('click')
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(1000)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(500)
    await flushPromises()
    vi.useRealTimers()
    await flushPromises()

    expect(document.body.innerHTML).toContain('高级版')
    expect(document.body.innerHTML).toContain('科技公司')
    expect(document.body.innerHTML).toContain('项目二期')

    const fillBtn = Array.from(document.querySelectorAll<HTMLButtonElement>('button'))
      .find(b => b.textContent?.includes('填入表单'))
    fillBtn!.click()
    await flushPromises()

    const submitBtn = Array.from(document.querySelectorAll<HTMLButtonElement>('.submit-invoice-dialog .dialog-footer button'))
      .find(b => b.textContent?.includes('提交申请'))
    submitBtn!.click()
    await flushPromises()

    expect(mockedApi.createInvoice).toHaveBeenCalledWith(
      expect.objectContaining({
        companyName: '智能科技公司',
        specification: '高级版',
        unit: '套',
        quantity: 2,
        unitPrice: 400,
        amount: 800,
        invoiceType: 'AI算力',
        invoiceCategory: 'VAT_SPECIAL',
        sellerCompany: 'TECH',
        taxRate: '3%',
        remark: '项目二期'
      }),
      expect.any(String)
    )
  })
})
