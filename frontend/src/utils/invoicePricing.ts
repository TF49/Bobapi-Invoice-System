import type { AiParseResponse } from '@/api/invoice'
import { coerceTaxRate } from './taxRate'

export const MAX_INVOICE_AMOUNT = 9999999999.99

/** 按分计算单价 × 数量，返回保留两位小数的元；任意一方无效时返回 null */
export function computeUnitPriceAmount(unitPrice?: number | null, quantity?: number | null): number | null {
  if (unitPrice == null || quantity == null) return null
  if (!Number.isFinite(unitPrice) || unitPrice < 0.01) return null
  if (!Number.isInteger(quantity) || quantity < 1) return null
  const unitPriceCents = Math.round(unitPrice * 100)
  const total = (unitPriceCents * quantity) / 100
  return Number.isFinite(total) ? total : null
}

export function isPricingPairActive(quantity?: number | null, unitPrice?: number | null): boolean {
  return quantity != null || unitPrice != null
}

export function validateQuantityField(quantity: number | null | undefined, unitPrice: number | null | undefined): string | null {
  if (quantity == null) {
    return unitPrice != null ? '填写单价时数量不能为空' : null
  }
  if (!Number.isInteger(quantity) || quantity < 1) {
    return '数量必须为大于等于 1 的整数'
  }
  if (unitPrice != null && Number.isFinite(unitPrice) && unitPrice >= 0.01) {
    const product = computeUnitPriceAmount(unitPrice, quantity)
    if (product !== null && product > MAX_INVOICE_AMOUNT) {
      return '单价乘以数量不能超过 9999999999.99'
    }
  }
  return null
}

export function validateUnitPriceField(unitPrice: number | null | undefined, quantity: number | null | undefined): string | null {
  if (unitPrice == null) {
    return quantity != null ? '填写数量时单价不能为空' : null
  }
  if (!Number.isFinite(unitPrice) || unitPrice < 0.01 || unitPrice > MAX_INVOICE_AMOUNT) {
    return '单价必须在 0.01 ~ 9999999999.99 之间'
  }
  if (Math.abs(unitPrice * 100 - Math.round(unitPrice * 100)) > 1e-6) {
    return '单价最多 2 位小数'
  }
  if (quantity != null && Number.isInteger(quantity) && quantity >= 1) {
    const product = computeUnitPriceAmount(unitPrice, quantity)
    if (product !== null && product > MAX_INVOICE_AMOUNT) {
      return '单价乘以数量不能超过 9999999999.99'
    }
  }
  return null
}

export function formatUnitPrice(value?: number | null): string {
  if (value == null || !Number.isFinite(Number(value))) return '-'
  return `¥${Number(value).toFixed(2)}`
}

export interface MergedAiParseData {
  companyName: string | null
  taxNumber: string | null
  specification: string | null
  unit: string | null
  quantity: number | null
  unitPrice: number | null
  amount: number | null
  invoiceType: string | null
  invoiceCategory: 'NORMAL' | 'VAT_SPECIAL' | null
  sellerCompany: 'DEFAULT' | 'TECH' | null
  taxRate: string | null
  remark: string | null
}

export function hasAnyAiField(res: AiParseResponse): boolean {
  return Boolean(
    res.companyName
    || res.taxNumber
    || res.specification
    || res.unit
    || res.quantity != null
    || res.unitPrice != null
    || res.amount !== null
    || res.invoiceType
    || res.invoiceCategory
    || res.sellerCompany
    || res.taxRate
    || res.remark
  )
}

function normalizePositiveInt(value: unknown): number | null {
  if (value == null || value === '') return null
  const num = Number(value)
  return Number.isInteger(num) && num >= 1 ? num : null
}

function normalizeMoney(value: unknown): number | null {
  if (value == null || value === '') return null
  const n = Math.round(Number(value) * 100) / 100
  return Number.isFinite(n) && n >= 0.01 && n <= MAX_INVOICE_AMOUNT ? n : null
}

