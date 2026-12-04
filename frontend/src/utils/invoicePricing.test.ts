// @vitest-environment happy-dom

import { describe, expect, it } from 'vitest'
import {
  applyAiResultToForm,
  computeUnitPriceAmount,
  mergeAiParseResults,
  validateQuantityField,
  validateUnitPriceField,
  type InvoicePricingFormModel
} from './invoicePricing'

describe('invoicePricing', () => {
  it('computes exact amount from unitPrice and quantity in cents', () => {
    expect(computeUnitPriceAmount(19.99, 3)).toBe(59.97)
    expect(computeUnitPriceAmount(0.1, 3)).toBe(0.3)
    expect(computeUnitPriceAmount(null, 3)).toBeNull()
    expect(computeUnitPriceAmount(10, null)).toBeNull()
  })

  it('validates paired quantity and unitPrice fields', () => {
    expect(validateQuantityField(null, null)).toBeNull()
    expect(validateUnitPriceField(null, null)).toBeNull()
    expect(validateQuantityField(null, 10)).toBe('填写单价时数量不能为空')
    expect(validateUnitPriceField(null, 2)).toBe('填写数量时单价不能为空')
    expect(validateQuantityField(1.5, 10)).toBe('数量必须为大于等于 1 的整数')
    expect(validateQuantityField(0, 10)).toBe('数量必须为大于等于 1 的整数')
    expect(validateUnitPriceField(10.123, 2)).toBe('单价最多 2 位小数')
    expect(validateQuantityField(3, 100)).toBeNull()
    expect(validateUnitPriceField(100, 3)).toBeNull()
  })

  it('merges AI parse results and clears inconsistent quantity/unitPrice', () => {
    const merged = mergeAiParseResults(
      {
        companyName: 'A公司',
        taxNumber: null,
        quantity: 2,
        unitPrice: 100,
        amount: 250,
        invoiceType: '技术服务费',
        confidence: 'HIGH',
        hint: null
      },
      {
        companyName: 'A公司',
        taxNumber: '91110000MA00000001',
        specification: '标准版',
        unit: '套',
        quantity: 2,
        unitPrice: 100,
        amount: 250,
        invoiceType: '技术服务费',
        invoiceCategory: 'VAT_SPECIAL',
        sellerCompany: 'TECH',
        taxRate: '3%',
        remark: '合同款',
        confidence: 'HIGH',
        hint: null
      }
    )

    expect(merged.quantity).toBeNull()
    expect(merged.unitPrice).toBeNull()
    expect(merged.amount).toBe(250)
    expect(merged.specification).toBe('标准版')
    expect(merged.taxRate).toBe('3%')
  })

  it('applies merged AI data to form and coerces invalid taxRate', () => {
    const form: InvoicePricingFormModel = {
      companyName: '',
      taxNumber: '',
      specification: '',
      unit: '',
      quantity: null,
      unitPrice: null,
      amount: 0.01,
      invoiceType: '技术服务费',
      invoiceCategory: 'NORMAL',
      sellerCompany: 'DEFAULT',
      taxRate: 'EXEMPT',
      remark: ''
    }

    applyAiResultToForm(
      form,
      {
        companyName: '科技客户',
        taxNumber: '91110000MA00000002',
        specification: '云版',
        unit: '次',
        quantity: 4,
        unitPrice: 50,
        amount: 200,
        invoiceType: 'AI算力',
        invoiceCategory: 'VAT_SPECIAL',
        sellerCompany: 'TECH',
        taxRate: 'EXEMPT',
        remark: '加急'
      },
      '技术服务费'
    )

    expect(form.amount).toBe(200)
    expect(form.quantity).toBe(4)
    expect(form.unitPrice).toBe(50)
    expect(form.invoiceCategory).toBe('VAT_SPECIAL')
    expect(form.sellerCompany).toBe('TECH')
    // 专票不支持免税，回填时自动清空等待选择
    expect(form.taxRate).toBe('')
  })
})
