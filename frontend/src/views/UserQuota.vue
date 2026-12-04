<template>
  <div class="workspace-shell">
    <AppHeader title="我的余额" />

    <main class="workspace-content">
      <AnimatedContent tag="section" class="stats-grid quota-stats-grid" :distance="10">
        <!-- === 第一行：开票额度系列 === -->
        <SpotlightCard class="stat-card balance-card stat-card-featured">
          <div class="stat-card-content">
            <span class="stat-icon success"><Wallet /></span>
            <div class="stat-copy">
              <span class="stat-label">开票钱包余额</span>
              <strong class="stat-value quota-stat">
                <CountUp :value="quota.balance" :decimals="2" prefix="¥" />
              </strong>
            </div>
            <p class="stat-note">可用于开票的剩余余额</p>
          </div>
          <el-button
            type="primary"
            size="small"
            :icon="Plus"
            class="balance-recharge-btn"
            @click="showRechargeDialog = true"
          >
            快速充值
          </el-button>
        </SpotlightCard>

        <SpotlightCard class="stat-card">
          <div class="stat-card-content">
            <span class="stat-icon neutral"><Coin /></span>
            <div class="stat-copy">
              <span class="stat-label">开票累计充值</span>
              <strong class="stat-value">
                <CountUp :value="quota.totalRecharged" :decimals="2" prefix="¥" />
              </strong>
            </div>
            <p class="stat-note">历史开票额度获得</p>
          </div>
        </SpotlightCard>

        <SpotlightCard class="stat-card">
          <div class="stat-card-content">
            <span class="stat-icon warning"><Remove /></span>
            <div class="stat-copy">
              <span class="stat-label">开票累计扣除</span>
              <strong class="stat-value">
                <CountUp :value="quota.totalDeducted" :decimals="2" prefix="¥" />
              </strong>
            </div>
            <p class="stat-note">已开票扣除的额度</p>
          </div>
        </SpotlightCard>

        <!-- === 第二行：盖章钱包系列 === -->
        <SpotlightCard class="stat-card balance-card stat-card-featured">
          <div class="stat-card-content">
            <span class="stat-icon success"><Stamp /></span>
            <div class="stat-copy">
              <span class="stat-label">盖章钱包余额</span>
              <strong class="stat-value quota-stat">
                <CountUp :value="quota.sealBalance || 0" :decimals="2" prefix="¥" />
              </strong>
            </div>
            <p class="stat-note">按最低起步价 ¥10 约可盖章 {{ quota.sealAvailableCount || 0 }} 次（文化传播公司起步 ¥10 / 1%，科技公司起步 ¥20 / 2%）</p>
          </div>
          <el-button
            type="primary"
            size="small"
            :icon="Plus"
            class="balance-recharge-btn"
            @click="navigateToSealDoc"
          >
            盖章充值
          </el-button>
        </SpotlightCard>

        <SpotlightCard class="stat-card">
          <div class="stat-card-content">
            <span class="stat-icon neutral"><Coin /></span>
            <div class="stat-copy">
              <span class="stat-label">盖章累计充值</span>
              <strong class="stat-value">
                <CountUp :value="quota.sealTotalRecharged || 0" :decimals="2" prefix="¥" />
              </strong>
            </div>
            <p class="stat-note">历史盖章额度获得</p>
          </div>
        </SpotlightCard>

        <SpotlightCard class="stat-card">
          <div class="stat-card-content">
            <span class="stat-icon warning"><Remove /></span>
            <div class="stat-copy">
              <span class="stat-label">盖章累计扣除</span>
              <strong class="stat-value">
                <CountUp :value="quota.sealTotalDeducted || 0" :decimals="2" prefix="¥" />
              </strong>
            </div>
            <p class="stat-note">已盖章扣除的额度</p>
          </div>
        </SpotlightCard>
      </AnimatedContent>

      <AnimatedContent tag="section" class="surface-panel records-panel" :delay="80">
        <div class="panel-header tab-header">
          <div class="header-tabs">
            <button
              type="button"
              class="tab-btn"
              :class="{ 'is-active': activeTab === 'transactions' }"
              @click="activeTab = 'transactions'"
            >
              <span class="tab-icon"><List /></span>
              <span>额度变动明细</span>
            </button>
            <button
              type="button"
              class="tab-btn"
              :class="{ 'is-active': activeTab === 'requests' }"
              @click="activeTab = 'requests'"
            >
              <span class="tab-icon"><Tickets /></span>
              <span>充值申请记录</span>
              <span v-if="pendingRequestsCount > 0" class="pending-badge">{{ pendingRequestsCount }}</span>
            </button>
            <button
              type="button"
              class="tab-btn"
              :class="{ 'is-active': activeTab === 'api' }"
              @click="switchToApiTab"
            >
              <span class="tab-icon"><Connection /></span>
              <span>OpenAPI 开发者密钥</span>
            </button>
          </div>

          <div class="panel-right-actions">
            <!-- 税号数据流搜索 -->
            <TaxFlowSearch
              v-if="activeTab === 'transactions'"
              class="tax-flow-entry"
              :scope="taxFlowScope"
              width="240px"
              @select="openTaxFlow"
            />

            <!-- 额度流水筛选 -->
            <div v-if="activeTab === 'transactions'" class="filter-control">
              <span class="filter-label"><Filter /> 筛选类型</span>
              <el-select
                v-model="filterType"
                placeholder="全部类型"
                clearable
                style="width: 130px"
                @change="loadTransactions"
              >
                <el-option label="全部类型" value="" />
                <el-option label="充值" value="RECHARGE" />
                <el-option label="扣除" value="DEDUCT" />
                <el-option label="调整" value="ADJUST" />
              </el-select>
            </div>

            <!-- 充值申请筛选 -->
            <div v-else-if="activeTab === 'requests'" class="filter-control">
              <span class="filter-label"><Filter /> 筛选状态</span>
              <el-select
                v-model="requestFilterStatus"
                placeholder="全部状态"
                clearable
                style="width: 130px"
              >
                <el-option label="全部状态" value="" />
                <el-option label="待审核" value="PENDING" />
                <el-option label="已通过" value="APPROVED" />
                <el-option label="已拒绝" value="REJECTED" />
              </el-select>
            </div>

            <el-button
              class="guide-help-button"
              :icon="QuestionFilled"
              link
              @click="openGuide('quota')"
            >
              充值说明
            </el-button>
            <el-button v-if="activeTab !== 'api'" type="primary" :icon="Plus" class="recharge-action-btn" @click="showRechargeDialog = true">
              申请充值
            </el-button>
          </div>
        </div>

        <!-- 1. 额度变动明细 Tab 内容 -->
        <template v-if="activeTab === 'transactions'">
          <div v-if="!loading && transactions.length === 0" class="table-empty-state">
            <span><Wallet /></span>
            <strong>暂无额度使用记录</strong>
          </div>

          <div v-else class="table-scroll desktop-records">
            <el-table :data="paginatedTransactions" v-loading="loading" class="records-table">
              <el-table-column prop="id" label="记录编号" width="112">
                <template #default="{ row }">
                  <span class="record-id">#{{ String(row.id).padStart(4, '0') }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="transactionType" label="类型" width="104" align="center">
                <template #default="{ row }">
                  <el-tag class="status-tag" :class="getTransactionTagClass(row.transactionType)">
                    <i class="status-dot"></i>
                    {{ getTransactionTypeLabel(row.transactionType) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="amount" label="变动金额" width="140" align="right">
                <template #default="{ row }">
                  <span class="money-cell" :class="row.amount >= 0 ? 'amount-positive' : 'amount-negative'">
                    {{ row.amount >= 0 ? '+' : '' }}{{ formatCurrency(row.amount) }}
                  </span>
                </template>
              </el-table-column>
              <el-table-column prop="balanceAfter" label="变动后余额" width="140" align="right">
                <template #default="{ row }">
                  <span class="balance-after">{{ formatCurrency(row.balanceAfter) }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="说明" min-width="200">
                <template #default="{ row }">
                  <span class="remark-cell">{{ row.remark || '-' }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="createdAt" label="时间" width="168">
                <template #default="{ row }">
                  <div class="date-cell">
                    <span>{{ formatDateParts(row.createdAt).date }}</span>
                    <small>{{ formatDateParts(row.createdAt).time }}</small>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <!-- 移动端明细卡片 -->
          <div v-if="transactions.length > 0" v-loading="loading" class="mobile-records">
            <article v-for="row in paginatedTransactions" :key="row.id" class="quota-record-card">
              <div class="record-card-header">
                <div class="record-id-wrap">
                  <span class="record-id">#{{ String(row.id).padStart(4, '0') }}</span>
                  <span class="record-time">{{ formatDateTime(row.createdAt) }}</span>
                </div>
                <el-tag class="status-tag" :class="getTransactionTagClass(row.transactionType)">
                  <i class="status-dot"></i>
                  {{ getTransactionTypeLabel(row.transactionType) }}
                </el-tag>
              </div>
              <div class="quota-card-details">
                <div class="detail-item">
                  <span class="detail-label">变动金额</span>
                  <strong class="money-cell" :class="row.amount >= 0 ? 'amount-positive' : 'amount-negative'">
                    {{ row.amount >= 0 ? '+' : '' }}{{ formatCurrency(row.amount) }}
                  </strong>
                </div>
                <div class="detail-item">
                  <span class="detail-label">变动后余额</span>
                  <span class="balance-after">{{ formatCurrency(row.balanceAfter) }}</span>
                </div>
                <div v-if="row.remark" class="detail-item full-width">
                  <span class="detail-label">说明</span>
                  <span class="remark-cell">{{ row.remark }}</span>
                </div>
              </div>
            </article>
          </div>

          <div v-if="transactions.length > 0" class="pagination-bar">
            <span>共 {{ transactions.length }} 条记录</span>
            <el-pagination
              v-model:current-page="page"
              v-model:page-size="pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="transactions.length"
              layout="sizes, prev, pager, next, jumper"
              background
              @size-change="handlePageSizeChange"
              @current-change="handleCurrentChange"
            />
          </div>
        </template>

        <!-- 2. 充值申请记录 Tab 内容 -->
        <template v-else-if="activeTab === 'requests'">
          <div v-if="!loadingRequests && filteredMyRequests.length === 0" class="table-empty-state">
            <span><Tickets /></span>
            <strong>暂无充值申请记录</strong>
          </div>

          <div v-else class="table-scroll desktop-records">
            <el-table :data="paginatedMyRequests" v-loading="loadingRequests" class="records-table">
              <el-table-column prop="id" label="申请编号" width="135">
                <template #default="{ row }">
                  <div class="record-id-box">
                    <span class="record-id">#{{ String(row.id).padStart(4, '0') }}</span>
                    <el-tag :type="row.requestType === 'SEAL' ? 'warning' : 'success'" size="small" effect="plain" class="req-type-tag">
                      {{ row.requestType === 'SEAL' ? '盖章' : '开票' }}
                    </el-tag>
                  </div>
                </template>
              </el-table-column>
              <el-table-column prop="feeAmount" label="手续费" width="140" align="right">
                <template #default="{ row }">
                  <span v-if="row.feeAmount != null" class="money-cell">{{ formatCurrency(row.feeAmount) }}</span>
                  <span v-else class="text-muted">历史记录</span>
                </template>
              </el-table-column>
              <el-table-column prop="amount" label="申请额度" width="140" align="right">
                <template #default="{ row }">
                  <span class="money-cell amount-positive">{{ formatCurrency(row.amount) }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="status" label="审核状态" width="120" align="center">
                <template #default="{ row }">
                  <el-tag class="status-tag" :class="getRequestStatusClass(row.status)">
                    <i class="status-dot"></i>
                    {{ getRequestStatusLabel(row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="screenshotUrl" label="充值凭证" width="110" align="center">
                <template #default="{ row }">
                  <el-image
                    v-if="row.screenshotUrl"
                    :src="getImageUrl(row.screenshotUrl)"
                    :preview-src-list="[getImageUrl(row.screenshotUrl)]"
                    preview-teleported
                    fit="cover"
                    class="screenshot-thumb"
                  />
                  <span v-else class="text-muted">-</span>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="用户备注" min-width="150">
                <template #default="{ row }">
                  <span class="remark-cell">{{ row.remark || '-' }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="adminRemark" label="管理员反馈" min-width="160">
                <template #default="{ row }">
                  <span v-if="row.adminRemark" :class="row.status === 'REJECTED' ? 'danger-note' : 'remark-cell'">
                    {{ row.adminRemark }}
                  </span>
                  <span v-else class="text-muted">-</span>
                </template>
              </el-table-column>
              <el-table-column prop="createdAt" label="申请时间" width="168">
                <template #default="{ row }">
                  <div class="date-cell">
                    <span>{{ formatDateParts(row.createdAt).date }}</span>
                    <small>{{ formatDateParts(row.createdAt).time }}</small>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <!-- 移动端充值记录卡片 -->
          <div v-if="filteredMyRequests.length > 0" v-loading="loadingRequests" class="mobile-records">
            <article v-for="row in paginatedMyRequests" :key="row.id" class="quota-record-card">
              <div class="record-card-header">
                <div class="record-id-wrap">
                  <span class="record-id">#{{ String(row.id).padStart(4, '0') }}</span>
                  <el-tag :type="row.requestType === 'SEAL' ? 'warning' : 'success'" size="small" effect="plain" class="req-type-tag">
                    {{ row.requestType === 'SEAL' ? '盖章' : '开票' }}
                  </el-tag>
                  <span class="record-time">{{ formatDateTime(row.createdAt) }}</span>
                </div>
                <el-tag class="status-tag" :class="getRequestStatusClass(row.status)">
                  <i class="status-dot"></i>
                  {{ getRequestStatusLabel(row.status) }}
                </el-tag>
              </div>
              <div class="quota-card-details">
                <div class="detail-item">
                  <span class="detail-label">手续费</span>
                  <strong v-if="row.feeAmount != null" class="money-cell">{{ formatCurrency(row.feeAmount) }}</strong>
                  <span v-else class="text-muted">历史记录</span>
                </div>
                <div class="detail-item">
                  <span class="detail-label">申请额度</span>
                  <strong class="money-cell amount-positive">{{ formatCurrency(row.amount) }}</strong>
                </div>
                <div v-if="row.screenshotUrl" class="detail-item">
                  <span class="detail-label">充值凭证</span>
                  <el-image
                    :src="getImageUrl(row.screenshotUrl)"
                    :preview-src-list="[getImageUrl(row.screenshotUrl)]"
                    preview-teleported
                    fit="cover"
                    class="screenshot-thumb"
                  />
                </div>
                <div v-if="row.remark" class="detail-item full-width">
                  <span class="detail-label">用户备注</span>
                  <span class="remark-cell">{{ row.remark }}</span>
                </div>
                <div v-if="row.adminRemark" class="detail-item full-width">
                  <span class="detail-label">管理员反馈</span>
                  <span :class="row.status === 'REJECTED' ? 'danger-note' : 'remark-cell'">{{ row.adminRemark }}</span>
                </div>
              </div>
            </article>
          </div>

          <div v-if="filteredMyRequests.length > 0" class="pagination-bar">
            <span>共 {{ filteredMyRequests.length }} 条记录</span>
            <el-pagination
              v-model:current-page="requestPage"
              v-model:page-size="requestPageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="filteredMyRequests.length"
              layout="sizes, prev, pager, next, jumper"
              background
              @size-change="handleRequestPageSizeChange"
              @current-change="handleRequestCurrentChange"
            />
          </div>
        </template>

        <!-- 3. OpenAPI 开发者对接 Tab 内容 -->
        <template v-else-if="activeTab === 'api'">
          <div class="api-dev-tab-content">
            <ApiDocPanel />
            <div class="api-key-panel">
              <div class="api-key-header">
                <div>
                  <h3 class="api-key-title">我的 OpenAPI 调用凭证</h3>
                  <p class="api-key-subtitle">
                    外部系统调用开票、盖章开放接口时，请在 HTTP 请求头中携带 <code class="inline-code">X-API-KEY</code>。
                  </p>
                </div>
                <el-tag :type="apiKeyData.apiKey && apiKeyData.apiKeyEnabled !== false ? 'success' : 'danger'" size="large">
                  {{ apiKeyData.apiKey ? (apiKeyData.apiKeyEnabled !== false ? 'API Key 生效中' : 'API Key 已禁用') : '未生成 Key' }}
                </el-tag>
              </div>

              <div class="api-key-controls">
                <el-input
                  :model-value="apiKeyData.apiKey || '暂未生成 API Key，请点击右侧按钮生成'"
                  readonly
                  :type="showApiKeyText ? 'text' : 'password'"
                  class="api-key-input"
                />
                <div class="api-key-btns">
                  <el-button
                    v-if="apiKeyData.apiKey"
                    :icon="CopyDocument"
                    @click="handleCopyApiKey(apiKeyData.apiKey)"
                  >
                    复制 Key
                  </el-button>
                  <el-button
                    type="primary"
                    :loading="apiKeyGenerating"
                    @click="handleGenerateApiKey"
                  >
                    {{ apiKeyData.apiKey ? '重置生成新 Key' : '立即生成 API Key' }}
                  </el-button>
                </div>
              </div>

              <div v-if="apiKeyData.apiKey" class="api-key-switch-row">
                <span>启用状态：</span>
                <el-switch
                  :model-value="apiKeyData.apiKeyEnabled !== false"
                  :loading="apiKeyStatusLoading"
                  inline-prompt
                  active-text="启用"
                  inactive-text="禁用"
                  @change="(val: string | number | boolean) => handleToggleApiKeyStatus(Boolean(val))"
                />
                <span class="api-key-hint">禁用后外部接口将拒绝调用</span>
              </div>
            </div>

            <!-- OpenAPI 对接示例指南 -->
            <div class="openapi-guide-card">
              <div class="openapi-guide-header">
                <div>
                  <h3 class="openapi-title">⚡ 快速接入与接口返回示例 (OpenAPI v1)</h3>
                  <p class="openapi-desc">
                    接口统一返回 JSON（盖章文件上传使用 multipart/form-data）。调用时请在 HTTP 请求头添加 <code class="inline-code">X-API-KEY: {{ apiKeyData.apiKey || 'your_api_key' }}</code>。
                  </p>
                </div>
                <div class="openapi-base-url-badge">
                  <span class="badge-label">Base URL:</span>
                  <code>{{ currentBaseUrl }}</code>
                </div>
              </div>

              <!-- 接口 1: 提交发票申请 -->
              <div class="api-doc-item">
                <div class="api-item-header">
                  <div class="api-item-header-left">
                    <span class="http-badge post">POST</span>
                    <span class="api-item-title">1. 提交发票申请 (自动从余额扣费)</span>
                    <span class="api-item-path">/open/v1/invoices</span>
                  </div>
                  <!-- 示例票种切换器 -->
                  <div class="api-category-toggle">
                    <button
                      type="button"
                      class="category-btn"
                      :class="{ 'is-active': submitCategoryTab === 'NORMAL' }"
                      @click="submitCategoryTab = 'NORMAL'"
                    >
                      普票示例 (NORMAL · 免税 扣 3%)
                    </button>
                    <button
                      type="button"
                      class="category-btn"
                      :class="{ 'is-active': submitCategoryTab === 'VAT_SPECIAL' }"
                      @click="submitCategoryTab = 'VAT_SPECIAL'"
                    >
                      专票示例 (VAT_SPECIAL · 6% 扣 10%)
                    </button>
                  </div>
                </div>
                <p class="api-item-desc">
                  提交单条发票申请，系统按 <strong>扣除金额 = 开票金额 × 扣除费率</strong> 实时从账户余额扣费，扣除费率 = 税率（<code class="inline-code">taxRate</code>，免税按 0%）+ 加点（普通公司普票 3%、普通公司专票 4%、科技公司普票 4%、科技公司专票 5%）。支持通过 <code class="inline-code">outTradeNo</code>（外部商户订单号）进行幂等防重与后续状态回查。
                </p>

                <!-- 票种与扣费规则对照 -->
                <div class="api-quota-rules-card">
                  <div class="rules-header">
                    <span class="rules-badge">业务规则</span>
                    <strong class="rules-title">票种分类（invoiceCategory）与扣费对照（以普通公司为例）</strong>
                  </div>
                  <div class="rules-grid">
                    <div
                      class="rule-box"
                      :class="{ 'is-selected': submitCategoryTab === 'NORMAL' }"
                      @click="submitCategoryTab = 'NORMAL'"
                    >
                      <div class="rule-box-header">
                        <span class="rule-type-tag normal">增值税普通发票 (普票)</span>
                        <code class="rule-code">invoiceCategory: "NORMAL"</code>
                      </div>
                      <div class="rule-rate">
                        扣除费率：<strong class="multiplier-num">税率 + 3%</strong>（免税 3%，6%~13% 对应 9%~16%）
                      </div>
                      <div class="rule-calc-example">
                        例：免税开票 ¥500.00 → 扣除 ¥500.00 × 3% = <strong>¥15.00</strong>（默认票种，未传该字段时按普票处理）
                      </div>
                    </div>
                    <div
                      class="rule-box"
                      :class="{ 'is-selected': submitCategoryTab === 'VAT_SPECIAL' }"
                      @click="submitCategoryTab = 'VAT_SPECIAL'"
                    >
                      <div class="rule-box-header">
                        <span class="rule-type-tag special">增值税专用发票 (专票)</span>
                        <code class="rule-code">invoiceCategory: "VAT_SPECIAL"</code>
                      </div>
                      <div class="rule-rate">
                        扣除费率：<strong class="multiplier-num special">税率 + 4%</strong>（6%~13% 对应 10%~17%，必须传税率）
                      </div>
                      <div class="rule-calc-example">
                        例：税率 6% 开票 ¥500.00 → 扣除 ¥500.00 × 10% = <strong>¥50.00</strong>（需显式传入 <code>VAT_SPECIAL</code>）
                      </div>
                    </div>
                  </div>
                  <div class="rules-refund-tip">
                    <span class="tip-icon">💡</span>
                    <span><strong>退还规则：</strong>待开票状态下取消申请（<code>/cancel</code>）或管理员红冲已开具发票时，系统将<strong>按开票时实际扣除的金额全额原路退还</strong>至账户余额。</span>
                  </div>
                </div>

                <div class="api-code-grid">
                  <!-- 请求示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">请求示例 (cURL - {{ submitCategoryTab === 'NORMAL' ? '普票' : '专票' }})</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetSubmitReq, 'cURL 请求示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetSubmitReq }}</code></pre>
                  </div>
                  <!-- 返回示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">响应示例 (JSON - HTTP 200 - {{ submitCategoryTab === 'NORMAL' ? '普票' : '专票' }})</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetSubmitResp, '响应示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetSubmitResp }}</code></pre>
                  </div>
                </div>

                <!-- 字段补充说明 -->
                <div class="api-sub-tip">
                  <div class="api-sub-tip-title">📎 选填字段与防重说明：</div>
                  <div class="api-sub-tip-desc">
                    <code class="inline-code">specification</code>（规格型号，≤100 字符）与 <code class="inline-code">unit</code>（单位，如 项/次/套，≤20 字符）均为选填，留空视为未填写；<code class="inline-code">quantity</code>（数量，正整数 ≥ 1）与 <code class="inline-code">unitPrice</code>（单价，最多 2 位小数 ≥ 0.01）成对选填，若填写任意一个则另一个必填且 <code class="inline-code">amount</code> 必须严格等于 <code class="inline-code">unitPrice × quantity</code>；<code class="inline-code">taxRate</code>（税率 / 是否免税）可选 <code class="inline-code">EXEMPT</code>（免税）或 <code class="inline-code">1%</code>~<code class="inline-code">13%</code> 整数税率，按出票主体 + 票种限制：普通公司（<code class="inline-code">DEFAULT</code>）普票免税/6%~13%、专票 6%~13%，科技公司（<code class="inline-code">TECH</code>）普票免税/1%~5%、专票仅 1%、3%；<strong>专票必须传税率，不支持免税</strong>，普票不传默认免税；提交后 OpenAPI 不支持修改，填错请在待开票状态下取消后重新提交。
                    建议同时传 <code class="inline-code">outTradeNo</code> 与 <code class="inline-code">Idempotency-Key</code>（16–64 位）：超时重试时沿用原值不会重复扣额度；若内容（含规格型号、单位、数量、单价、税率）与首次不一致将返回 <code class="inline-code">40902</code>。
                    两者都不传时每次请求都会新建申请，重试会重复扣额度。
                  </div>
                </div>

                <!-- 批量接口示例 -->
                <div class="api-sub-tip">
                  <div class="api-sub-tip-title">📎 批量提交发票申请接口 (POST /open/v1/invoices/batch)：</div>
                  <div class="api-sub-tip-desc">
                    单次最多 100 条、请求体不超过 512KB，整批原子提交：任一行校验失败或余额不足时整批回滚。<code class="inline-code">items</code> 中每行同样支持 <code class="inline-code">specification</code>、<code class="inline-code">unit</code>、<code class="inline-code">quantity</code>、<code class="inline-code">unitPrice</code>、<code class="inline-code">invoiceCategory</code>，数量、单价、金额均以字符串传入。
                    同一批次内若确实需要开具内容完全相同的多张发票，请将 <code class="inline-code">duplicateInvoiceRequest</code> 设为 <code class="inline-code">true</code>。
                  </div>
                  <div class="api-code-grid" style="margin-top: 8px;">
                    <div class="code-box">
                      <div class="code-box-header">
                        <span class="code-box-title">批量请求示例 (cURL)</span>
                        <button class="code-copy-btn" type="button" @click="handleCopyText(snippetBatchReq, '批量请求示例')">
                          <el-icon :size="12"><CopyDocument /></el-icon>
                          <span>复制</span>
                        </button>
                      </div>
                      <pre class="code-box-content"><code>{{ snippetBatchReq }}</code></pre>
                    </div>
                    <div class="code-box">
                      <div class="code-box-header">
                        <span class="code-box-title">响应示例 (成功 200 / 逐行校验失败 422)</span>
                        <button class="code-copy-btn" type="button" @click="handleCopyText(snippetBatchResp, '批量响应示例')">
                          <el-icon :size="12"><CopyDocument /></el-icon>
                          <span>复制</span>
                        </button>
                      </div>
                      <pre class="code-box-content"><code>{{ snippetBatchResp }}</code></pre>
                    </div>
                  </div>
                </div>
              </div>

              <!-- 接口 2: 按外部商户订单号查询开票状态与发票下载 -->
              <div class="api-doc-item">
                <div class="api-item-header">
                  <span class="http-badge get">GET</span>
                  <span class="api-item-title">2. 按外部商户订单号查询开票状态与发票下载</span>
                  <span class="api-item-path">/open/v1/invoices/by-out-trade-no/{outTradeNo}</span>
                </div>
                <p class="api-item-desc">
                  无需维护发票系统内部 ID，直接传入外部商户单号回查状态。响应结果中包含票种（<code class="inline-code">invoiceCategory</code>: <code class="inline-code">NORMAL</code> / <code class="inline-code">VAT_SPECIAL</code>），状态 <code class="inline-code">status</code> 为 <code class="inline-code">PENDING</code>(开票中)、<code class="inline-code">COMPLETED</code>(已开票) 或 <code class="inline-code">CANCELLED</code>(已取消)。当已开票且 <code class="inline-code">downloadable</code> 为 <code class="inline-code">true</code> 时可直接下载发票文件。
                </p>
                <div class="api-code-grid">
                  <!-- 请求示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">请求示例 (cURL)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetQueryReq, 'cURL 请求示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetQueryReq }}</code></pre>
                  </div>
                  <!-- 返回示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">响应示例 (JSON - HTTP 200 已开票)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetQueryResp, '响应示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetQueryResp }}</code></pre>
                  </div>
                </div>

                <!-- 附带发票下载命令 -->
                <div class="api-sub-tip">
                  <div class="api-sub-tip-title">📎 发票文件直接下载接口 (cURL)：</div>
                  <div class="code-box" style="margin-top: 8px;">
                    <div class="code-box-header">
                      <span class="code-box-title">下载命令 (GET /open/v1/invoices/by-out-trade-no/{outTradeNo}/download)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetDownloadReq, '下载命令')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetDownloadReq }}</code></pre>
                  </div>
                </div>
              </div>

              <!-- 接口 3: 取消待开票申请 (自动退还额度) -->
              <div class="api-doc-item">
                <div class="api-item-header">
                  <span class="http-badge post">POST</span>
                  <span class="api-item-title">3. 取消待开票申请 (自动退还额度)</span>
                  <span class="api-item-path">/open/v1/invoices/by-out-trade-no/{outTradeNo}/cancel</span>
                </div>
                <p class="api-item-desc">
                  仅允许取消状态为 <code class="inline-code">PENDING</code>（待开票）的发票申请。取消成功后，开票时扣除的金额将<strong>实时原路退回</strong>账户余额。已开票（<code class="inline-code">COMPLETED</code>）的发票不允许取消。
                </p>
                <div class="api-code-grid">
                  <!-- 请求示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">请求示例 (cURL)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetCancelReq, 'cURL 请求示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetCancelReq }}</code></pre>
                  </div>
                  <!-- 返回示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">响应示例 (JSON - HTTP 200 已取消)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetCancelResp, '响应示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetCancelResp }}</code></pre>
                  </div>
                </div>

                <!-- 附带按发票 ID 取消命令 -->
                <div class="api-sub-tip">
                  <div class="api-sub-tip-title">📎 亦可按发票内部 ID 取消接口 (cURL)：</div>
                  <div class="code-box" style="margin-top: 8px;">
                    <div class="code-box-header">
                      <span class="code-box-title">取消命令 (POST /open/v1/invoices/{id}/cancel)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetCancelByIdReq, '按 ID 取消命令')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetCancelByIdReq }}</code></pre>
                  </div>
                </div>
              </div>

              <!-- 接口 4: 查询当前账户余额 -->
              <div class="api-doc-item">
                <div class="api-item-header">
                  <span class="http-badge get">GET</span>
                  <span class="api-item-title">4. 查询当前账户余额</span>
                  <span class="api-item-path">/open/v1/quota</span>
                </div>
                <p class="api-item-desc">
                  查询当前 API Key 关联账户的余额 (<code class="inline-code">balance</code>，单位：元)、累计充值与累计扣除金额。余额为人民币计价（充值 1:1 到账），每张发票扣除 开票金额 × 扣除费率，建议外部系统在推单前按此公式核验余额是否充足，便于前置做余额预警。
                </p>
                <div class="api-code-grid">
                  <!-- 请求示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">请求示例 (cURL)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetQuotaReq, 'cURL 请求示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetQuotaReq }}</code></pre>
                  </div>
                  <!-- 返回示例 -->
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">响应示例 (JSON - HTTP 200)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetQuotaResp, '响应示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetQuotaResp }}</code></pre>
                  </div>
                </div>
              </div>

              <!-- 接口 5: 盖章文件 -->
              <div class="api-doc-item">
                <div class="api-item-header">
                  <span class="http-badge post">POST</span>
                  <span class="api-item-title">5. 上传待盖章文件 (按盖章公司与文件金额扣服务费)</span>
                  <span class="api-item-path">/open/v1/documents</span>
                </div>
                <p class="api-item-desc">
                  以 <code class="inline-code">multipart/form-data</code> 上传，文件字段名为 <code class="inline-code">file</code>，并<strong>必须</strong>传表单字段 <code class="inline-code">sealAmount</code>（文件金额，元，大于 0，最多 2 位小数；不传返回 <code class="inline-code">40003</code>）和 <code class="inline-code">sealCompany</code>（盖章公司全称，取值 <code class="inline-code">成都毗朵文化传播有限公司</code> / <code class="inline-code">成都宇联山海科技有限公司</code>；不传或不在范围内返回 <code class="inline-code">40011</code>）。上传成功即从盖章钱包扣除服务费 = max(起步价, 文件金额 × 费率)：文化传播公司不足 ¥1,000 收 ¥10、¥1,000 及以上按 1%；科技公司不足 ¥1,000 收 ¥20、¥1,000 及以上按 2%。请求头<strong>必须</strong>携带 <code class="inline-code">Idempotency-Key</code>（16–64 位字母、数字或 <code class="inline-code">. _ : -</code>），每份新文件使用一个新值。
                </p>
                <div class="api-quota-rules-card">
                  <div class="rules-header">
                    <span class="rules-badge">防重规则</span>
                    <strong class="rules-title">网络超时重试时请沿用同一个 Idempotency-Key</strong>
                  </div>
                  <ul class="api-rule-list">
                    <li>同一 Key 再次上传<strong>文件名、内容（按 SHA-256 比对）、sealAmount 和 sealCompany 完全相同</strong>的请求：返回首次上传的记录，<strong>不会重复扣费</strong>。</li>
                    <li>同一 Key 上传不同文件、不同 sealAmount 或不同 sealCompany，<strong>包括文件名相同但内容已修改</strong>：返回 <code class="inline-code">40903</code>，请为新申请换一个 Key。</li>
                    <li>同一 Key 的两个请求同时到达：后到的返回 <code class="inline-code">40904</code>，稍后通过列表接口查询结果即可。</li>
                    <li>OpenAPI 不提供盖章额度查询；额度不足时返回 <code class="inline-code">40002</code>「盖章额度不足，请先充值」。</li>
                  </ul>
                </div>
                <div class="api-code-grid">
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">请求示例 (cURL)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetSealUploadReq, 'cURL 请求示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetSealUploadReq }}</code></pre>
                  </div>
                  <div class="code-box">
                    <div class="code-box-header">
                      <span class="code-box-title">响应示例 (JSON - HTTP 200)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetSealUploadResp, '响应示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetSealUploadResp }}</code></pre>
                  </div>
                </div>

                <div class="api-sub-tip">
                  <div class="api-sub-tip-title">查询、撤销与下载盖章文件：</div>
                  <div class="api-sub-tip-desc">
                    <code class="inline-code">GET /open/v1/documents?status=</code> 查询我的盖章文件，<code class="inline-code">status</code> 可选 <code class="inline-code">PENDING</code>(待盖章) / <code class="inline-code">COMPLETED</code>(已完成) / <code class="inline-code">REJECTED</code>(已驳回) / <code class="inline-code">CANCELLED</code>(已撤销)，不传返回全部。
                    <code class="inline-code">PENDING</code> 状态可通过 <code class="inline-code">POST /open/v1/documents/{id}/cancel</code> 撤销并原样退回该工单扣除的服务费；
                    <code class="inline-code">downloadable</code> 为 <code class="inline-code">true</code> 时可通过 <code class="inline-code">GET /open/v1/documents/{id}/download</code> 下载盖章后的文件。
                  </div>
                  <div class="code-box" style="margin-top: 8px;">
                    <div class="code-box-header">
                      <span class="code-box-title">列表 / 撤销 / 下载命令 (cURL)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetSealOtherReq, '盖章接口命令')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetSealOtherReq }}</code></pre>
                  </div>
                </div>
              </div>

              <!-- 接口 6: 异常与错误返回示例 -->
              <div class="api-doc-item" style="margin-bottom: 0;">
                <div class="api-item-header">
                  <span class="http-badge error">ERROR</span>
                  <span class="api-item-title">6. 统一异常 / 错误返回格式</span>
                  <span class="api-item-path">HTTP 400 / 401 / 409 / 429</span>
                </div>
                <p class="api-item-desc">
                  当请求发生错误（如余额不足 <code class="inline-code">40002</code>、密钥失效 <code class="inline-code">40101</code>、幂等键冲突 <code class="inline-code">40902</code> / <code class="inline-code">40903</code> / <code class="inline-code">40904</code>、频率受限 <code class="inline-code">42901</code>~<code class="inline-code">42907</code> 等），接口统一返回标准 JSON 结构。API Key 仅对 <code class="inline-code">/api/open/</code> 开头的接口生效。
                </p>
                <div class="api-code-grid">
                  <div class="code-box" style="grid-column: 1 / -1;">
                    <div class="code-box-header">
                      <span class="code-box-title">错误响应示例 (JSON - 余额不足 400 / 幂等冲突 409 / 限流 429)</span>
                      <button class="code-copy-btn" type="button" @click="handleCopyText(snippetErrorResp, '错误响应示例')">
                        <el-icon :size="12"><CopyDocument /></el-icon>
                        <span>复制</span>
                      </button>
                    </div>
                    <pre class="code-box-content"><code>{{ snippetErrorResp }}</code></pre>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </template>
      </AnimatedContent>
    </main>

    <RechargeRequestDialog
      v-model="showRechargeDialog"
      @success="handleRechargeSuccess"
    />

    <TaxFlowDrawer
      v-model="taxFlowVisible"
      :tax-number="taxFlowTaxNumber"
      :scope="taxFlowScope"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Coin, Connection, CopyDocument, Filter, List, Plus, QuestionFilled, Remove, Stamp, Tickets, Wallet } from '@element-plus/icons-vue'
