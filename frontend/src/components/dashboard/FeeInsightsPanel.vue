<template>
  <section class="fee-insights" data-testid="fee-insights">
    <div class="insight-grid">
      <!-- 扣费收入汇总 -->
      <article class="insight-card" data-testid="fee-income-card">
        <header class="insight-head">
          <span class="insight-icon"><Money /></span>
          <div>
            <h3>扣费收入汇总</h3>
            <p>已开票且未红冲的开票扣费 + 有效盖章工单服务费</p>
          </div>
        </header>
        <div class="income-total">
          <span class="income-label">合计收入</span>
          <strong data-testid="fee-income-total">¥{{ money(fee.totalIncome) }}</strong>
        </div>
        <dl class="metric-list">
          <div>
            <dt>开票扣费</dt>
            <dd data-testid="fee-income-invoice">¥{{ money(fee.invoiceFeeIncome) }}</dd>
          </div>
          <div>
            <dt>对应开票金额</dt>
            <dd>¥{{ money(fee.invoiceAmount) }}（{{ fee.invoiceCount }} 张）</dd>
          </div>
          <div>
            <dt>综合扣除费率</dt>
            <dd data-testid="fee-income-rate">{{ percent(fee.effectiveFeeRate) }}</dd>
          </div>
          <div>
            <dt>盖章服务费</dt>
            <dd data-testid="fee-income-seal">¥{{ money(fee.sealFeeIncome) }}</dd>
          </div>
        </dl>
        <p class="insight-note">综合扣除费率 = 开票扣费 ÷ 开票金额；扣除费率 = 税率 + 加点（普通普票 3%、普通专票 4%、科技普票 4%、科技专票 5%）</p>
      </article>

      <!-- 盖章业务统计 -->
      <article class="insight-card" data-testid="seal-service-card">
        <header class="insight-head">
          <span class="insight-icon warm"><Stamp /></span>
          <div>
            <h3>盖章业务统计</h3>
            <p>服务费 = max(起步价, 文件金额 × 费率)：文化传播公司 ¥10 / 1%，科技公司 ¥20 / 2%；撤销 / 驳回的服务费已退还，不计入收入</p>
          </div>
        </header>
        <div class="seal-counts">
          <div><span>工单总数</span><strong data-testid="seal-total-count">{{ seal.totalCount }}</strong></div>
          <div><span>待盖章</span><strong class="text-warning">{{ seal.pendingCount }}</strong></div>
          <div><span>已交付</span><strong class="text-success">{{ seal.completedCount }}</strong></div>
          <div><span>已撤销 / 驳回</span><strong class="text-muted">{{ seal.cancelledCount + seal.rejectedCount }}</strong></div>
        </div>
        <dl class="metric-list">
          <div>
            <dt>服务费收入</dt>
            <dd data-testid="seal-fee-income">¥{{ money(seal.feeIncome) }}</dd>
          </div>
          <div>
            <dt>文件金额合计</dt>
            <dd>¥{{ money(seal.sealAmountTotal) }}</dd>
          </div>
        </dl>
        <div class="tier-bar" :aria-label="`起步价 ${seal.minFeeCount} 单，按比例计费 ${seal.rateFeeCount} 单`">
          <div class="tier-bar-track">
            <span class="tier-min" :style="{ width: `${minFeeShare}%` }" />
            <span class="tier-rate" :style="{ width: `${rateFeeShare}%` }" />
          </div>
          <div class="tier-legend">
            <span><i class="dot dot-min" />按起步价：<strong data-testid="seal-min-fee-count">{{ seal.minFeeCount }}</strong> 单（{{ minFeeShare.toFixed(0) }}%）</span>
            <span><i class="dot dot-rate" />按比例计费：<strong data-testid="seal-rate-fee-count">{{ seal.rateFeeCount }}</strong> 单（{{ rateFeeShare.toFixed(0) }}%）</span>
          </div>
          <p v-if="seal.legacyCount > 0" class="insight-note">其中 {{ seal.legacyCount }} 单为规则调整前提交（未填文件金额，固定 ¥10）</p>
        </div>
      </article>
    </div>

    <!-- 开票税率分布 -->
    <article class="insight-card tax-rate-card" data-testid="tax-rate-card">
      <header class="insight-head with-filter">
        <div class="insight-head-main">
          <span class="insight-icon"><Tickets /></span>
          <div>
            <h3>开票税率分布</h3>
            <p>已开票且未红冲，按税率统计张数、开票金额与实际扣款</p>
          </div>
        </div>
        <el-radio-group v-model="channel" size="small" data-testid="tax-rate-filter">
          <el-radio-button v-for="option in CHANNELS" :key="option.value" :value="option.value">{{ option.label }}</el-radio-button>
        </el-radio-group>
      </header>
      <el-table :data="rows" size="small" class="tax-rate-table" empty-text="暂无已开票数据" data-testid="tax-rate-table">
        <el-table-column label="税率" width="90">
          <template #default="{ row }"><strong>{{ formatTaxRate(row.taxRate) }}</strong></template>
        </el-table-column>
        <el-table-column label="张数" width="80" align="right" prop="count" />
        <el-table-column label="开票金额" min-width="130" align="right">
          <template #default="{ row }">¥{{ money(row.amount) }}</template>
        </el-table-column>
        <el-table-column label="金额占比" min-width="150">
          <template #default="{ row }">
            <div class="share-cell">
              <span class="share-track"><span class="share-fill" :style="{ width: `${share(row.amount)}%` }" /></span>
              <span class="share-text">{{ share(row.amount).toFixed(1) }}%</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="实际扣款" min-width="120" align="right">
          <template #default="{ row }">¥{{ money(row.deductedAmount) }}</template>
        </el-table-column>
        <el-table-column label="平均扣除费率" width="120" align="right">
          <template #default="{ row }">{{ percent(row.avgFeeRate) }}</template>
        </el-table-column>
      </el-table>
      <div v-if="rows.length" class="tax-rate-total" data-testid="tax-rate-total">
        合计 {{ totals.count }} 张 · 开票 ¥{{ money(totals.amount) }} · 扣款 ¥{{ money(totals.deducted) }} · 平均扣除费率 {{ percent(totals.amount ? totals.deducted / totals.amount : 0) }}
      </div>
    </article>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { Money, Stamp, Tickets } from '@element-plus/icons-vue'
