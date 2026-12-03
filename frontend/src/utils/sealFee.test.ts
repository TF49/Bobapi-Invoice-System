import { describe, expect, it } from 'vitest'
import { calculateSealFee, describeSealFee, isMinimumSealFee, MIN_SEAL_FEE, SEAL_FEE_RULE_TEXT } from './sealFee'
import { findSealCompany, formatSealCompany, SEAL_COMPANIES, sealCompanyRuleText } from './sealCompany'

const CULTURE = '成都毗朵文化传播有限公司'
const TECH = '成都宇联山海科技有限公司'

describe('盖章公司', () => {
  it('offers exactly the culture and tech companies', () => {
    expect(SEAL_COMPANIES.map((company) => company.name)).toEqual([CULTURE, TECH])
    expect(findSealCompany(` ${TECH} `)?.minFee).toBe(20)
    expect(findSealCompany('四川心境文化科技有限公司')).toBeUndefined()
    expect(findSealCompany('')).toBeUndefined()
    expect(formatSealCompany(null)).toBe('未指定')
    expect(formatSealCompany(CULTURE)).toBe(CULTURE)
    expect(sealCompanyRuleText(SEAL_COMPANIES[1])).toBe('起步 ¥20，文件金额 ¥1,000 以上按 2%')
  })
})

describe('文化传播公司：max(¥10, 文件金额 × 1%)', () => {
  it('charges the ¥10 starting fee below ¥1,000 (including amounts under ¥10)', () => {
    expect(calculateSealFee(5, CULTURE)).toBe(10)
    expect(calculateSealFee(100, CULTURE)).toBe(10)
    expect(calculateSealFee(999.99, CULTURE)).toBe(10)
    expect(calculateSealFee(1000, CULTURE)).toBe(10)
  })

  it('charges 1% from ¥1,000 upwards, rounded half-up to cents, without a cap', () => {
    expect(calculateSealFee(1001, CULTURE)).toBe(10.01)
    expect(calculateSealFee(1234.56, CULTURE)).toBe(12.35)
    expect(calculateSealFee(5000, CULTURE)).toBe(50)
    expect(calculateSealFee(1_000_000, CULTURE)).toBe(10_000)
  })

  it('describes which tier applies', () => {
    expect(isMinimumSealFee(800, CULTURE)).toBe(true)
    expect(isMinimumSealFee(1000, CULTURE)).toBe(false)
    expect(describeSealFee(800, CULTURE)).toBe('文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥10.00')
    expect(describeSealFee(5000, CULTURE)).toBe('文件金额 ¥5,000.00 × 1% = ¥50.00')
  })
})

describe('科技公司：max(¥20, 文件金额 × 2%)', () => {
  it('charges the ¥20 starting fee below ¥1,000', () => {
    expect(calculateSealFee(5, TECH)).toBe(20)
    expect(calculateSealFee(800, TECH)).toBe(20)
    expect(calculateSealFee(999.99, TECH)).toBe(20)
    expect(calculateSealFee(1000, TECH)).toBe(20)
  })

  it('charges 2% from ¥1,000 upwards without a cap', () => {
    expect(calculateSealFee(1001, TECH)).toBe(20.02)
    expect(calculateSealFee(1234.56, TECH)).toBe(24.69)
    expect(calculateSealFee(5000, TECH)).toBe(100)
    expect(calculateSealFee(1_000_000, TECH)).toBe(20_000)
  })

  it('describes which tier applies', () => {
    expect(isMinimumSealFee(800, TECH)).toBe(true)
    expect(describeSealFee(800, TECH)).toBe('文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥20.00')
    expect(describeSealFee(5000, SEAL_COMPANIES[1])).toBe('文件金额 ¥5,000.00 × 2% = ¥100.00')
  })
})

describe('无效输入', () => {
  it('returns null for a missing or non-positive amount, or a missing company', () => {
    expect(calculateSealFee(undefined, CULTURE)).toBeNull()
    expect(calculateSealFee(null, CULTURE)).toBeNull()
    expect(calculateSealFee(0, CULTURE)).toBeNull()
    expect(calculateSealFee(-5, TECH)).toBeNull()
    expect(calculateSealFee(5000, '')).toBeNull()
    expect(calculateSealFee(5000, undefined)).toBeNull()
    expect(describeSealFee(5000, '四川心境文化科技有限公司')).toBe('')
  })

  it('summarizes both rules', () => {
    expect(MIN_SEAL_FEE).toBe(10)
    expect(SEAL_FEE_RULE_TEXT).toBe('文化传播公司起步 ¥10、¥1,000 以上按 1%；科技公司起步 ¥20、¥1,000 以上按 2%')
  })
})