import { quotaApi, type QuotaTransaction, type UserQuota } from '@/api/quota'
import { rechargeRequestApi, type RechargeRequest } from '@/api/rechargeRequest'
import { userApi, type ApiKeyData } from '@/api/user'
import { getImageUrl } from '@/utils/imageUrl'
import AppHeader from '@/components/AppHeader.vue'
import AnimatedContent from '@/components/bits/AnimatedContent.vue'
import CountUp from '@/components/bits/CountUp.vue'
import SpotlightCard from '@/components/bits/SpotlightCard.vue'
import RechargeRequestDialog from '@/components/RechargeRequestDialog.vue'
import TaxFlowSearch from '@/components/TaxFlowSearch.vue'
import TaxFlowDrawer from '@/components/TaxFlowDrawer.vue'
import ApiDocPanel from '@/components/ApiDocPanel.vue'
import type { TaxFlowScope } from '@/api/invoiceFlow'

const openGuide = (tab: 'quota' | 'invoice' | 'faq' = 'quota') => {
  window.dispatchEvent(new CustomEvent('open-user-guide', { detail: { tab } }))
}

const router = useRouter()

const navigateToSealDoc = () => {
  router.push({ path: '/user/documents', query: { action: 'recharge' } })
}

const activeTab = ref<'transactions' | 'requests' | 'api'>('transactions')
const loading = ref(false)
const loadingRequests = ref(false)
const loadingApiKey = ref(false)
const apiKeyGenerating = ref(false)
const apiKeyStatusLoading = ref(false)
const showApiKeyText = ref(true)

