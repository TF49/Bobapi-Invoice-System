/**
 * 盖章服务费，与后端 UserSealQuotaService.calculateSealFee 保持一致：
 * 服务费 = max(¥10, 文件金额 × 1%)，四舍五入到分，不设上限。
 * - 文件金额不足 ¥1,000（含不足 ¥10）：统一 ¥10
 * - 文件金额 ¥1,000 及以上：文件金额 × 1%（¥1,000 恰好 ¥10，两档无缝衔接）
 */
export const MIN_SEAL_FEE = 10
export const SEAL_FEE_RATE_PERCENT = 1
/** 达到该文件金额后开始按 1% 计费 */
export const SEAL_FEE_THRESHOLD = (MIN_SEAL_FEE * 100) / SEAL_FEE_RATE_PERCENT

export const SEAL_FEE_RULE_TEXT = `起步 ¥${MIN_SEAL_FEE}，文件金额 ¥${SEAL_FEE_THRESHOLD.toLocaleString('zh-CN')} 以上按 ${SEAL_FEE_RATE_PERCENT}%`

/** 文件金额是否有效：大于 0，最多两位小数 */
export function isValidSealAmount(amount: number | null | undefined): amount is number {
  return typeof amount === 'number' && Number.isFinite(amount) && amount > 0
}

/** 计算服务费（元）；文件金额无效时返回 null */
export function calculateSealFee(amount: number | null | undefined): number | null {
  if (!isValidSealAmount(amount)) return null
  const cents = Math.round(amount * 100)
  const byRateCents = Math.round((cents * SEAL_FEE_RATE_PERCENT) / 100)
  return Math.max(MIN_SEAL_FEE * 100, byRateCents) / 100
}

/** 服务费是否按起步价计算 */
export function isMinimumSealFee(amount: number | null | undefined): boolean {
  return isValidSealAmount(amount) && amount * SEAL_FEE_RATE_PERCENT / 100 < MIN_SEAL_FEE
}

const money = (value: number) => value.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** 服务费计算说明，例如「文件金额 ¥5,000.00 × 1% = ¥50.00」或「文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥10.00」 */
export function describeSealFee(amount: number | null | undefined): string {
  const fee = calculateSealFee(amount)
  if (fee === null || !isValidSealAmount(amount)) return ''
  return isMinimumSealFee(amount)
    ? `文件金额 ¥${money(amount)} 不足 ¥${SEAL_FEE_THRESHOLD.toLocaleString('zh-CN')}，按起步价 ¥${money(fee)}`
    : `文件金额 ¥${money(amount)} × ${SEAL_FEE_RATE_PERCENT}% = ¥${money(fee)}`
}
