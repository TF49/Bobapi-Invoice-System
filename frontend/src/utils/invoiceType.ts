/**
 * 开票类目常量与工具
 *
 * 开票类目支持「下拉选择常用类目」与「手动输入自定义类目」两种方式，
 * 默认为技术服务费；非技术服务费的类目在列表中会标红提示。
 */
export const DEFAULT_INVOICE_TYPE = '技术服务费'

/** 常用开票类目（下拉可选；用户也可手动输入其他类目） */
export const PRESET_INVOICE_TYPES = [
  '技术服务费',
  'AI订阅服务费',
  '计算服务费',
  '研发和技术服务',
  '信息系统服务',
  'AI算力',
  '网络技术服务',
  '资料打印服务费'
] as const

/** 开票类目最大长度（与后端 invoice.invoice_type VARCHAR(100) 对齐） */
export const MAX_INVOICE_TYPE_LENGTH = 100

/** 是否为默认开票类目（空值视为默认，与后端默认值一致） */
export function isDefaultInvoiceType(value?: string | null): boolean {
  return (value?.trim() || DEFAULT_INVOICE_TYPE) === DEFAULT_INVOICE_TYPE
}

/**
 * el-autocomplete 的候选项查询：
 * - 输入为空或正好是某个常用类目时，展示全部常用类目，方便直接切换；
 * - 否则按关键字过滤常用类目；无匹配时不展示下拉，输入内容即为自定义类目。
 */
export function queryInvoiceTypeSuggestions(
  query: string,
  callback: (items: Array<{ value: string }>) => void
): void {
  const keyword = (query || '').trim()
  const all = PRESET_INVOICE_TYPES.map(value => ({ value }))
  if (!keyword || (PRESET_INVOICE_TYPES as readonly string[]).includes(keyword)) {
    callback(all)
    return
  }
  callback(all.filter(item => item.value.includes(keyword)))
}
