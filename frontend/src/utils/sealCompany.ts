/**
 * 可选的盖章公司（全称）及服务费标准，与后端 SealCompany 枚举保持一致：
 * 服务费 = max(起步价, 文件金额 × 费率)，两家公司都在文件金额 ¥1,000 处衔接。
 */
export interface SealCompanyRule {
  /** 公司全称，即提交给后端的 sealCompany 值 */
  name: string
  /** 规则说明里的简称 */
  label: string
  /** 起步价（元），文件金额不足 ¥1,000 时收取 */
  minFee: number
  /** 文件金额 ¥1,000 及以上时的费率（百分比） */
  ratePercent: number
}

export const SEAL_COMPANIES: readonly SealCompanyRule[] = [
  { name: '成都毗朵文化传播有限公司', label: '文化传播公司', minFee: 10, ratePercent: 1 },
  { name: '成都宇联山海科技有限公司', label: '科技公司', minFee: 20, ratePercent: 2 }
]

/**
 * V39 之前的工单没有盖章公司，当时统一按 ¥10 / 1% 计费，用该规则解释历史服务费
 */
export const LEGACY_SEAL_COMPANY = SEAL_COMPANIES[0]

/** 按全称查找盖章公司；为空或不在可选范围内返回 undefined */
export function findSealCompany(name: string | null | undefined): SealCompanyRule | undefined {
  const trimmed = name?.trim()
  return trimmed ? SEAL_COMPANIES.find((company) => company.name === trimmed) : undefined
}

/** 列表展示用：历史记录未指定时显示占位 */
export function formatSealCompany(name: string | null | undefined): string {
  return name && name.trim() ? name : '未指定'
}

/** 单家公司的收费规则，例如「起步 ¥10，文件金额 ¥1,000 以上按 1%」 */
export function sealCompanyRuleText(company: SealCompanyRule): string {
  const threshold = (company.minFee * 100) / company.ratePercent
  return `起步 ¥${company.minFee}，文件金额 ¥${threshold.toLocaleString('zh-CN')} 以上按 ${company.ratePercent}%`
}