const apiKeyData = ref<ApiKeyData>({
  apiKey: null,
  apiKeyEnabled: true
})

const quota = ref<UserQuota>({
  userId: 0,
  balance: 0,
  totalRecharged: 0,
  totalDeducted: 0,
  sealBalance: 0,
  sealTotalRecharged: 0,
  sealTotalDeducted: 0,
  sealAvailableCount: 0
})

const transactions = ref<QuotaTransaction[]>([])
const myRequests = ref<RechargeRequest[]>([])
const filterType = ref('')
const requestFilterStatus = ref('')
const showRechargeDialog = ref(false)

// 税号数据流
const taxFlowScope: TaxFlowScope = { mode: 'user' }
const taxFlowVisible = ref(false)
const taxFlowTaxNumber = ref<string | null>(null)
const openTaxFlow = (taxNumber: string) => {
  taxFlowTaxNumber.value = taxNumber
  taxFlowVisible.value = true
}

const page = ref(1)
const pageSize = ref(10)
const requestPage = ref(1)
const requestPageSize = ref(10)

const pendingRequestsCount = computed(() =>
  myRequests.value.filter((r) => r.status === 'PENDING').length
)

const filteredMyRequests = computed(() => {
  if (!requestFilterStatus.value) return myRequests.value
  return myRequests.value.filter((r) => r.status === requestFilterStatus.value)
})