import type { DashboardStats, FeeIncomeStat, SealServiceStat, TaxRateStat } from '@/api/dashboard'
import { formatTaxRate, getTaxRatePercent } from '@/utils/taxRate'

const props = defineProps<{ stats: DashboardStats | null }>()

const CHANNELS = [
  { label: '全部', value: 'ALL' },
  { label: '普通公司·普票', value: 'DEFAULT:NORMAL' },
  { label: '普通公司·专票', value: 'DEFAULT:VAT_SPECIAL' },
  { label: '科技公司·普票', value: 'TECH:NORMAL' },
  { label: '科技公司·专票', value: 'TECH:VAT_SPECIAL' }
] as const

const channel = ref<(typeof CHANNELS)[number]['value']>('ALL')

const EMPTY_FEE: FeeIncomeStat = { invoiceFeeIncome: 0, invoiceAmount: 0, invoiceCount: 0, effectiveFeeRate: 0, sealFeeIncome: 0, totalIncome: 0 }
const EMPTY_SEAL: SealServiceStat = {
  totalCount: 0, pendingCount: 0, completedCount: 0, rejectedCount: 0, cancelledCount: 0,
  sealAmountTotal: 0, feeIncome: 0, minFeeCount: 0, rateFeeCount: 0, legacyCount: 0
}

const fee = computed(() => props.stats?.feeIncomeStats ?? EMPTY_FEE)
const seal = computed(() => props.stats?.sealServiceStats ?? EMPTY_SEAL)
const effectiveSealCount = computed(() => seal.value.minFeeCount + seal.value.rateFeeCount)
const minFeeShare = computed(() => effectiveSealCount.value ? (seal.value.minFeeCount / effectiveSealCount.value) * 100 : 0)
/** 没有有效工单时两档都为 0，进度条显示为空 */
const rateFeeShare = computed(() => effectiveSealCount.value ? 100 - minFeeShare.value : 0)