function normalizeCategory(value?: string | null): 'NORMAL' | 'VAT_SPECIAL' | null {
  if (!value) return null
  const trimmed = value.trim().toUpperCase()
  if (trimmed === 'NORMAL' || trimmed === 'VAT_SPECIAL') return trimmed
  return null
}

function normalizeSeller(value?: string | null): 'DEFAULT' | 'TECH' | null {
  if (!value) return null
  const trimmed = value.trim().toUpperCase()
  if (trimmed === 'DEFAULT' || trimmed === 'TECH') return trimmed
  return null
}

export function mergeAiParseResults(res1: AiParseResponse, res2: AiParseResponse): MergedAiParseData {
  const companyName = res2.companyName || res1.companyName || null
  const taxNumber = res2.taxNumber || res1.taxNumber || null
  const specification = res2.specification || res1.specification || null
  const unit = res2.unit || res1.unit || null

  let quantity = normalizePositiveInt(res2.quantity ?? res1.quantity)
  let unitPrice = normalizeMoney(res2.unitPrice ?? res1.unitPrice)
  let amount = normalizeMoney(res2.amount ?? res1.amount)

  if (quantity != null && unitPrice != null) {
    const product = computeUnitPriceAmount(unitPrice, quantity)
    if (product != null && product <= MAX_INVOICE_AMOUNT) {
      if (amount == null) {
        amount = product
      } else if (Math.round(amount * 100) !== Math.round(product * 100)) {
        quantity = null
        unitPrice = null
      }
    } else {
      quantity = null
      unitPrice = null
    }
  } else {
    quantity = null
    unitPrice = null
  }

  const invoiceType = res2.invoiceType || res1.invoiceType || null
  const invoiceCategory = normalizeCategory(res2.invoiceCategory || res1.invoiceCategory)
  const sellerCompany = normalizeSeller(res2.sellerCompany || res1.sellerCompany)
  const taxRate = res2.taxRate || res1.taxRate || null
  const remark = res2.remark || res1.remark || null

  return {
    companyName,
    taxNumber,
    specification,
    unit,
    quantity,
    unitPrice,
    amount,
    invoiceType,
    invoiceCategory,
    sellerCompany,
    taxRate,
    remark
  }
}

export interface InvoicePricingFormModel {
  companyName: string
  taxNumber?: string
  specification?: string
  unit?: string
  quantity?: number | null
  unitPrice?: number | null
  amount: number
  invoiceType: string
  invoiceCategory: string
  sellerCompany: string
  taxRate: string
  remark?: string
}

export function applyAiResultToForm(
  form: InvoicePricingFormModel,
  data: MergedAiParseData,
  defaultInvoiceType: string
): void {
  if (data.companyName) form.companyName = data.companyName.trim()
  if (data.taxNumber) form.taxNumber = data.taxNumber.trim()
  if (data.specification) form.specification = data.specification.trim()
  if (data.unit) form.unit = data.unit.trim()

  if (data.quantity != null && data.unitPrice != null) {
    form.quantity = data.quantity
    form.unitPrice = data.unitPrice
    const computed = computeUnitPriceAmount(data.unitPrice, data.quantity)
    if (computed != null) form.amount = computed
  } else if (data.amount != null) {
    form.quantity = null
    form.unitPrice = null
    form.amount = data.amount
  }

  if (data.invoiceType) {
    form.invoiceType = data.invoiceType.trim()
  } else if (!form.invoiceType) {
    form.invoiceType = defaultInvoiceType
  }

  if (data.sellerCompany) form.sellerCompany = data.sellerCompany
  if (data.invoiceCategory) form.invoiceCategory = data.invoiceCategory
  form.taxRate = coerceTaxRate(data.taxRate || form.taxRate, form.sellerCompany, form.invoiceCategory)
  if (data.remark) form.remark = data.remark.trim()
}