const paginatedTransactions = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return transactions.value.slice(start, start + pageSize.value)
})

const paginatedMyRequests = computed(() => {
  const start = (requestPage.value - 1) * requestPageSize.value
  return filteredMyRequests.value.slice(start, start + requestPageSize.value)
})

watch(transactions, (newList) => {
  const maxPage = Math.ceil(newList.length / pageSize.value) || 1
  if (page.value > maxPage) {
    page.value = maxPage
  }
})

watch(filteredMyRequests, (newList) => {
  const maxPage = Math.ceil(newList.length / requestPageSize.value) || 1
  if (requestPage.value > maxPage) {
    requestPage.value = maxPage
  }
})

const handlePageSizeChange = (val: number) => {
  pageSize.value = val
  page.value = 1
}

const handleCurrentChange = (val: number) => {
  page.value = val
}

const handleRequestPageSizeChange = (val: number) => {
  requestPageSize.value = val
  requestPage.value = 1
}

const handleRequestCurrentChange = (val: number) => {
  requestPage.value = val
}

const loadQuota = async () => {
  try {
    quota.value = await quotaApi.getMyQuota()
  } catch (error: any) {
    ElMessage.error(error.message || '加载额度信息失败')
  }
}

const loadTransactions = async () => {
  loading.value = true
  page.value = 1
  try {
    transactions.value = await quotaApi.getMyTransactions(filterType.value || undefined)
  } catch (error: any) {
    ElMessage.error(error.message || '加载额度记录失败')
  } finally {
    loading.value = false
  }
}

