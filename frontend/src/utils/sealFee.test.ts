import { describe, expect, it } from 'vitest'
import { calculateSealFee, describeSealFee, isMinimumSealFee, SEAL_FEE_RULE_TEXT } from './sealFee'

describe('seal fee = max(¥10, 文件金额 × 1%)', () => {
  it('charges the ¥10 starting fee below ¥1,000 (including amounts under ¥10)', () => {
    expect(calculateSealFee(5)).toBe(10)
    expect(calculateSealFee(100)).toBe(10)
    expect(calculateSealFee(999.99)).toBe(10)
    expect(calculateSealFee(1000)).toBe(10)
  })

  it('charges 1% from ¥1,000 upwards, rounded half-up to cents, without a cap', () => {
    expect(calculateSealFee(1001)).toBe(10.01)
    expect(calculateSealFee(1234.56)).toBe(12.35)
    expect(calculateSealFee(5000)).toBe(50)
    expect(calculateSealFee(1_000_000)).toBe(10_000)
  })

  it('returns null for a missing or non-positive amount', () => {
    expect(calculateSealFee(undefined)).toBeNull()
    expect(calculateSealFee(null)).toBeNull()
    expect(calculateSealFee(0)).toBeNull()
    expect(calculateSealFee(-5)).toBeNull()
  })

  it('describes which tier applies', () => {
    expect(isMinimumSealFee(800)).toBe(true)
    expect(isMinimumSealFee(1000)).toBe(false)
    expect(describeSealFee(800)).toBe('文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥10.00')
    expect(describeSealFee(5000)).toBe('文件金额 ¥5,000.00 × 1% = ¥50.00')
    expect(SEAL_FEE_RULE_TEXT).toBe('起步 ¥10，文件金额 ¥1,000 以上按 1%')
  })
})
