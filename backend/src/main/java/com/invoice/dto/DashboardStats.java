package com.invoice.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Dashboard 统计数据响应
 */
public record DashboardStats(
        /**
         * 总发票数
         */
        Long totalInvoices,

        /**
         * 待开票数
         */
        Long pendingInvoices,

        /**
         * 已开票数
         */
        Long completedInvoices,

        /**
         * 总开票金额（已开票）
         */
        BigDecimal totalAmount,

        /**
         * 待开票总金额
         */
        BigDecimal pendingAmount,

        /**
         * 供应商已结算金额
         */
        BigDecimal totalSettledAmount,

        /**
         * 供应商未结算金额
         */
        BigDecimal unsettledAmount,

        /**
         * 各用户统计列表
         */
        List<UserInvoiceStats> userStats,

        /**
         * 开票类目统计列表
         */
        List<InvoiceTypeStat> typeStats,

        /**
         * 企业抬头开票排行
         */
        List<CompanyStat> companyTopStats,

        /**
         * 金额区间分布统计
         */
        List<AmountRangeStat> amountRangeStats,

        /**
         * 24小时申请热度分布
         */
        List<HourStat> hourDistribution,

        /**
         * 每日综合开票走势（过去90天）
         */
        List<DailyTrendStat> dailyTrend,

        /**
         * 额度与资金池统计
         */
        QuotaPoolStat quotaPoolStats,

        /**
         * 渠道提交统计（API调用 vs 手动申请）
         */
        List<ChannelStat> channelStats,

        /**
         * 发票票种统计（普票 vs 专票）
         */
        List<CategoryStat> categoryStats,

        /**
         * 发票红冲与异常审计统计
         */
        RedFlushStat redFlushStats,

        /**
         * 开票履约服务时效统计 (SLA)
         */
        FulfillmentStat fulfillmentStats,

        /**
         * 资金池收支流动与审批统计
         */
        FundFlowStat fundFlowStats,

        /**
         * 供应商开票与结算月度对账趋势
         */
        List<SettlementTrendStat> settlementTrends,

        /**
         * 供应商出票主体公司与票种开票细分统计（普通/科技 x 普票/专票）
         */
        List<SellerCategoryStat> sellerCategoryStats,

        /**
         * 开票税率分布（出票主体 × 票种 × 税率，口径同四大通道：已开票且未红冲）
         */
        List<TaxRateStat> taxRateStats,

        /**
         * 盖章业务统计（工单数、文件金额、服务费收入、计费档占比）
         */
        SealServiceStat sealServiceStats,

        /**
         * 扣费收入汇总（开票扣费 + 盖章服务费）
         */
        FeeIncomeStat feeIncomeStats
) {

    /**
     * 向后兼容构造器（21参数版本），用于未传税率分布 / 盖章统计 / 扣费收入汇总的调用与历史测试
     */
    public DashboardStats(
            Long totalInvoices,
            Long pendingInvoices,
            Long completedInvoices,
            BigDecimal totalAmount,
            BigDecimal pendingAmount,
            BigDecimal totalSettledAmount,
            BigDecimal unsettledAmount,
            List<UserInvoiceStats> userStats,
            List<InvoiceTypeStat> typeStats,
            List<CompanyStat> companyTopStats,
            List<AmountRangeStat> amountRangeStats,
            List<HourStat> hourDistribution,
            List<DailyTrendStat> dailyTrend,
            QuotaPoolStat quotaPoolStats,
            List<ChannelStat> channelStats,
            List<CategoryStat> categoryStats,
            RedFlushStat redFlushStats,
            FulfillmentStat fulfillmentStats,
            FundFlowStat fundFlowStats,
            List<SettlementTrendStat> settlementTrends,
            List<SellerCategoryStat> sellerCategoryStats
    ) {
        this(
                totalInvoices,
                pendingInvoices,
                completedInvoices,
                totalAmount,
                pendingAmount,
                totalSettledAmount,
                unsettledAmount,
                userStats,
                typeStats,
                companyTopStats,
                amountRangeStats,
                hourDistribution,
                dailyTrend,
                quotaPoolStats,
                channelStats,
                categoryStats,
                redFlushStats,
                fulfillmentStats,
                fundFlowStats,
                settlementTrends,
                sellerCategoryStats,
                List.of(),
                SealServiceStat.empty(),
                FeeIncomeStat.empty()
        );
    }

    /**
     * 向后兼容构造器（20参数版本），用于未传 sellerCategoryStats 的调用与历史测试
     */
    public DashboardStats(
            Long totalInvoices,
            Long pendingInvoices,
            Long completedInvoices,
            BigDecimal totalAmount,
            BigDecimal pendingAmount,
            BigDecimal totalSettledAmount,
            BigDecimal unsettledAmount,
            List<UserInvoiceStats> userStats,
            List<InvoiceTypeStat> typeStats,
            List<CompanyStat> companyTopStats,
            List<AmountRangeStat> amountRangeStats,
            List<HourStat> hourDistribution,
            List<DailyTrendStat> dailyTrend,
            QuotaPoolStat quotaPoolStats,
            List<ChannelStat> channelStats,
            List<CategoryStat> categoryStats,
            RedFlushStat redFlushStats,
            FulfillmentStat fulfillmentStats,
            FundFlowStat fundFlowStats,
            List<SettlementTrendStat> settlementTrends
    ) {
        this(
                totalInvoices,
                pendingInvoices,
                completedInvoices,
                totalAmount,
                pendingAmount,
                totalSettledAmount,
                unsettledAmount,
                userStats,
                typeStats,
                companyTopStats,
                amountRangeStats,
                hourDistribution,
                dailyTrend,
                quotaPoolStats,
                channelStats,
                categoryStats,
                redFlushStats,
                fulfillmentStats,
                fundFlowStats,
                settlementTrends,
                List.of()
        );
    }

    /**
     * 向后兼容构造器（14参数版本），用于历史测试用例和扩展前的代码
     */
    public DashboardStats(
            Long totalInvoices,
            Long pendingInvoices,
            Long completedInvoices,
            BigDecimal totalAmount,
            BigDecimal pendingAmount,
            BigDecimal totalSettledAmount,
            BigDecimal unsettledAmount,
            List<UserInvoiceStats> userStats,
            List<InvoiceTypeStat> typeStats,
            List<CompanyStat> companyTopStats,
            List<AmountRangeStat> amountRangeStats,
            List<HourStat> hourDistribution,
            List<DailyTrendStat> dailyTrend,
            QuotaPoolStat quotaPoolStats
    ) {
        this(
                totalInvoices,
                pendingInvoices,
                completedInvoices,
                totalAmount,
                pendingAmount,
                totalSettledAmount,
                unsettledAmount,
                userStats,
                typeStats,
                companyTopStats,
                amountRangeStats,
                hourDistribution,
                dailyTrend,
                quotaPoolStats,
                List.of(),
                List.of(),
                new RedFlushStat(0L, BigDecimal.ZERO, 0L, 0.0),
                new FulfillmentStat(0L, 0L, 0L, 0L, 0L, 0.0, 0.0),
                new FundFlowStat(List.of(), 0L, 0L, 0L, BigDecimal.ZERO, 0.0),
                List.of()
        );
    }

    /**
     * 单个用户的发票统计
     */
    public record UserInvoiceStats(
            /**
             * 用户ID
             */
            Long userId,

            /**
             * 用户名
             */
            String username,

            /**
             * 已开票数量
             */
            Long completedCount,

            /**
             * 待开票数量
             */
            Long pendingCount,

            /**
             * 总开票金额
             */
            BigDecimal totalAmount,

            /**
             * 时间线数据（用于趋势图）
             */
            List<TimelineData> timeline
    ) {}

    /**
     * 时间线数据点
     */
    public record TimelineData(
            /**
             * 日期
             */
            LocalDate date,

            /**
             * 当日开票数量
             */
            Long count,

            /**
             * 当日开票金额
             */
            BigDecimal amount
    ) {}

    /**
     * 开票类目统计
     */
    public record InvoiceTypeStat(
            String invoiceType,
            Long count,
            BigDecimal amount
    ) {}

    /**
     * 企业抬头统计
     */
    public record CompanyStat(
            String companyName,
            Long count,
            BigDecimal amount
    ) {}

    /**
     * 金额区间统计
     */
    public record AmountRangeStat(
            String rangeLabel,
            Long minAmount,
            Long maxAmount,
            Long count,
            BigDecimal amount
    ) {}

    /**
     * 小时时段统计
     */
    public record HourStat(
            Integer hour,
            Long count
    ) {}

    /**
     * 每日综合趋势统计
     */
    public record DailyTrendStat(
            LocalDate date,
            Long completedCount,
            BigDecimal completedAmount,
            Long createdCount,
            Long pendingCount,
            Long cancelledCount
    ) {}

    /**
     * 额度与资金池统计
     */
    public record QuotaPoolStat(
            BigDecimal totalBalance,
            BigDecimal totalRecharged,
            BigDecimal totalDeducted,
            Long pendingRechargeCount
    ) {}

    /**
     * 渠道提交统计 (API自动化 vs 网页手动)
     */
    public record ChannelStat(
            String channel,
            Long count,
            BigDecimal amount
    ) {}

    /**
     * 发票票种统计 (普票 vs 专票)
     */
    public record CategoryStat(
            String category,
            Long count,
            BigDecimal amount
    ) {}

    /**
     * 发票红冲与异常审计统计
     */
    public record RedFlushStat(
            Long redFlushedCount,
            BigDecimal redFlushedAmount,
            Long pendingRedFlushCount,
            Double redFlushRate
    ) {}

    /**
     * 开票履约服务时效统计 (SLA)
     */
    public record FulfillmentStat(
            Long under30Min,
            Long under2Hour,
            Long under6Hour,
            Long under24Hour,
            Long over24Hour,
            Double avgMinutes,
            Double fastCompletionRate
    ) {}

    /**
     * 开票税率分布：某个出票主体 × 票种 × 税率下的已开票统计
     */
    public record TaxRateStat(
            String sellerCompany,       // DEFAULT / TECH
            String invoiceCategory,     // NORMAL / VAT_SPECIAL
            String taxRate,             // EXEMPT / 1% ~ 13%
            Long count,                 // 已开票张数
            BigDecimal amount,          // 已开票面金额
            BigDecimal deductedAmount,  // 实际扣款（元）
            BigDecimal avgFeeRate       // 平均扣除费率 = 实际扣款 ÷ 票面金额
    ) {}

    /**
     * 盖章业务统计。有效工单 = 待盖章 + 已交付；撤销 / 驳回的服务费已退还，不计入收入
     */
    public record SealServiceStat(
            Long totalCount,
            Long pendingCount,
            Long completedCount,
            Long rejectedCount,
            Long cancelledCount,
            BigDecimal sealAmountTotal,  // 有效工单文件金额合计（旧工单未填写，不计入）
            BigDecimal feeIncome,        // 有效工单服务费收入
            Long minFeeCount,            // 按所选盖章公司起步价计费的有效工单数（含旧工单）
            Long rateFeeCount,           // 按文件金额比例（文化传播 1% / 科技 2%）计费的有效工单数
            Long legacyCount             // 规则调整前未填写文件金额的有效工单数
    ) {
        public static SealServiceStat empty() {
            return new SealServiceStat(0L, 0L, 0L, 0L, 0L, BigDecimal.ZERO, BigDecimal.ZERO, 0L, 0L, 0L);
        }
    }

    /**
     * 扣费收入汇总：开票扣费（口径同四大通道）+ 盖章服务费
     */
    public record FeeIncomeStat(
            BigDecimal invoiceFeeIncome,     // 开票扣费合计（已开票且未红冲）
            BigDecimal invoiceAmount,        // 对应票面金额合计
            Long invoiceCount,               // 对应张数
            BigDecimal effectiveFeeRate,     // 综合扣除费率 = 开票扣费 ÷ 票面金额
            BigDecimal sealFeeIncome,        // 盖章服务费收入
            BigDecimal totalIncome           // 合计 = 开票扣费 + 盖章服务费
    ) {
        public static FeeIncomeStat empty() {
            return new FeeIncomeStat(BigDecimal.ZERO, BigDecimal.ZERO, 0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    /**
     * 资金池收支流动与审批统计
     */
    public record FundFlowStat(
            List<DailyFundFlow> dailyFlows,
            Long approvedRecharges,
            Long rejectedRecharges,
            Long pendingRecharges,
            BigDecimal approvedRechargeAmount,
            Double approvalRate
    ) {}

    /**
     * 每日资金与额度流动
     */
    public record DailyFundFlow(
            LocalDate date,
            BigDecimal rechargeAmount,
            BigDecimal deductAmount,
            BigDecimal netAmount
    ) {}

    /**
     * 供应商开票与结算月度对账趋势
     */
    public record SettlementTrendStat(
            String month,
            BigDecimal invoicedAmount,
            BigDecimal settledAmount,
            BigDecimal unsettledBalance,     // 月末累计净额 = 待付款 - 预结待抵扣（兼容旧字段）
            BigDecimal payableBalance,       // 月末累计待付款 = 各通道正数余额之和（通道预结不跨通道抵扣）
            BigDecimal preSettledBalance,    // 月末累计预结待抵扣 = 各通道负数余额绝对值之和
            java.util.Map<String, BigDecimal> settledByChannel // 当月各通道结算额，key 同 SellerCategoryStat.key
    ) {}

    /**
     * 供应商出票主体公司与发票票种细分维度统计（普通公司普票/专票、科技公司普票/专票）
     */
    public record SellerCategoryStat(
            String key,                 // 如 default_normal, default_special, tech_normal, tech_special
            String label,               // 普通公司·普票, 普通公司·专票, 科技公司·普票, 科技公司·专票
            String sellerCompany,       // DEFAULT / TECH
            String sellerCompanyName,   // 普通公司 / 科技公司
            String invoiceCategory,     // NORMAL / VAT_SPECIAL
            String categoryName,        // 普通发票 / 增值税专用发票
            BigDecimal completedAmount, // 已开票面金额
            Long completedCount,        // 已开票单数
            BigDecimal deductedQuota,   // 实际扣除金额（元）
            BigDecimal feeRate,         // 平均扣除费率 = 已扣金额 ÷ 已开票面金额（无数据时为通道加点 0.03/0.04/0.04/0.05）
            Double amountRatio,         // 占已开总额百分比 (0.0 - 100.0)
            BigDecimal settledAmount,   // 该通道累计已结算金额
            BigDecimal unsettledAmount  // 该通道未结金额 = 已开票面金额 - 已结算（可为负，表示预结待抵扣）
    ) {}
}