/** 选中「全部」时把同一税率在各通道的数据合并 */
const rows = computed<TaxRateStat[]>(() => {
  const source = props.stats?.taxRateStats ?? []
  const filtered = channel.value === 'ALL'
    ? source
    : source.filter(row => `${row.sellerCompany}:${row.invoiceCategory}` === channel.value)
  const merged = new Map<string, TaxRateStat>()
  for (const row of filtered) {
    const key = row.taxRate || 'EXEMPT'
    const current = merged.get(key)
    if (!current) {
      merged.set(key, { ...row, taxRate: key, count: Number(row.count), amount: Number(row.amount), deductedAmount: Number(row.deductedAmount) })
    } else {
      current.count += Number(row.count)
      current.amount += Number(row.amount)
      current.deductedAmount += Number(row.deductedAmount)
    }
  }
  return Array.from(merged.values())
    .map(row => ({ ...row, avgFeeRate: row.amount ? row.deductedAmount / row.amount : 0 }))
    .sort((a, b) => (getTaxRatePercent(a.taxRate) ?? 99) - (getTaxRatePercent(b.taxRate) ?? 99))
})

const totals = computed(() => rows.value.reduce(
  (sum, row) => ({ count: sum.count + row.count, amount: sum.amount + row.amount, deducted: sum.deducted + row.deductedAmount }),
  { count: 0, amount: 0, deducted: 0 }
))

const share = (amount: number) => totals.value.amount ? (Number(amount) / totals.value.amount) * 100 : 0
const money = (value?: number | null) => Number(value || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const percent = (value?: number | null) => `${(Number(value || 0) * 100).toFixed(2).replace(/\.?0+$/, '')}%`
</script>

<style scoped>
.fee-insights {
  display: flex;
  flex-direction: column;
  gap: 20px;
  margin-bottom: 20px;
}

.insight-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
}

.insight-card {
  padding: 18px 20px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  background: var(--el-bg-color);
  min-width: 0;
}

.insight-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  margin-bottom: 14px;
}

.insight-head.with-filter {
  justify-content: space-between;
  flex-wrap: wrap;
}

.insight-head-main {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}

.insight-head h3 {
  margin: 0 0 4px;
  font-size: 16px;
  color: var(--el-text-color-primary);
}

.insight-head p {
  margin: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.insight-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  flex-shrink: 0;
  border-radius: 8px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.insight-icon.warm {
  color: var(--el-color-warning);
  background: var(--el-color-warning-light-9);
}

.insight-icon :deep(svg) {
  width: 18px;
  height: 18px;
}

.income-total {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 12px;
}

.income-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.income-total strong {
  font-size: 28px;
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);
}

.metric-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 16px;
  margin: 0;
}

.metric-list div {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}

.metric-list dt {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.metric-list dd {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);
}

.insight-note {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.seal-counts {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 12px;
}

.seal-counts div {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.seal-counts span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.seal-counts strong {
  font-size: 20px;
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);
}

.text-warning { color: var(--el-color-warning) !important; }
.text-success { color: var(--el-color-success) !important; }
.text-muted { color: var(--el-text-color-secondary) !important; }

.tier-bar {
  margin-top: 12px;
}

.tier-bar-track {
  display: flex;
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--el-fill-color);
}

.tier-min { background: var(--el-color-primary); }
.tier-rate { background: var(--el-color-warning); }

.tier-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-right: 4px;
  border-radius: 50%;
}

.dot-min { background: var(--el-color-primary); }
.dot-rate { background: var(--el-color-warning); }

.tax-rate-table :deep(.cell) {
  font-variant-numeric: tabular-nums;
}

.share-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.share-track {
  flex: 1;
  height: 6px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--el-fill-color);
}

.share-fill {
  display: block;
  height: 100%;
  background: var(--el-color-primary);
}

.share-text {
  width: 48px;
  text-align: right;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tax-rate-total {
  margin-top: 10px;
  font-size: 13px;
  color: var(--el-text-color-regular);
  font-variant-numeric: tabular-nums;
}

@media (max-width: 992px) {
  .insight-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 640px) {
  .seal-counts,
  .metric-list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
