import { findSealCompany, SEAL_COMPANIES, type SealCompanyRule } from './sealCompany'

/**
 * 盖章服务费，与后端 SealCompany.calculateFee 保持一致：
 * 服务费 = max(所选公司起步价, 文件金额 × 所选公司费率)，四舍五入到分，不设上限。
 * - 成都毗朵文化传播有限公司：不足 ¥1,000 收 ¥10，¥1,000 及以上按 1%
 * - 成都宇联山海科技有限公司：不足 ¥1,000 收 ¥20，¥1,000 及以上按 2%
 */

/** 所有公司中最低的起步价，用于估算「按起步价约可盖章 N 次」 */
export const MIN_SEAL_FEE = Math.min(...SEAL_COMPANIES.map((company) => company.minFee))
/** 达到该文件金额后开始按比例计费（两家公司相同） */
export const SEAL_FEE_THRESHOLD = 1000

/** 全部公司的收费规则摘要 */
export const SEAL_FEE_RULE_TEXT = SEAL_COMPANIES
  .map((company) => `${company.label}起步 ¥${company.minFee}、¥${SEAL_FEE_THRESHOLD.toLocaleString('zh-CN')} 以上按 ${company.ratePercent}%`)
  .join('；')

type CompanyInput = SealCompanyRule | string | null | undefined

function resolveCompany(company: CompanyInput): SealCompanyRule | undefined {
  return typeof company === 'string' || company == null ? findSealCompany(company) : company
}

/** 文件金额是否有效：大于 0，最多两位小数 */
export function isValidSealAmount(amount: number | null | undefined): amount is number {
  return typeof amount === 'number' && Number.isFinite(amount) && amount > 0
}

/** 计算服务费（元）；文件金额无效或未选择盖章公司时返回 null */
export function calculateSealFee(amount: number | null | undefined, company: CompanyInput): number | null {
  const rule = resolveCompany(company)
  if (!rule || !isValidSealAmount(amount)) return null
  const cents = Math.round(amount * 100)
  const byRateCents = Math.round((cents * rule.ratePercent) / 100)
  return Math.max(rule.minFee * 100, byRateCents) / 100
}

/** 服务费是否按起步价计算 */
export function isMinimumSealFee(amount: number | null | undefined, company: CompanyInput): boolean {
  const rule = resolveCompany(company)
  return !!rule && isValidSealAmount(amount) && amount * rule.ratePercent / 100 < rule.minFee
}

const money = (value: number) => value.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** 服务费计算说明，例如「文件金额 ¥5,000.00 × 2% = ¥100.00」或「文件金额 ¥800.00 不足 ¥1,000，按起步价 ¥20.00」 */
export function describeSealFee(amount: number | null | undefined, company: CompanyInput): string {
  const rule = resolveCompany(company)
  const fee = calculateSealFee(amount, rule)
  if (!rule || fee === null || !isValidSealAmount(amount)) return ''
  return isMinimumSealFee(amount, rule)
    ? `文件金额 ¥${money(amount)} 不足 ¥${SEAL_FEE_THRESHOLD.toLocaleString('zh-CN')}，按起步价 ¥${money(fee)}`
    : `文件金额 ¥${money(amount)} × ${rule.ratePercent}% = ¥${money(fee)}`
}
