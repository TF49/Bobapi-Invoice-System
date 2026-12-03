/**
 * 税率 / 是否免税：EXEMPT-免税，或 1%~13% 的整数税率。
 * 可选范围由「出票主体 + 发票票种」共同决定，与后端 InvoiceService.validateTaxRate 保持一致：
 * - 普通公司（DEFAULT）普票：免税、6%~13%
 * - 普通公司（DEFAULT）专票：6%~13%
 * - 科技公司（TECH）普票：免税、1%~5%
 * - 科技公司（TECH）专票：1%、3%
 * 专票不支持免税，必须选择税率。
 */
export type TaxRate = string

export const DEFAULT_TAX_RATE = 'EXEMPT'

export const MIN_TAX_RATE_PERCENT = 1
export const MAX_TAX_RATE_PERCENT = 13

export const VAT_SPECIAL_TAX_RATE_REQUIRED_ERROR = '专票必须选择税率，不支持免税'

type TaxRateOption = { label: string; value: TaxRate }

const percentRange = (from: number, to: number): TaxRate[] =>
  Array.from({ length: to - from + 1 }, (_, index) => `${from + index}%`)

const EXEMPT_OPTION: TaxRateOption = { label: '免税', value: DEFAULT_TAX_RATE }

/** 全部税率选项：免税、1%~13% */
export const TAX_RATE_OPTIONS: ReadonlyArray<TaxRateOption> = [
  EXEMPT_OPTION,
  ...percentRange(MIN_TAX_RATE_PERCENT, MAX_TAX_RATE_PERCENT).map(value => ({ label: value, value }))
]

const isTech = (sellerCompany?: string | null) => sellerCompany === 'TECH'
const isVatSpecial = (invoiceCategory?: string | null) => invoiceCategory === 'VAT_SPECIAL'

/** 当前主体 + 票种下的可选税率 */
export function getAllowedTaxRates(sellerCompany?: string | null, invoiceCategory?: string | null): TaxRate[] {
  const rates = isTech(sellerCompany)
    ? (isVatSpecial(invoiceCategory) ? ['1%', '3%'] : percentRange(1, 5))
    : percentRange(6, 13)
  return isVatSpecial(invoiceCategory) ? rates : [DEFAULT_TAX_RATE, ...rates]
}

/** 税率列表描述：连续区间写作「6%~13%」，不连续时逐个列出「1%、3%」 */
function formatRateList(rates: TaxRate[]): string {
  const percents = rates.map(rate => Number(rate.replace('%', '')))
  const contiguous = percents.length > 2 && percents.every((p, i) => i === 0 || p === percents[i - 1] + 1)
  return contiguous ? `${rates[0]}~${rates[rates.length - 1]}` : rates.join('、')
}

export function getTaxRateOptions(sellerCompany?: string | null, invoiceCategory?: string | null): ReadonlyArray<TaxRateOption> {
  return getAllowedTaxRates(sellerCompany, invoiceCategory).map(value => ({ label: formatTaxRate(value), value }))
}

/** 主体 + 票种的可选范围描述，例如「普通公司普票仅支持免税、6%~13%」 */
export function describeAllowedTaxRates(sellerCompany?: string | null, invoiceCategory?: string | null): string {
  const seller = isTech(sellerCompany) ? '科技公司' : '普通公司'
  const category = isVatSpecial(invoiceCategory) ? '专票' : '普票'
  const range = formatRateList(getAllowedTaxRates(sellerCompany, invoiceCategory).filter(rate => rate !== DEFAULT_TAX_RATE))
  return `${seller}${category}仅支持${isVatSpecial(invoiceCategory) ? ' ' : '免税、'}${range}`
}

export function isTaxRateAllowed(
  taxRate: string | null | undefined,
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): boolean {
  const normalized = normalizeTaxRate(taxRate)
  return normalized !== null && getAllowedTaxRates(sellerCompany, invoiceCategory).includes(normalized)
}

/** 校验税率，返回错误信息或 null */
export function validateTaxRateFor(
  taxRate: string | null | undefined,
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): string | null {
  const normalized = normalizeTaxRate(taxRate)
  if (normalized === null) return '税率必须为免税或 1%~13% 的整数税率'
  if (isVatSpecial(invoiceCategory) && normalized === DEFAULT_TAX_RATE) return VAT_SPECIAL_TAX_RATE_REQUIRED_ERROR
  if (!getAllowedTaxRates(sellerCompany, invoiceCategory).includes(normalized)) {
    return describeAllowedTaxRates(sellerCompany, invoiceCategory)
  }
  return null
}

/**
 * 切换出票主体 / 票种时修正税率：当前税率仍可选则保留；
 * 否则普票回落为免税，专票清空（必须由用户重新选择）
 */
export function coerceTaxRate(
  taxRate: string | null | undefined,
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): TaxRate {
  const normalized = taxRate ? normalizeTaxRate(taxRate) : null
  if (normalized && getAllowedTaxRates(sellerCompany, invoiceCategory).includes(normalized)) {
    return normalized
  }
  return isVatSpecial(invoiceCategory) ? '' : DEFAULT_TAX_RATE
}