const loadMyRequests = async () => {
  loadingRequests.value = true
  try {
    myRequests.value = await rechargeRequestApi.getMyRequests()
  } catch (error: any) {
    ElMessage.error(error.message || '加载充值申请记录失败')
  } finally {
    loadingRequests.value = false
  }
}

const getTransactionTypeLabel = (type: string) => {
  const labels: Record<string, string> = {
    RECHARGE: '充值',
    DEDUCT: '扣除',
    ADJUST: '调整'
  }
  return labels[type] || type
}

const getTransactionTagClass = (type: string) => {
  const classes: Record<string, string> = {
    RECHARGE: 'is-completed',
    DEDUCT: 'is-danger',
    ADJUST: 'is-pending'
  }
  return classes[type] || ''
}

const getRequestStatusLabel = (status: string) => {
  const labels: Record<string, string> = {
    PENDING: '待审核',
    APPROVED: '已通过',
    REJECTED: '已拒绝'
  }
  return labels[status] || status
}

const getRequestStatusClass = (status: string) => {
  const classes: Record<string, string> = {
    PENDING: 'is-pending',
    APPROVED: 'is-completed',
    REJECTED: 'is-danger'
  }
  return classes[status] || ''
}

const formatCurrency = (amount: number) => new Intl.NumberFormat('zh-CN', {
  style: 'currency',
  currency: 'CNY',
  minimumFractionDigits: 2
}).format(Number(amount))

const formatDateTime = (value: string) => {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  }).format(date)
}

const formatDateParts = (value: string) => {
  const formatted = formatDateTime(value)
  const separatorIndex = formatted.lastIndexOf(' ')
  if (separatorIndex < 0) return { date: formatted, time: '' }
  return {
    date: formatted.slice(0, separatorIndex),
    time: formatted.slice(separatorIndex + 1)
  }
}

const handleRechargeSuccess = () => {
  loadQuota()
  loadTransactions()
  loadMyRequests()
}

const switchToApiTab = () => {
  activeTab.value = 'api'
  loadApiKey()
}

const loadApiKey = async () => {
  loadingApiKey.value = true
  try {
    const res = await userApi.getMyApiKey()
    apiKeyData.value = res
  } catch (error: any) {
    console.error('加载 API Key 失败', error)
  } finally {
    loadingApiKey.value = false
  }
}

// 后端 context-path 为 /api，nginx 与 vite 也只代理 /api/ 前缀，示例 URL 必须带上 /api
const currentBaseUrl = computed(() => {
  if (typeof window !== 'undefined' && window.location && window.location.origin) {
    return `${window.location.origin}/api`
  }
  return 'http://localhost:9090/api'
})

const submitCategoryTab = ref<'NORMAL' | 'VAT_SPECIAL'>('NORMAL')

const exampleApiKey = computed(() => apiKeyData.value.apiKey || 'your_api_key')

