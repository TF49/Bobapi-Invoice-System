import * as XLSX from 'xlsx'
import type { Invoice } from '@/api/invoice'
import { formatTaxRate } from './taxRate'

export type ExportCellValue = string | number

export interface InvoiceExportField {
  key: string
  label: string
  /** 是否仅管理员端可选 */
  adminOnly?: boolean
  /** 首次打开弹窗时是否默认勾选 */
  defaultChecked?: boolean
  /** 列宽（字符数） */
  width?: number
  /** 金额等数值列，写入 Excel 时保持数字类型并使用两位小数格式 */
  numeric?: boolean
  value: (invoice: Invoice) => ExportCellValue
}

const pad = (value: number) => String(value).padStart(2, '0')

export function formatExportDateTime(value?: string | null): string {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function formatExportInvoiceId(id: number): string {
  return `#${String(id).padStart(4, '0')}`
}

export function exportStatusLabel(invoice: Pick<Invoice, 'status' | 'redFlushStatus'>): string {
  if (invoice.status === 'COMPLETED') {
    if (invoice.redFlushStatus === 'PENDING') return '待红冲'
    if (invoice.redFlushStatus === 'COMPLETED') return '已红冲'
    if (invoice.redFlushStatus === 'REJECTED') return '红冲驳回'
    return '已开票'
  }
  if (invoice.status === 'PENDING') return '待开票'
  if (invoice.status === 'CANCELLED') return '已取消'
  return invoice.status || ''
}

const RED_FLUSH_LABELS: Record<string, string> = {
  NONE: '无',
  PENDING: '待红冲',
  COMPLETED: '已红冲',
  REJECTED: '红冲驳回'
}

const SUBMISSION_LABELS: Record<string, string> = {
  API: 'API 提交',
  MANUAL: '手动提交',
  UNKNOWN: '来源未知'
}

const toAmount = (value: unknown): ExportCellValue => {
  if (value === null || value === undefined || value === '') return ''
  const num = Number(value)
  return Number.isFinite(num) ? Math.round(num * 100) / 100 : ''
}

/** 字段顺序即导出列顺序 */
export const INVOICE_EXPORT_FIELDS: ReadonlyArray<InvoiceExportField> = [
  { key: 'id', label: '申请编号', width: 10, value: (i) => formatExportInvoiceId(i.id) },
  { key: 'username', label: '申请用户', adminOnly: true, width: 14, value: (i) => i.username || `用户#${i.userId}` },
  { key: 'companyName', label: '公司名称', defaultChecked: true, width: 32, value: (i) => i.companyName || '' },
  { key: 'taxNumber', label: '税号', defaultChecked: true, width: 24, value: (i) => i.taxNumber || '' },
  { key: 'specification', label: '规格型号', width: 16, value: (i) => i.specification || '' },
  { key: 'unit', label: '单位', width: 8, value: (i) => i.unit || '' },
  { key: 'quantity', label: '数量', width: 8, value: (i) => (i.quantity != null ? String(i.quantity) : '') },
  { key: 'unitPrice', label: '单价', numeric: true, width: 12, value: (i) => toAmount(i.unitPrice) },
  { key: 'taxRate', label: '税率', width: 8, value: (i) => formatTaxRate(i.taxRate) },
  { key: 'amount', label: '开票金额', defaultChecked: true, numeric: true, width: 14, value: (i) => toAmount(i.amount) },
  { key: 'deductedQuota', label: '扣除金额', numeric: true, width: 14, value: (i) => toAmount(i.deductedQuota) },
  { key: 'sellerCompany', label: '出票主体', width: 10, value: (i) => (i.sellerCompany === 'TECH' ? '科技公司' : '普通公司') },
  { key: 'invoiceCategory', label: '票种', width: 8, value: (i) => (i.invoiceCategory === 'VAT_SPECIAL' ? '专票' : '普票') },
  { key: 'invoiceType', label: '开票类型', defaultChecked: true, width: 16, value: (i) => i.invoiceType || '' },
  { key: 'remark', label: '备注', width: 24, value: (i) => i.remark || '' },
  { key: 'status', label: '开票状态', defaultChecked: true, width: 10, value: (i) => exportStatusLabel(i) },
  { key: 'isProcessed', label: '是否已处理', adminOnly: true, width: 10, value: (i) => (i.isProcessed ? '已处理' : '未处理') },
  { key: 'redFlushStatus', label: '红冲状态', width: 10, value: (i) => RED_FLUSH_LABELS[i.redFlushStatus || 'NONE'] || i.redFlushStatus || '' },
  { key: 'redFlushReason', label: '红冲原因', width: 24, value: (i) => i.redFlushReason || '' },
  { key: 'submissionType', label: '提交方式', width: 10, value: (i) => SUBMISSION_LABELS[i.submissionType || 'UNKNOWN'] || i.submissionType || '' },
  { key: 'createdAt', label: '申请时间', defaultChecked: true, width: 18, value: (i) => formatExportDateTime(i.createdAt) }
]

export function getExportFields(isAdmin: boolean): InvoiceExportField[] {
  return INVOICE_EXPORT_FIELDS.filter((field) => isAdmin || !field.adminOnly)
}

export function getDefaultExportFieldKeys(isAdmin: boolean): string[] {
  return getExportFields(isAdmin).filter((field) => field.defaultChecked).map((field) => field.key)
}

const storageKey = (isAdmin: boolean) => `invoice-export-fields:${isAdmin ? 'admin' : 'user'}`

/** 读取上次勾选的字段；无记录或记录无效时返回默认勾选 */
export function loadExportFieldKeys(isAdmin: boolean): string[] {
  const allowed = new Set(getExportFields(isAdmin).map((field) => field.key))
  try {
    const raw = localStorage.getItem(storageKey(isAdmin))
    if (raw) {
      const parsed: unknown = JSON.parse(raw)
      if (Array.isArray(parsed)) {
        const keys = parsed.filter((key): key is string => typeof key === 'string' && allowed.has(key))
        if (keys.length > 0) return keys
      }
    }
  } catch {
    // localStorage 不可用或内容损坏时回退默认值
  }
  return getDefaultExportFieldKeys(isAdmin)
}

export function saveExportFieldKeys(isAdmin: boolean, keys: string[]): void {
  try {
    localStorage.setItem(storageKey(isAdmin), JSON.stringify(keys))
  } catch {
    // 忽略存储失败，不影响导出
  }
}

/** 按字段定义顺序筛出已勾选字段，忽略未知 key */
export function resolveExportFields(fieldKeys: string[], isAdmin: boolean): InvoiceExportField[] {
  const selected = new Set(fieldKeys)
  return getExportFields(isAdmin).filter((field) => selected.has(field.key))
}

export function buildInvoiceWorkbook(rows: Invoice[], fieldKeys: string[], isAdmin: boolean): XLSX.WorkBook {
  const fields = resolveExportFields(fieldKeys, isAdmin)
  if (fields.length === 0) {
    throw new Error('请至少选择一个导出字段')
  }

  const header = fields.map((field) => field.label)
  const body = rows.map((invoice) => fields.map((field) => field.value(invoice)))
  const sheet = XLSX.utils.aoa_to_sheet([header, ...body])

  // 数值列统一两位小数格式；其他列强制文本，避免税号等长数字被 Excel 转为科学计数法
  fields.forEach((field, colIndex) => {
    for (let rowIndex = 1; rowIndex <= body.length; rowIndex += 1) {
      const cell = sheet[XLSX.utils.encode_cell({ r: rowIndex, c: colIndex })] as XLSX.CellObject | undefined
      if (!cell) continue
      if (field.numeric && cell.t === 'n') {
        cell.z = '0.00'
      } else if (cell.t !== 's') {
        cell.t = 's'
        cell.v = String(cell.v ?? '')
      }
    }
  })
  sheet['!cols'] = fields.map((field) => ({ wch: field.width ?? 12 }))

  const workbook = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(workbook, sheet, '开票记录')
  return workbook
}

export function buildExportFileName(now: Date = new Date()): string {
  return `开票记录_${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}.xlsx`
}

export function exportInvoicesToExcel(rows: Invoice[], fieldKeys: string[], isAdmin: boolean): string {
  const workbook = buildInvoiceWorkbook(rows, fieldKeys, isAdmin)
  const fileName = buildExportFileName()
  XLSX.writeFile(workbook, fileName)
  return fileName
}