/** 展示用：EXEMPT / 空值显示为「免税」，其余原样显示 */
export function formatTaxRate(taxRate?: string | null): string {
  if (!taxRate || taxRate === 'EXEMPT') return '免税'
  return taxRate
}

/**
 * 扣费加点（百分点），与后端 InvoiceService.feeMarkupPercent 保持一致：
 * 普通公司普票 +3，普通公司专票 +4，科技公司普票 +4，科技公司专票 +5
 */
export function getFeeMarkupPercent(sellerCompany?: string | null, invoiceCategory?: string | null): number {
  if (isTech(sellerCompany)) return isVatSpecial(invoiceCategory) ? 5 : 4
  return isVatSpecial(invoiceCategory) ? 4 : 3
}

/** 税率百分数：免税 / 空值记为 0，无法识别时返回 null */
export function getTaxRatePercent(taxRate?: string | null): number | null {
  const normalized = normalizeTaxRate(taxRate)
  if (normalized === null) return null
  return normalized === DEFAULT_TAX_RATE ? 0 : Number(normalized.replace('%', ''))
}

/** 扣除费率百分数 = 税率 + 加点（免税按 0% 计）；税率未选或无法识别时返回 null */
export function getDeductRatePercent(
  taxRate: string | null | undefined,
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): number | null {
  if (!taxRate) return null
  const taxPercent = getTaxRatePercent(taxRate)
  return taxPercent === null ? null : taxPercent + getFeeMarkupPercent(sellerCompany, invoiceCategory)
}

/** 单张发票扣除金额（元）= 开票金额 × 扣除费率，四舍五入到分，最低 ¥0.01；税率未选时返回 null */
export function calculateDeductAmount(
  amount: number,
  taxRate: string | null | undefined,
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): number | null {
  const percent = getDeductRatePercent(taxRate, sellerCompany, invoiceCategory)
  if (percent === null) return null
  // 以「分」为单位整数运算，避免浮点误差（如 20.5 × 3% = 0.615 应进位为 0.62）
  const cents = Math.round((Number(amount) || 0) * 100)
  if (cents <= 0) return 0
  return Math.max(1, Math.round(cents * percent / 100)) / 100
}

/** 扣费公式说明，例如「税率 6% + 3%」「免税 + 3%」 */
export function describeDeductRate(
  taxRate: string | null | undefined,
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): string {
  const taxPercent = getTaxRatePercent(taxRate)
  const markup = getFeeMarkupPercent(sellerCompany, invoiceCategory)
  return `${!taxPercent ? '免税' : `税率 ${taxPercent}%`} + ${markup}%`
}

/** 下拉选项：在税率后标注扣除费率，例如「免税（扣 3%）」「6%（扣 9%）」 */
export function getTaxRateOptionsWithFee(
  sellerCompany?: string | null,
  invoiceCategory?: string | null
): ReadonlyArray<TaxRateOption> {
  return getTaxRateOptions(sellerCompany, invoiceCategory).map(option => ({
    ...option,
    label: `${option.label}（扣 ${getDeductRatePercent(option.value, sellerCompany, invoiceCategory)}%）`
  }))
}

/** 可选税率范围的简短描述，例如「免税、6%~13%」「6%~13%」「1%、3%」 */
export function describeTaxRateRange(sellerCompany?: string | null, invoiceCategory?: string | null): string {
  const rates = getAllowedTaxRates(sellerCompany, invoiceCategory)
  const range = formatRateList(rates.filter(rate => rate !== DEFAULT_TAX_RATE))
  return rates.includes(DEFAULT_TAX_RATE) ? `免税、${range}` : range
}

/**
 * 标准化税率：空值默认 EXEMPT（免税），支持 免税 / 7 / 0.07 / 7% / 全角％ 等写法；
 * 只接受 1%~13% 的整数税率，无法识别时返回 null
 */
export function normalizeTaxRate(value?: string | null): TaxRate | null {
  if (!value || !value.trim()) {
    return DEFAULT_TAX_RATE
  }
  const trimmed = value.trim().replace(/％/g, '%').replace(/\s+/g, '').toUpperCase()
  if (trimmed === '免税' || trimmed === 'EXEMPT') return DEFAULT_TAX_RATE
  const match = /^(\d+(?:\.\d+)?)(%)?$/.exec(trimmed)
  if (!match) return null
  const numeric = Number(match[1])
  // 带 % 或 ≥1 视为百分数；小于 1 的小数视为比例（0.07 → 7%）
  const percent = match[2] || numeric >= 1 ? numeric : Math.round(numeric * 10000) / 100
  if (!Number.isInteger(percent) || percent < MIN_TAX_RATE_PERCENT || percent > MAX_TAX_RATE_PERCENT) {
    return null
  }
  return `${percent}%`
}
