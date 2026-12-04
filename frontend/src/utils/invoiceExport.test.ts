// @vitest-environment happy-dom

import * as XLSX from 'xlsx'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { Invoice } from '@/api/invoice'
import {
  buildExportFileName,
  buildInvoiceWorkbook,
  getDefaultExportFieldKeys,
  getExportFields,
  loadExportFieldKeys,
  saveExportFieldKeys
} from './invoiceExport'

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

function invoice(partial: Partial<Invoice> = {}): Invoice {
  return {
    id: 12,
    companyName: '测试科技有限公司',
    taxNumber: '91110000123456789012',
    amount: 1234.5,
    invoiceType: '技术服务费',
    invoiceCategory: 'VAT_SPECIAL',
    sellerCompany: 'TECH',
    taxRate: '5%',
    deductedQuota: 3703.5,
    status: 'COMPLETED',
    redFlushStatus: 'NONE',
    submissionType: 'API',
    isProcessed: true,
    userId: 7,
    username: 'alice',
    createdAt: '2026-11-01T09:05:00',
    updatedAt: '2026-11-01T09:05:00',
    downloadable: true,
    fileExists: true,
    ...partial
  }
}

function sheetOf(workbook: XLSX.WorkBook) {
  return workbook.Sheets[workbook.SheetNames[0]]
}

function rowsOf(workbook: XLSX.WorkBook) {
  return XLSX.utils.sheet_to_json<unknown[]>(sheetOf(workbook), { header: 1, raw: true })
}

describe('invoiceExport', () => {
  beforeEach(() => {
    vi.stubGlobal('localStorage', createMemoryStorage())
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('only exports the selected columns, in field-definition order', () => {
    const workbook = buildInvoiceWorkbook([invoice()], ['amount', 'taxNumber', 'companyName'], false)
    expect(rowsOf(workbook)).toEqual([
      ['公司名称', '税号', '开票金额'],
      ['测试科技有限公司', '91110000123456789012', 1234.5]
    ])
  })

  it('keeps tax numbers as text and amounts as two-decimal numbers', () => {
    const workbook = buildInvoiceWorkbook([invoice({ taxNumber: '123456789012345678' })], ['taxNumber', 'amount'], false)
    const sheet = sheetOf(workbook)
    expect(sheet.A2.t).toBe('s')
    expect(sheet.A2.v).toBe('123456789012345678')
    expect(sheet.B2.t).toBe('n')
    expect(sheet.B2.z).toBe('0.00')
  })

  it('translates codes into readable Chinese labels', () => {
    const workbook = buildInvoiceWorkbook(
      [invoice({ redFlushStatus: 'PENDING' })],
      ['id', 'taxRate', 'sellerCompany', 'invoiceCategory', 'status', 'redFlushStatus', 'submissionType', 'createdAt'],
      false
    )
    expect(rowsOf(workbook)[1]).toEqual(['#0012', '5%', '科技公司', '专票', '待红冲', '待红冲', 'API 提交', '2026-11-01 09:05'])
  })

  it('fills empty optional values with blanks and defaults', () => {
    const workbook = buildInvoiceWorkbook(
      [invoice({ taxNumber: null, remark: undefined, invoiceCategory: undefined, sellerCompany: undefined, taxRate: undefined })],
      ['taxNumber', 'taxRate', 'sellerCompany', 'invoiceCategory', 'remark'],
      false
    )
    expect(rowsOf(workbook)[1]).toEqual(['', '免税', '普通公司', '普票', ''])
  })

  it('hides admin-only fields from non-admin exports', () => {
    expect(getExportFields(false).map((f) => f.key)).not.toContain('username')
    expect(getExportFields(true).map((f) => f.key)).toEqual(expect.arrayContaining(['username', 'isProcessed']))

    const userBook = buildInvoiceWorkbook([invoice()], ['username', 'companyName'], false)
    expect(rowsOf(userBook)[0]).toEqual(['公司名称'])

    const adminBook = buildInvoiceWorkbook([invoice()], ['username', 'isProcessed'], true)
    expect(rowsOf(adminBook)).toEqual([['申请用户', '是否已处理'], ['alice', '已处理']])
  })

  it('rejects an empty field selection', () => {
    expect(() => buildInvoiceWorkbook([invoice()], [], false)).toThrow('请至少选择一个导出字段')
  })

  it('remembers the last selection per role and falls back to defaults', () => {
    expect(loadExportFieldKeys(false)).toEqual(getDefaultExportFieldKeys(false))
    expect(getDefaultExportFieldKeys(false)).toEqual(['companyName', 'taxNumber', 'amount', 'invoiceType', 'status', 'createdAt'])

    saveExportFieldKeys(false, ['taxNumber', 'amount'])
    expect(loadExportFieldKeys(false)).toEqual(['taxNumber', 'amount'])
    expect(loadExportFieldKeys(true)).toEqual(getDefaultExportFieldKeys(true))
  })

  it('drops unknown or corrupted stored selections', () => {
    localStorage.setItem('invoice-export-fields:user', JSON.stringify(['removedField', 'username', 'amount']))
    expect(loadExportFieldKeys(false)).toEqual(['amount'])

    localStorage.setItem('invoice-export-fields:user', '{not json')
    expect(loadExportFieldKeys(false)).toEqual(getDefaultExportFieldKeys(false))
  })

  it('builds a timestamped xlsx file name', () => {
    expect(buildExportFileName(new Date(2026, 10, 22, 15, 3))).toBe('开票记录_20261122_1503.xlsx')
  })

  it('exports quantity and unitPrice columns properly', () => {
    const workbook = buildInvoiceWorkbook(
      [invoice({ quantity: 5, unitPrice: 246.9 }), invoice({ quantity: null, unitPrice: null })],
      ['quantity', 'unitPrice'],
      false
    )
    expect(rowsOf(workbook)).toEqual([
      ['数量', '单价'],
      ['5', 246.9],
      ['', '']
    ])
  })
})
