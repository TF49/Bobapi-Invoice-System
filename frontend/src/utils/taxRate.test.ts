import { describe, expect, it } from 'vitest'
import {
  calculateDeductAmount,
  coerceTaxRate,
  describeDeductRate,
  describeTaxRateRange,
  getDeductRatePercent,
  getTaxRateOptionsWithFee,
  getAllowedTaxRates,
  getTaxRateOptions,
  isTaxRateAllowed,
  normalizeTaxRate,
  validateTaxRateFor
} from './taxRate'

const range = (from: number, to: number) => Array.from({ length: to - from + 1 }, (_, i) => `${from + i}%`)

describe('tax rate by seller company and invoice category', () => {
  it('offers 免税 + 6%~13% for 普通公司普票 and 6%~13% for 普通公司专票', () => {
    expect(getAllowedTaxRates('DEFAULT', 'NORMAL')).toEqual(['EXEMPT', ...range(6, 13)])
    expect(getAllowedTaxRates(undefined, undefined)).toEqual(['EXEMPT', ...range(6, 13)])
    expect(getAllowedTaxRates('DEFAULT', 'VAT_SPECIAL')).toEqual(range(6, 13))
  })

  it('offers 免税 + 1%~5% for 科技公司普票 and only 1%/3% for 科技公司专票', () => {
    expect(getAllowedTaxRates('TECH', 'NORMAL')).toEqual(['EXEMPT', ...range(1, 5)])
    expect(getAllowedTaxRates('TECH', 'VAT_SPECIAL')).toEqual(['1%', '3%'])
  })

  it('describes contiguous ranges with ~ and discrete rates with 、', () => {
    expect(describeTaxRateRange('DEFAULT', 'NORMAL')).toBe('免税、6%~13%')
    expect(describeTaxRateRange('TECH', 'NORMAL')).toBe('免税、1%~5%')
    expect(describeTaxRateRange('TECH', 'VAT_SPECIAL')).toBe('1%、3%')
  })

  it('labels 免税 in options', () => {
    expect(getTaxRateOptions('TECH', 'NORMAL')[0]).toEqual({ label: '免税', value: 'EXEMPT' })
  })

  it('checks whether a rate is allowed for the combination', () => {
    expect(isTaxRateAllowed('6%', 'DEFAULT', 'NORMAL')).toBe(true)
    expect(isTaxRateAllowed('5%', 'DEFAULT', 'NORMAL')).toBe(false)
    expect(isTaxRateAllowed('EXEMPT', 'DEFAULT', 'VAT_SPECIAL')).toBe(false)
    expect(isTaxRateAllowed('6%', 'TECH', 'NORMAL')).toBe(false)
    expect(isTaxRateAllowed('3%', 'TECH', 'VAT_SPECIAL')).toBe(true)
    expect(isTaxRateAllowed('2%', 'TECH', 'VAT_SPECIAL')).toBe(false)
    expect(isTaxRateAllowed('13%', 'TECH', 'VAT_SPECIAL')).toBe(false)
  })

  it('returns readable validation errors', () => {
    expect(validateTaxRateFor('EXEMPT', 'TECH', 'VAT_SPECIAL')).toBe('专票必须选择税率，不支持免税')
    expect(validateTaxRateFor('', 'DEFAULT', 'VAT_SPECIAL')).toBe('专票必须选择税率，不支持免税')
    expect(validateTaxRateFor('5%', 'DEFAULT', 'NORMAL')).toBe('普通公司普票仅支持免税、6%~13%')
    expect(validateTaxRateFor('5%', 'DEFAULT', 'VAT_SPECIAL')).toBe('普通公司专票仅支持 6%~13%')
    expect(validateTaxRateFor('8%', 'TECH', 'NORMAL')).toBe('科技公司普票仅支持免税、1%~5%')
    expect(validateTaxRateFor('14%', 'TECH', 'VAT_SPECIAL')).toBe('税率必须为免税或 1%~13% 的整数税率')
    expect(validateTaxRateFor('9%', 'TECH', 'VAT_SPECIAL')).toBe('科技公司专票仅支持 1%、3%')
    expect(validateTaxRateFor('3%', 'TECH', 'VAT_SPECIAL')).toBeNull()
  })

  it('keeps allowed rates, falls back to 免税 for 普票 and clears for 专票', () => {
    expect(coerceTaxRate('8%', 'DEFAULT', 'NORMAL')).toBe('8%')
    expect(coerceTaxRate('8%', 'TECH', 'NORMAL')).toBe('EXEMPT')
    expect(coerceTaxRate('EXEMPT', 'TECH', 'VAT_SPECIAL')).toBe('')
    expect(coerceTaxRate('6%', 'TECH', 'VAT_SPECIAL')).toBe('')
    expect(coerceTaxRate('3%', 'TECH', 'VAT_SPECIAL')).toBe('3%')
    expect(coerceTaxRate('3%', 'DEFAULT', 'VAT_SPECIAL')).toBe('')
    expect(coerceTaxRate(null, 'TECH', 'NORMAL')).toBe('EXEMPT')
    expect(coerceTaxRate('', 'DEFAULT', 'VAT_SPECIAL')).toBe('')
  })

  it('normalizes aliases for every integer rate from 1% to 13%', () => {
    expect(normalizeTaxRate(' 7％ ')).toBe('7%')
    expect(normalizeTaxRate('0.07')).toBe('7%')
    expect(normalizeTaxRate('0.1')).toBe('10%')
    expect(normalizeTaxRate('13')).toBe('13%')
    expect(normalizeTaxRate('免税')).toBe('EXEMPT')
    expect(normalizeTaxRate('')).toBe('EXEMPT')
    expect(normalizeTaxRate('14%')).toBeNull()
    expect(normalizeTaxRate('0%')).toBeNull()
    expect(normalizeTaxRate('6.5%')).toBeNull()
    expect(normalizeTaxRate('abc')).toBeNull()
  })

  it('deduct rate = tax rate + markup (普通普票 +3 / 普通专票 +4 / 科技普票 +4 / 科技专票 +5)', () => {
    expect(getDeductRatePercent('EXEMPT', 'DEFAULT', 'NORMAL')).toBe(3)
    expect(getDeductRatePercent('6%', 'DEFAULT', 'NORMAL')).toBe(9)
    expect(getDeductRatePercent('13%', 'DEFAULT', 'NORMAL')).toBe(16)
    expect(getDeductRatePercent('6%', 'DEFAULT', 'VAT_SPECIAL')).toBe(10)
    expect(getDeductRatePercent('13%', 'DEFAULT', 'VAT_SPECIAL')).toBe(17)
    expect(getDeductRatePercent('EXEMPT', 'TECH', 'NORMAL')).toBe(4)
    expect(getDeductRatePercent('5%', 'TECH', 'NORMAL')).toBe(9)
    expect(getDeductRatePercent('1%', 'TECH', 'VAT_SPECIAL')).toBe(6)
    expect(getDeductRatePercent('3%', 'TECH', 'VAT_SPECIAL')).toBe(8)
    expect(getDeductRatePercent('', 'TECH', 'VAT_SPECIAL')).toBeNull()
  })

  it('calculates the deduction in yuan rounded half-up to cents, matching the backend', () => {
    expect(calculateDeductAmount(100, '1%', 'TECH', 'VAT_SPECIAL')).toBe(6)
    expect(calculateDeductAmount(20.5, 'EXEMPT', 'DEFAULT', 'NORMAL')).toBe(0.62)
    expect(calculateDeductAmount(0.01, 'EXEMPT', 'DEFAULT', 'NORMAL')).toBe(0.01) // 最低扣 ¥0.01
    expect(calculateDeductAmount(0, 'EXEMPT', 'DEFAULT', 'NORMAL')).toBe(0)
    expect(calculateDeductAmount(100, '', 'DEFAULT', 'VAT_SPECIAL')).toBeNull()
  })

  it('labels options with the deduct rate and describes the formula', () => {
    expect(getTaxRateOptionsWithFee('TECH', 'VAT_SPECIAL').map(o => o.label)).toEqual(['1%（扣 6%）', '3%（扣 8%）'])
    expect(describeDeductRate('EXEMPT', 'DEFAULT', 'NORMAL')).toBe('免税 + 3%')
    expect(describeDeductRate('6%', 'DEFAULT', 'VAT_SPECIAL')).toBe('税率 6% + 4%')
  })
})