interface InvoiceExample {
  id: number
  outTradeNo: string
  invoiceCategory: 'NORMAL' | 'VAT_SPECIAL'
  feeRate: string
  deductedQuota: string
  remark: string
  status: 'PENDING' | 'COMPLETED' | 'CANCELLED'
  fileName: string | null
  createdAt: string
  completedAt: string | null
}

// 与后端 OpenInvoiceResponse 字段保持一致；金额按两位小数原样展示，所以不用 JSON.stringify
const buildInvoiceResp = (message: string, invoice: InvoiceExample) => {
  const str = (value: string | null) => (value === null ? 'null' : `"${value}"`)
  return `{
  "code": 200,
  "message": "${message}",
  "data": {
    "id": ${invoice.id},
    "outTradeNo": "${invoice.outTradeNo}",
    "companyName": "测试企业有限公司",
    "taxNumber": "91110000MA00000000",
    "specification": "标准版",
    "unit": "项",
    "quantity": 2,
    "unitPrice": 250.00,
    "amount": 500.00,
    "invoiceType": "技术服务费",
    "invoiceCategory": "${invoice.invoiceCategory}",
    "sellerCompany": "DEFAULT",
    "taxRate": "${invoice.invoiceCategory === 'VAT_SPECIAL' ? '6%' : 'EXEMPT'}",
    "feeRate": ${invoice.feeRate},
    "deductedQuota": ${invoice.deductedQuota},
    "remark": "${invoice.remark}",
    "status": "${invoice.status}",
    "submissionType": "API",
    "redFlushStatus": "NONE",
    "redFlushReason": null,
    "redFlushRemark": null,
    "redFlushApplyTime": null,
    "redFlushCompleteTime": null,
    "downloadable": ${invoice.status === 'COMPLETED'},
    "fileName": ${str(invoice.fileName)},
    "createdAt": "${invoice.createdAt}",
    "completedAt": ${str(invoice.completedAt)}
  },
  "traceId": "9f7b4946-b33a-44c1-845b-7b08219ab12e"
}`
}

const normalInvoiceExample: InvoiceExample = {
  id: 1024,
  outTradeNo: 'ORDER_20260828001',
  invoiceCategory: 'NORMAL',
  feeRate: '0.0300',
  deductedQuota: '15.00',
  remark: '外部系统自动化推单',
  status: 'PENDING',
  fileName: null,
  createdAt: '2026-08-28T14:00:00',
  completedAt: null
}

const snippetSubmitReq = computed(() => {
  const isSpecial = submitCategoryTab.value === 'VAT_SPECIAL'
  const outTradeNo = isSpecial ? 'ORDER_20260828002' : 'ORDER_20260828001'
  return `curl -X POST "${currentBaseUrl.value}/open/v1/invoices" \\
  -H "Content-Type: application/json" \\
  -H "X-API-KEY: ${exampleApiKey.value}" \\
  -H "Idempotency-Key: idem-${outTradeNo}" \\
  -d '{
    "outTradeNo": "${outTradeNo}",
    "companyName": "测试企业有限公司",
    "taxNumber": "91110000MA00000000",
    "specification": "标准版",
    "unit": "项",
    "quantity": 2,
    "unitPrice": 250.00,
    "amount": 500.00,
    "invoiceType": "技术服务费",
    "invoiceCategory": "${isSpecial ? 'VAT_SPECIAL' : 'NORMAL'}",
    "sellerCompany": "DEFAULT",
    "taxRate": "${isSpecial ? '6%' : 'EXEMPT'}",
    "remark": "${isSpecial ? '外部系统自动化推单(专票)' : '外部系统自动化推单'}"
  }'`
})

const snippetSubmitResp = computed(() => {
  if (submitCategoryTab.value === 'VAT_SPECIAL') {
    return buildInvoiceResp('申请成功', {
      ...normalInvoiceExample,
      id: 1025,
      outTradeNo: 'ORDER_20260828002',
      invoiceCategory: 'VAT_SPECIAL',
      feeRate: '0.1000',
      deductedQuota: '50.00',
      remark: '外部系统自动化推单(专票)',
      createdAt: '2026-08-28T14:05:00'
    })
  }
  return buildInvoiceResp('申请成功', normalInvoiceExample)
})

const snippetBatchReq = computed(() => `curl -X POST "${currentBaseUrl.value}/open/v1/invoices/batch" \\
  -H "Content-Type: application/json" \\
  -H "X-API-KEY: ${exampleApiKey.value}" \\
  -H "Idempotency-Key: batch-20260828-0001" \\
  -d '{
    "duplicateInvoiceRequest": false,
    "items": [
      {
        "rowNumber": 1,
        "companyName": "测试企业有限公司",
        "taxNumber": "91110000MA00000000",
        "specification": "标准版",
        "unit": "项",
        "quantity": "2",
        "unitPrice": "250.00",
        "amount": "500.00",
        "invoiceType": "技术服务费",
        "invoiceCategory": "NORMAL"
      },
      {
        "rowNumber": 2,
        "companyName": "示例科技有限公司",
        "taxNumber": "91310000MA00000001",
        "unit": "次",
        "amount": "1200.00",
        "invoiceType": "计算服务费",
        "invoiceCategory": "VAT_SPECIAL"
      }
    ]
  }'`)

const snippetBatchResp = `// HTTP 200：整批成功
{
  "code": 200,
  "message": "批量申请成功",
  "data": {
    "batchId": 88,
    "total": 2,
    "successCount": 2,
    "failureCount": 0,
    "totalAmount": "1700.00",
    "items": [
      { "rowNumber": 1, "invoiceId": 1026, "status": "SUCCESS", "message": "申请成功" },
      { "rowNumber": 2, "invoiceId": 1027, "status": "SUCCESS", "message": "申请成功" }
    ]
  }
}

// HTTP 422：任一行校验失败，整批回滚、不扣额度
{
  "code": 42202,
  "message": "批量申请包含无效数据",
  "data": [
    {
      "rowNumber": 2,
      "field": "amount",
      "code": 42202,
      "message": "开票金额格式不正确，应为最多 10 位整数和 2 位小数"
    }
  ]
}`

const snippetQueryReq = computed(() => `curl -X GET "${currentBaseUrl.value}/open/v1/invoices/by-out-trade-no/ORDER_20260828001" \\
  -H "X-API-KEY: ${exampleApiKey.value}"`)

const snippetQueryResp = computed(() => buildInvoiceResp('success', {
  ...normalInvoiceExample,
  status: 'COMPLETED',
  fileName: 'invoice_1024.png',
  completedAt: '2026-08-28T14:15:00'
}))

const snippetDownloadReq = computed(() => `curl -X GET "${currentBaseUrl.value}/open/v1/invoices/by-out-trade-no/ORDER_20260828001/download" \\
  -H "X-API-KEY: ${exampleApiKey.value}" \\
  --fail -o invoice_ORDER_20260828001.png`)

const snippetCancelReq = computed(() => `curl -X POST "${currentBaseUrl.value}/open/v1/invoices/by-out-trade-no/ORDER_20260828001/cancel" \\
  -H "X-API-KEY: ${exampleApiKey.value}"`)

const snippetCancelByIdReq = computed(() => `curl -X POST "${currentBaseUrl.value}/open/v1/invoices/1024/cancel" \\
  -H "X-API-KEY: ${exampleApiKey.value}"`)

const snippetCancelResp = computed(() => buildInvoiceResp('取消成功', {
  ...normalInvoiceExample,
  status: 'CANCELLED'
}))

const snippetQuotaReq = computed(() => `curl -X GET "${currentBaseUrl.value}/open/v1/quota" \\
  -H "X-API-KEY: ${exampleApiKey.value}"`)

const snippetQuotaResp = computed(() => `{
  "code": 200,
  "message": "success",
  "data": {
    "balance": 18500.00,
    "totalRecharged": 20000.00,
    "totalDeducted": 1500.00
  }
}`)

const snippetSealUploadReq = computed(() => `curl -X POST "${currentBaseUrl.value}/open/v1/documents" \\
  -H "X-API-KEY: ${exampleApiKey.value}" \\
  -H "Idempotency-Key: seal-ORDER_20260828001" \\
  -F "file=@./contract.pdf" \\
  -F "sealAmount=5000.00" \\
  -F "sealCompany=成都毗朵文化传播有限公司"`)

const snippetSealUploadResp = computed(() => `{
  "code": 200,
  "message": "文件上传成功，等待盖章处理",
  "data": {
    "id": 501,
    "sourceFileName": "contract.pdf",
    "sourceFileSize": 102400,
    "sourceFileExt": "pdf",
    "sealCompany": "成都毗朵文化传播有限公司",
    "sealAmount": 5000.00,
    "feeAmount": 50.00,
    "status": "PENDING",
    "rejectReason": null,
    "downloadable": false,
    "sealedFileName": null,
    "sealedFileSize": null,
    "createdAt": "2026-08-28T14:00:00",
    "completedAt": null,
    "updatedAt": "2026-08-28T14:00:00"
  }
}`)

