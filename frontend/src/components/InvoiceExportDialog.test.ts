// @vitest-environment happy-dom

import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import InvoiceExportDialog from './InvoiceExportDialog.vue'
import { exportInvoicesToExcel } from '@/utils/invoiceExport'
import type { Invoice } from '@/api/invoice'

vi.mock('@/utils/invoiceExport', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/utils/invoiceExport')>()
  return { ...actual, exportInvoicesToExcel: vi.fn(() => '开票记录_test.xlsx') }
})

const mockedExport = vi.mocked(exportInvoicesToExcel)

const rows = [
  { id: 1, companyName: 'A 公司', taxNumber: '111', amount: 10, invoiceType: '技术服务费', status: 'PENDING', userId: 1, createdAt: '', updatedAt: '', downloadable: false, fileExists: false },
  { id: 2, companyName: 'B 公司', taxNumber: '222', amount: 20, invoiceType: '技术服务费', status: 'COMPLETED', userId: 1, createdAt: '', updatedAt: '', downloadable: false, fileExists: false }
] as Invoice[]

function createMemoryStorage(): Storage {
  const store = new Map<string, string>()
  return {
    get length() { return store.size },
    clear: () => store.clear(),
    getItem: (key: string) => (store.has(key) ? store.get(key)! : null),
    key: (index: number) => Array.from(store.keys())[index] ?? null,
    removeItem: (key: string) => { store.delete(key) },
    setItem: (key: string, value: string) => { store.set(key, String(value)) }
  }
}

let wrapper: VueWrapper | null = null

async function mountDialog(props: Record<string, unknown> = {}) {
  wrapper = mount(InvoiceExportDialog, {
    props: { modelValue: false, rows, ...props },
    attachTo: document.body,
    global: { plugins: [ElementPlus] }
  })
  await wrapper.setProps({ modelValue: true })
  await flushPromises()
  return wrapper
}

const checkboxes = () => Array.from(document.body.querySelectorAll('.export-field-checkbox'))
const checkedLabels = () => checkboxes()
  .filter((el) => el.classList.contains('is-checked'))
  .map((el) => el.textContent?.trim())
const confirmButton = () => document.body.querySelector('.export-confirm') as HTMLButtonElement

async function click(selector: string) {
  ;(document.body.querySelector(selector) as HTMLElement).click()
  await flushPromises()
}

describe('InvoiceExportDialog', () => {
  beforeEach(() => {
    vi.stubGlobal('localStorage', createMemoryStorage())
  })

  afterEach(() => {
    wrapper?.unmount()
    wrapper = null
    document.body.innerHTML = ''
    vi.unstubAllGlobals()
    vi.clearAllMocks()
  })

  it('shows the row count and default selection', async () => {
    await mountDialog()
    expect(document.body.querySelector('.export-count')?.textContent).toBe('2')
    expect(checkedLabels()).toEqual(['公司名称', '税号', '开票金额', '开票类型', '开票状态', '申请时间'])
  })

  it('offers admin-only fields only to admins', async () => {
    await mountDialog()
    expect(checkboxes().map((el) => el.textContent?.trim())).not.toContain('申请用户')
    wrapper?.unmount()
    document.body.innerHTML = ''

    await mountDialog({ isAdmin: true })
    expect(checkboxes().map((el) => el.textContent?.trim())).toEqual(expect.arrayContaining(['申请用户', '是否已处理']))
  })

  it('select all / clear toggles every field and disables confirm when empty', async () => {
    await mountDialog()
    await click('.export-select-all')
    expect(checkedLabels()).toHaveLength(checkboxes().length)

    await click('.export-clear')
    expect(checkedLabels()).toHaveLength(0)
    expect(confirmButton().disabled).toBe(true)
    expect(document.body.querySelector('.export-hint')?.textContent).toContain('请至少勾选一个导出字段')
  })

  it('disables confirm when there are no rows', async () => {
    await mountDialog({ rows: [] })
    expect(confirmButton().disabled).toBe(true)
    expect(document.body.querySelector('.export-hint')?.textContent).toContain('没有可导出的记录')
  })

  it('exports only the checked fields and remembers them', async () => {
    await mountDialog()
    await click('.export-clear')
    const byLabel = (label: string) => checkboxes().find((el) => el.textContent?.trim() === label)!.querySelector('input') as HTMLInputElement
    for (const label of ['开票金额', '公司名称', '税号']) {
      byLabel(label).click()
      await flushPromises()
    }

    confirmButton().click()
    await flushPromises()

    expect(mockedExport).toHaveBeenCalledWith(rows, ['companyName', 'taxNumber', 'amount'], false)
    const closeEvents = wrapper?.emitted('update:modelValue') ?? []
    expect(closeEvents[closeEvents.length - 1]).toEqual([false])
    expect(wrapper?.emitted('exported')?.[0]).toEqual([{ fileName: '开票记录_test.xlsx', count: 2 }])
    expect(JSON.parse(localStorage.getItem('invoice-export-fields:user') || '[]')).toEqual(['companyName', 'taxNumber', 'amount'])
  })

  it('restores the remembered selection when reopened', async () => {
    localStorage.setItem('invoice-export-fields:user', JSON.stringify(['taxNumber', 'amount']))
    await mountDialog()
    expect(checkedLabels()).toEqual(['税号', '开票金额'])
  })
})
