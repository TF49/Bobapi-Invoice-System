import request from '@/utils/request'

export interface TimelineData {
  date: string
  count: number
  amount: number
}

export interface UserInvoiceStats {
  userId: number
  username: string
  completedCount: number
  pendingCount: number
  totalAmount: number
  timeline: TimelineData[]
}

export interface InvoiceTypeStat {
  invoiceType: string
  count: number
  amount: number
}

export interface CompanyStat {
  companyName: string
  count: number
  amount: number
}

export interface AmountRangeStat {
  rangeLabel: string
  minAmount: number
  maxAmount: number | null
  count: number
  amount: number
}

export interface HourStat {
  hour: number
  count: number
}

export interface DailyTrendStat {
  date: string
  completedCount: number
  completedAmount: number
  createdCount: number
  pendingCount?: number
  cancelledCount?: number
}

export interface QuotaPoolStat {
  totalBalance: number
  totalRecharged: number
  totalDeducted: number
  pendingRechargeCount: number
}

export interface ChannelStat {
  channel: string
  count: number
  amount: number
}

export interface CategoryStat {
  category: string
  count: number
  amount: number
}

export interface RedFlushStat {
  redFlushedCount: number
  redFlushedAmount: number
  pendingRedFlushCount: number
  redFlushRate: number
}

export interface FulfillmentStat {
  under30Min: number
  under2Hour: number
  under6Hour: number
  under24Hour: number
  over24Hour: number
  avgMinutes: number
  fastCompletionRate: number
}

export interface DailyFundFlow {
  date: string
  rechargeAmount: number
  deductAmount: number
  netAmount: number
}

export interface FundFlowStat {
  dailyFlows: DailyFundFlow[]
  approvedRecharges: number
  rejectedRecharges: number
  pendingRecharges: number
  approvedRechargeAmount: number
  approvalRate: number
}

export interface SettlementTrendStat {
  month: string
  invoicedAmount: number
  settledAmount: number
  /** 月末累计净额 = 待付款 - 预结待抵扣（兼容旧字段） */
  unsettledBalance: number
  /** 月末累计待付款 = 各通道正数余额之和 */
  payableBalance?: number
  /** 月末累计预结待抵扣 = 各通道负数余额绝对值之和 */
  preSettledBalance?: number
  /** 当月各通道结算额，key 同 SellerCategoryStat.key */
  settledByChannel?: Record<string, number>
}

export interface SellerCategoryStat {
  key: string
  label: string
  sellerCompany: string
  sellerCompanyName: string
  invoiceCategory: string
  categoryName: string
  completedAmount: number
  completedCount: number
  deductedQuota: number
  feeRate: number
  amountRatio: number
  /** 该通道累计已结算金额 */
  settledAmount?: number
  /** 该通道未结金额（已开票面 - 已结算），负数表示预结待抵扣 */
  unsettledAmount?: number
}

/** 开票税率分布（出票主体 × 票种 × 税率，已开票且未红冲） */
export interface TaxRateStat {
  sellerCompany: string
  invoiceCategory: string
  taxRate: string
  count: number
  amount: number
  deductedAmount: number
  avgFeeRate: number
}

/** 盖章业务统计；有效工单 = 待盖章 + 已交付 */
export interface SealServiceStat {
  totalCount: number
  pendingCount: number
  completedCount: number
  rejectedCount: number
  cancelledCount: number
  sealAmountTotal: number
  feeIncome: number
  minFeeCount: number
  rateFeeCount: number
  legacyCount: number
}

/** 扣费收入汇总：开票扣费 + 盖章服务费 */
export interface FeeIncomeStat {
  invoiceFeeIncome: number
  invoiceAmount: number
  invoiceCount: number
  effectiveFeeRate: number
  sealFeeIncome: number
  totalIncome: number
}

export interface DashboardStats {
  totalInvoices: number
  pendingInvoices: number
  completedInvoices: number
  totalAmount: number
  pendingAmount?: number
  totalSettledAmount?: number
  unsettledAmount?: number
  userStats: UserInvoiceStats[]
  typeStats?: InvoiceTypeStat[]
  companyTopStats?: CompanyStat[]
  amountRangeStats?: AmountRangeStat[]
  hourDistribution?: HourStat[]
  dailyTrend?: DailyTrendStat[]
  quotaPoolStats?: QuotaPoolStat
  channelStats?: ChannelStat[]
  categoryStats?: CategoryStat[]
  redFlushStats?: RedFlushStat
  fulfillmentStats?: FulfillmentStat
  fundFlowStats?: FundFlowStat
  settlementTrends?: SettlementTrendStat[]
  sellerCategoryStats?: SellerCategoryStat[]
  taxRateStats?: TaxRateStat[]
  sealServiceStats?: SealServiceStat
  feeIncomeStats?: FeeIncomeStat
}

export const dashboardApi = {
  getStats() {
    return request.get<any, DashboardStats>('/invoices/admin/dashboard')
  }
}