const snippetSealOtherReq = computed(() => {
  const key = exampleApiKey.value
  return `# 查询已完成的盖章文件
curl -X GET "${currentBaseUrl.value}/open/v1/documents?status=COMPLETED" \\
  -H "X-API-KEY: ${key}"

# 撤销待盖章申请（原样退回该工单扣除的服务费）
curl -X POST "${currentBaseUrl.value}/open/v1/documents/501/cancel" \\
  -H "X-API-KEY: ${key}"

# 下载盖章后的文件
curl -X GET "${currentBaseUrl.value}/open/v1/documents/501/download" \\
  -H "X-API-KEY: ${key}" \\
  --fail -o sealed_501.pdf`
})

const snippetErrorResp = `// HTTP 400：发票余额不足（盖章额度不足时 message 为「盖章额度不足，请先充值」）
{
  "code": 40002,
  "message": "余额不足，当前余额：¥12.00，本次需扣除：¥15.00",
  "data": null,
  "traceId": "fa9d2b2c-3491-4d79-9014-5efc1c911001"
}

// HTTP 409：同一 outTradeNo / Idempotency-Key 再次提交，但请求内容（含规格型号、单位）与首次不一致
{
  "code": 40902,
  "message": "Idempotency-Key 已用于其他发票申请",
  "data": null,
  "traceId": "48b1d40c-e208-4c6c-99a6-d36e2f7b4946"
}

// HTTP 429：触发频率限制，响应头同时返回 Retry-After: 18
// data 为建议等待的秒数，请等待后再重试，不要立即重放
{
  "code": 42902,
  "message": "发票申请提交过于频繁，请稍后再试",
  "data": 18,
  "traceId": "79b32943-4dc3-4a16-9285-1adbe3ce8c97"
}`

const handleCopyText = async (text: string, label: string = '内容') => {
  let copied = false
  if (navigator.clipboard && navigator.clipboard.writeText) {
    try {
      await navigator.clipboard.writeText(text)
      copied = true
    } catch {
      // Fall through to textarea fallback
    }
  }
  if (!copied) {
    try {
      const textarea = document.createElement('textarea')
      textarea.value = text
      textarea.setAttribute('readonly', '')
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      copied = document.execCommand('copy')
      document.body.removeChild(textarea)
    } catch {
      copied = false
    }
  }
  if (copied) {
    ElMessage.success(`${label}已复制到剪贴板`)
  } else {
    ElMessage.error('复制失败，请手动复制')
  }
}

const handleCopyApiKey = (key: string) => {
  handleCopyText(key, 'API Key')
}

const handleGenerateApiKey = async () => {
  if (apiKeyGenerating.value) return
  const isReset = Boolean(apiKeyData.value.apiKey)
  if (isReset) {
    try {
      await ElMessageBox.confirm(
        '重置后旧 API Key 将立即失效，您的外部系统接口调用将中断。确定要生成新的 API Key 吗？',
        '重置 API Key 警告',
        {
          confirmButtonText: '确定重置',
          cancelButtonText: '取消',
          type: 'warning'
        }
      )
    } catch {
      return
    }
  }

  apiKeyGenerating.value = true
  try {
    const res = await userApi.generateMyApiKey()
    apiKeyData.value = res
    ElMessage.success(isReset ? 'API Key 重置成功' : 'API Key 生成成功')
  } catch (error: any) {
    ElMessage.error(error?.message || '生成 API Key 失败')
  } finally {
    apiKeyGenerating.value = false
  }
}

const handleToggleApiKeyStatus = async (enabled: boolean) => {
  if (apiKeyStatusLoading.value) return
  apiKeyStatusLoading.value = true
  try {
    const res = await userApi.updateMyApiKeyStatus(enabled)
    apiKeyData.value = res
    ElMessage.success(enabled ? 'API Key 已启用' : 'API Key 已禁用')
  } catch (error: any) {
    ElMessage.error(error?.message || '更新 API Key 状态失败')
  } finally {
    apiKeyStatusLoading.value = false
  }
}

let quotaInvoiceBroadcastChannel: BroadcastChannel | null = null

const handleRefreshQuotaOnProcessed = () => {
  loadQuota()
  loadTransactions()
}

let quotaDocBroadcastChannel: BroadcastChannel | null = null

const handleDocEvent = () => {
  loadQuota()
}

onMounted(() => {
  loadQuota()
  loadTransactions()
  loadMyRequests()

  if (typeof window !== 'undefined' && 'BroadcastChannel' in window) {
    try {
      quotaInvoiceBroadcastChannel = new BroadcastChannel('bobapi-invoice-events')
      quotaInvoiceBroadcastChannel.onmessage = (event) => {
        if (event.data?.type === 'invoice-red-flush-processed') {
          handleRefreshQuotaOnProcessed()
        }
      }

      quotaDocBroadcastChannel = new BroadcastChannel('bobapi-document-events')
      quotaDocBroadcastChannel.onmessage = () => {
        handleDocEvent()
      }
    } catch (_) {}
  }
  window.addEventListener('invoice-red-flush-processed', handleRefreshQuotaOnProcessed)
  window.addEventListener('document-updated', handleDocEvent)
  window.addEventListener('recharge-reviewed', handleDocEvent)
})

onBeforeUnmount(() => {
  if (quotaInvoiceBroadcastChannel) {
    quotaInvoiceBroadcastChannel.close()
    quotaInvoiceBroadcastChannel = null
  }
  if (quotaDocBroadcastChannel) {
    quotaDocBroadcastChannel.close()
    quotaDocBroadcastChannel = null
  }
  window.removeEventListener('invoice-red-flush-processed', handleRefreshQuotaOnProcessed)
  window.removeEventListener('document-updated', handleDocEvent)
  window.removeEventListener('recharge-reviewed', handleDocEvent)
})
</script>

<style scoped>
.quota-stats-grid {
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1080px) {
  .quota-stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .quota-stats-grid {
    grid-template-columns: 1fr;
  }
}

.record-id-box {
  display: flex;
  align-items: center;
  gap: 6px;
}

.req-type-tag {
  font-size: 11px;
  padding: 0 4px;
  height: 20px;
  line-height: 18px;
}

.record-id {
  display: inline-flex;
  padding: 4px 7px;
  color: #61716b;
  background: #f1f5f3;
  border: 1px solid #e1e9e6;
  border-radius: 5px;
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 11px;
  font-weight: 650;
  letter-spacing: 0.02em;
}

.status-tag.is-danger {
  color: #c9463d;
  background: #fdf2f1;
}

.amount-positive {
  color: #12715b;
}

.amount-negative {
  color: #c9463d;
}

.text-muted {
  color: var(--color-text-muted);
}

.remark-cell {
  color: var(--color-text);
  font-size: 13px;
}

.records-panel {
  overflow: hidden;
}

.records-table :deep(.el-table__row td) {
  transition: background-color 180ms ease;
}

.records-table :deep(.el-table__row:hover td) {
  background: #f5faf8 !important;
}

.date-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  color: var(--color-text-secondary);
  font-variant-numeric: tabular-nums;
}

.date-cell small {
  color: var(--color-text-muted);
  font-size: 11px;
}

.mobile-records {
  display: none;
}

.balance-card {
  position: relative;
}

.balance-card :deep(.spotlight-card) {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
}

.balance-recharge-btn {
  position: absolute;
  top: 18px;
  right: 18px;
  border-radius: 6px;
  font-weight: 550;
}

.tab-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
}

.header-tabs {
  display: flex;
  align-items: center;
  gap: 6px;
  background: var(--color-surface-soft, #f4f7f6);
  padding: 4px;
  border-radius: 8px;
}

.panel-right-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.guide-help-button {
  font-size: 13px;
  color: var(--color-primary);
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.guide-help-button:hover {
  color: var(--color-primary-hover);
}

.recharge-action-btn {
  font-weight: 600;
  border-radius: 6px;
}

.tab-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 14px;
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  font-size: 13px;
  font-weight: 550;
  border-radius: 6px;
  cursor: pointer;
  transition: all 160ms ease;
}

.tab-btn:hover {
  color: var(--color-text);
}

.tab-btn.is-active {
  background: var(--color-surface);
  color: var(--color-primary);
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
}

.tab-icon {
  display: flex;
  align-items: center;
}

.pending-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 4px;
  font-size: 11px;
  color: #fff;
  background: #c9463d;
  border-radius: 9px;
  line-height: 1;
}

.screenshot-thumb {
  width: 44px;
  height: 44px;
  border-radius: 6px;
  border: 1px solid var(--color-border);
  cursor: pointer;
}

.danger-note {
  color: #c9463d;
  font-size: 13px;
  font-weight: 550;
}

/* OpenAPI 页面样式 */
.api-dev-tab-content {
  padding: 20px;
}

