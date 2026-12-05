import { describe, expect, it } from 'vitest'
import {
  DEFAULT_INVOICE_TYPE,
  PRESET_INVOICE_TYPES,
  isDefaultInvoiceType,
  queryInvoiceTypeSuggestions
} from './invoiceType'

const query = (keyword: string) => {
  let result: Array<{ value: string }> = []
  queryInvoiceTypeSuggestions(keyword, items => { result = items })
  return result.map(item => item.value)
}

describe('invoiceType', () => {
  it('uses 技术服务费 as default and provides preset invoice types', () => {
    expect(DEFAULT_INVOICE_TYPE).toBe('技术服务费')
    expect([...PRESET_INVOICE_TYPES]).toEqual([
      '技术服务费',
      'AI订阅服务费',
      '计算服务费',
      '研发和技术服务',
      '信息系统服务',
      'AI算力',
      '网络技术服务',
      '资料打印服务费'
    ])
  })

  it('treats empty and 技术服务费 as default, others as non-default', () => {
    expect(isDefaultInvoiceType('技术服务费')).toBe(true)
    expect(isDefaultInvoiceType(' 技术服务费 ')).toBe(true)
    expect(isDefaultInvoiceType('')).toBe(true)
    expect(isDefaultInvoiceType(null)).toBe(true)
    expect(isDefaultInvoiceType('AI订阅服务费')).toBe(false)
    expect(isDefaultInvoiceType('咨询服务费')).toBe(false)
  })

  it('shows all presets when input is empty or already a preset', () => {
    expect(query('')).toEqual([...PRESET_INVOICE_TYPES])
    expect(query('技术服务费')).toEqual([...PRESET_INVOICE_TYPES])
    expect(query('AI算力')).toEqual([...PRESET_INVOICE_TYPES])
  })

  it('filters presets by keyword and returns nothing for custom input', () => {
    expect(query('AI')).toEqual(['AI订阅服务费', 'AI算力'])
    expect(query('咨询服务费')).toEqual([])
  })
})
