// @vitest-environment happy-dom

import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import FeeInsightsPanel from './FeeInsightsPanel.vue'
import type { DashboardStats } from '@/api/dashboard'

const stats = {
  totalInvoices: 4,
  pendingInvoices: 0,
  completedInvoices: 4,
  totalAmount: 1200,
  userStats: [],
  taxRateStats: [
    { sellerCompany: 'DEFAULT', invoiceCategory: 'NORMAL', taxRate: 'EXEMPT', count: 1, amount: 400, deductedAmount: 12, avgFeeRate: 0.03 },
    { sellerCompany: 'DEFAULT', invoiceCategory: 'NORMAL', taxRate: '6%', count: 1, amount: 600, deductedAmount: 54, avgFeeRate: 0.09 },
    { sellerCompany: 'DEFAULT', invoiceCategory: 'VAT_SPECIAL', taxRate: '6%', count: 1, amount: 100, deductedAmount: 10, avgFeeRate: 0.1 },
    { sellerCompany: 'TECH', invoiceCategory: 'VAT_SPECIAL', taxRate: '1%', count: 1, amount: 100, deductedAmount: 6, avgFeeRate: 0.06 }
  ],
  sealServiceStats: {
    totalCount: 5, pendingCount: 1, completedCount: 2, rejectedCount: 1, cancelledCount: 1,
    sealAmountTotal: 5800, feeIncome: 70, minFeeCount: 2, rateFeeCount: 1, legacyCount: 1
  },
  feeIncomeStats: {
    invoiceFeeIncome: 82, invoiceAmount: 1200, invoiceCount: 4, effectiveFeeRate: 0.0683, sealFeeIncome: 70, totalIncome: 152
  }
} as DashboardStats

function mountPanel(value: DashboardStats | null = stats) {
  return mount(FeeInsightsPanel, { props: { stats: value }, global: { plugins: [ElementPlus] } })
}

describe('FeeInsightsPanel', () => {
  it('shows the fee income summary including seal fees', () => {
    const w = mountPanel()
    expect(w.find('[data-testid="fee-income-total"]').text()).toBe('¥152.00')
    expect(w.find('[data-testid="fee-income-invoice"]').text()).toBe('¥82.00')
    expect(w.find('[data-testid="fee-income-rate"]').text()).toBe('6.83%')
    expect(w.find('[data-testid="fee-income-seal"]').text()).toBe('¥70.00')
  })

  it('shows seal service counts, income and tier split', () => {
    const w = mountPanel()
    expect(w.find('[data-testid="seal-total-count"]').text()).toBe('5')
    expect(w.find('[data-testid="seal-fee-income"]').text()).toBe('¥70.00')
    expect(w.find('[data-testid="seal-min-fee-count"]').text()).toBe('2')
    expect(w.find('[data-testid="seal-rate-fee-count"]').text()).toBe('1')
    expect(w.text()).toContain('其中 1 单为规则调整前提交')
  })

  it('merges tax rates across channels for 全部 and filters per channel', async () => {
    const w = mountPanel()
    await flushPromises()
    const tableText = () => w.find('[data-testid="tax-rate-table"]').text()
    // 全部：6% 合并普票与专票（600 + 100 = 700，共 2 张），免税排在税率之前
    expect(tableText()).toContain('免税')
    expect(tableText().indexOf('免税')).toBeLessThan(tableText().indexOf('6%'))
    expect(tableText()).toContain('¥700.00')
    expect(w.find('[data-testid="tax-rate-total"]').text()).toContain('合计 4 张')

    const radios = w.findAll('[data-testid="tax-rate-filter"] .el-radio-button')
    await radios.find(r => r.text() === '科技公司·专票')!.find('input').setValue(true)
    await flushPromises()
    expect(tableText()).not.toContain('免税')
    expect(tableText()).toContain('1%')
    expect(w.find('[data-testid="tax-rate-total"]').text()).toBe('合计 1 张 · 开票 ¥100.00 · 扣款 ¥6.00 · 平均扣除费率 6%')
  })

  it('renders zero values when the dashboard has no new stats yet', () => {
    const w = mountPanel({ totalInvoices: 0, pendingInvoices: 0, completedInvoices: 0, totalAmount: 0, userStats: [] } as DashboardStats)
    expect(w.find('[data-testid="fee-income-total"]').text()).toBe('¥0.00')
    expect(w.find('[data-testid="seal-total-count"]').text()).toBe('0')
    expect(w.find('[data-testid="tax-rate-total"]').exists()).toBe(false)
    // 没有有效盖章工单时计费档进度条为空，而不是整条显示为「按 1% 计费」
    expect(w.find('.tier-rate').attributes('style')).toContain('width: 0%')
    expect(w.find('.tier-min').attributes('style')).toContain('width: 0%')
  })
})