.api-key-panel {
  background: var(--color-surface-subtle, #f8faf9);
  border: 1px solid var(--color-border);
  border-radius: 12px;
  padding: 24px;
  margin-bottom: 24px;
}

.api-key-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.api-key-title {
  font-size: 16px;
  font-weight: 600;
  margin: 0 0 6px 0;
}

.api-key-subtitle {
  font-size: 13px;
  color: var(--color-text-secondary);
  margin: 0;
}

.api-key-controls {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.api-key-input {
  flex: 1;
  max-width: 480px;
  min-width: 200px;
}

.api-key-btns {
  display: flex;
  gap: 8px;
  align-items: center;
}

.api-key-switch-row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}

.api-key-hint {
  color: var(--color-text-muted);
  font-size: 12px;
}

/* OpenAPI 接口文档与示例样式 */
.openapi-guide-card {
  background: var(--color-surface);
  border: 1px solid var(--color-border);
  border-radius: 12px;
  padding: 24px;
}

.openapi-guide-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 24px;
  flex-wrap: wrap;
}

.openapi-title {
  font-size: 16px;
  font-weight: 650;
  margin: 0 0 6px 0;
  color: var(--color-text);
}

.openapi-desc {
  font-size: 13px;
  color: var(--color-text-secondary);
  margin: 0;
  line-height: 1.6;
}

.openapi-base-url-badge {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
  border-radius: 8px;
  font-size: 12px;
  white-space: nowrap;
}

.openapi-base-url-badge .badge-label {
  color: var(--color-text-muted);
  font-weight: 500;
}

.openapi-base-url-badge code {
  color: var(--color-primary);
  font-weight: 600;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
}

.api-doc-item {
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
  border-radius: 10px;
  padding: 18px 20px;
  margin-bottom: 20px;
}

.api-item-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.api-item-header-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.api-category-toggle {
  display: inline-flex;
  align-items: center;
  background: var(--color-surface);
  border: 1px solid var(--color-border);
  border-radius: 6px;
  padding: 2px;
  gap: 2px;
}

.category-btn {
  border: none;
  background: transparent;
  padding: 4px 10px;
  font-size: 11.5px;
  border-radius: 4px;
  cursor: pointer;
  color: var(--color-text-secondary);
  font-weight: 500;
  transition: all 160ms ease;
}

.category-btn:hover {
  color: var(--color-text);
}

.category-btn.is-active {
  background: var(--color-primary);
  color: #ffffff;
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.1);
}

.api-quota-rules-card {
  background: var(--color-surface);
  border: 1px solid var(--color-border);
  border-radius: 8px;
  padding: 12px 14px;
  margin-bottom: 14px;
}

.rules-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}

.rules-badge {
  font-size: 11px;
  font-weight: 600;
  background: #ecfdf5;
  color: #059669;
  border: 1px solid #a7f3d0;
  padding: 1px 6px;
  border-radius: 4px;
}

.rules-title {
  font-size: 12.5px;
  color: var(--color-text);
}

.rules-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.rule-box {
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
  border-radius: 6px;
  padding: 10px 12px;
  cursor: pointer;
  transition: all 180ms ease;
}

.rule-box:hover {
  border-color: #38bdf8;
}

.rule-box.is-selected {
  border-color: #0284c7;
  background: rgba(2, 132, 199, 0.04);
  box-shadow: 0 0 0 1px #0284c7;
}

.rule-box-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 6px;
}

.rule-type-tag {
  font-size: 12px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
}

.rule-type-tag.normal {
  background: #e0f2fe;
  color: #0369a1;
}

.rule-type-tag.special {
  background: #fef3c7;
  color: #b45309;
}

.rule-code {
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 11px;
  color: var(--color-text-muted);
}

.rule-rate {
  font-size: 12px;
  color: var(--color-text-secondary);
  margin-bottom: 4px;
}

.multiplier-num {
  color: #0284c7;
  font-size: 13px;
}

.multiplier-num.special {
  color: #d97706;
  font-size: 13px;
}

.rule-calc-example {
  font-size: 11.5px;
  color: var(--color-text-muted);
  line-height: 1.45;
}

.rules-refund-tip {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed var(--color-border);
  font-size: 12px;
  color: var(--color-text-secondary);
  display: flex;
  align-items: flex-start;
  gap: 6px;
  line-height: 1.5;
}

.api-rule-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  color: var(--color-text-secondary);
  line-height: 1.6;
}

.api-rule-list li + li {
  margin-top: 4px;
}

.api-sub-tip-desc {
  font-size: 12px;
  color: var(--color-text-secondary);
  line-height: 1.5;
  margin-top: 4px;
}

.http-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 8px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.5px;
  font-family: 'SFMono-Regular', Consolas, monospace;
}

.http-badge.post {
  background: #0284c7;
  color: #ffffff;
}

.http-badge.get {
  background: #059669;
  color: #ffffff;
}

.http-badge.error {
  background: #dc2626;
  color: #ffffff;
}

.api-item-title {
  font-size: 14px;
  font-weight: 650;
  color: var(--color-text);
}

.api-item-path {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 12px;
  color: var(--color-text-muted);
  background: rgba(0, 0, 0, 0.04);
  padding: 2px 6px;
  border-radius: 4px;
}

.api-item-desc {
  font-size: 13px;
  color: var(--color-text-secondary);
  margin: 0 0 14px 0;
  line-height: 1.6;
}

.inline-code {
  background: rgba(0, 0, 0, 0.06);
  padding: 2px 6px;
  border-radius: 4px;
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 12px;
  color: var(--color-text);
}

.api-code-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.code-box {
  background: #181825;
  border: 1px solid #313244;
  border-radius: 8px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.code-box-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  background: #1e1e2e;
  border-bottom: 1px solid #313244;
}

.code-box-title {
  font-size: 12px;
  font-weight: 600;
  color: #cdd6f4;
  letter-spacing: 0.2px;
}

.code-copy-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  font-size: 11px;
  color: #a6adc8;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 4px;
  cursor: pointer;
  transition: all 160ms ease;
}

.code-copy-btn:hover {
  background: rgba(255, 255, 255, 0.16);
  color: #ffffff;
}

.code-box-content {
  margin: 0;
  padding: 12px 14px;
  font-size: 12px;
  line-height: 1.55;
  color: #cdd6f4;
  overflow-x: auto;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, Courier, monospace;
  white-space: pre;
}

.api-sub-tip {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--color-border);
}

.api-sub-tip-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-secondary);
  margin-bottom: 6px;
}

/* 移动端媒体查询适配 */
@media (max-width: 768px) {
  .desktop-records {
    display: none;
  }

  .mobile-records {
    display: grid;
    gap: 12px;
    padding: 14px;
    background: #f7f9f8;
  }

  .quota-record-card {
    padding: 14px 16px;
    background: var(--color-surface);
    border: 1px solid var(--color-border);
    border-radius: 8px;
    box-shadow: 0 4px 12px rgba(24, 39, 34, 0.04);
  }

  .record-card-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding-bottom: 10px;
    border-bottom: 1px solid var(--color-border);
    gap: 10px;
  }

  .record-id-wrap {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .record-time {
    color: var(--color-text-muted);
    font-size: 11px;
  }

  .quota-card-details {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px 12px;
    margin-top: 10px;
  }

  .detail-item {
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .detail-item.full-width {
    grid-column: 1 / -1;
  }

  .detail-label {
    color: var(--color-text-muted);
    font-size: 11px;
    font-weight: 600;
  }

  .mobile-screenshot-thumb {
    width: 60px;
    height: 60px;
    border-radius: 6px;
    border: 1px solid var(--color-border);
    cursor: pointer;
  }

  .header-tabs {
    width: 100%;
    overflow-x: auto;
    flex-wrap: nowrap;
    -webkit-overflow-scrolling: touch;
  }

  .tab-btn {
    white-space: nowrap;
    flex-shrink: 0;
    padding: 6px 10px;
    font-size: 12px;
  }

  .panel-right-actions {
    width: 100%;
    gap: 8px;
  }

  .panel-right-actions .filter-control {
    flex: 1;
  }

  .panel-right-actions .tax-flow-entry {
    flex: 1 1 100%;
    width: 100% !important;
  }

  .panel-right-actions .filter-control .el-select {
    width: 100% !important;
  }

  .panel-right-actions .recharge-action-btn {
    flex: 1;
  }

  .api-dev-tab-content {
    padding: 12px;
  }

  .api-key-panel {
    padding: 16px;
  }

  .api-key-controls {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
  }

  .api-key-input {
    max-width: 100%;
  }

  .api-key-btns {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 8px;
    width: 100%;
  }

  .api-key-btns .el-button {
    width: 100%;
    margin-left: 0 !important;
  }

  .openapi-guide-card {
    padding: 16px;
  }

  .api-category-toggle {
    width: 100%;
    justify-content: stretch;
    margin-top: 6px;
  }

  .api-category-toggle .category-btn {
    flex: 1;
    text-align: center;
  }

  .rules-grid {
    grid-template-columns: 1fr;
  }

  .api-code-grid {
    grid-template-columns: 1fr;
  }
}
</style>
