<template>
  <div class="user-document-page">
    <AppHeader title="证明文件盖章管理" />

    <main class="main-content">
      <!-- 顶部盖章钱包卡片与概览 -->
      <section class="overview-grid">
        <div class="stat-card balance-card">
          <div class="stat-header">
            <span class="stat-icon-badge">
              <el-icon><Wallet /></el-icon>
            </span>
            <div class="stat-meta">
              <span class="stat-label">盖章钱包可用额度</span>
              <div class="balance-display">
                <span class="currency-symbol">¥</span>
                <span class="balance-number">{{ formatMoney(sealQuota.balance) }}</span>
              </div>
            </div>
          </div>
          <div class="stat-footer">
            <div class="quota-count-tag">
              按最低起步价 ¥{{ MIN_SEAL_FEE }} 约可盖章 <strong>{{ sealQuota.availableCount || 0 }}</strong> 次
            </div>
            <el-button type="primary" size="default" :icon="Plus" class="recharge-btn" @click="openRechargeDialog">
              充值盖章额度
            </el-button>
          </div>
        </div>

        <div class="stat-card mini-stat">
          <div class="mini-header">
            <el-icon class="icon-pending"><Clock /></el-icon>
            <span class="stat-label">待盖章交付</span>
          </div>
          <div class="stat-value text-warning">{{ pendingCount }}</div>
          <div class="stat-hint">发票方处理中</div>
        </div>

        <div class="stat-card mini-stat">
          <div class="mini-header">
            <el-icon class="icon-success"><CircleCheck /></el-icon>
            <span class="stat-label">已盖章交付</span>
          </div>
          <div class="stat-value text-success">{{ completedCount }}</div>
          <div class="stat-hint">支持随时下载与查验</div>
        </div>

        <div class="stat-card mini-stat">
          <div class="mini-header">
            <el-icon class="icon-info"><DocumentChecked /></el-icon>
            <span class="stat-label">累计盖章支出</span>
          </div>
          <div class="stat-value">¥ {{ formatMoney(sealQuota.totalDeducted) }}</div>
          <div class="stat-hint">共计扣费记录</div>
        </div>
      </section>

      <!-- 核心直接上传区域（极简无表单） -->
      <section class="upload-section-card">
        <div class="section-heading">
          <div>
            <h2>选择公司 · 填写金额 · 上传送盖</h2>
            <p class="section-desc">先选择盖章公司并填写需盖章文件的金额，再上传证明原件，系统按所选公司的标准自动扣除服务费，发票方盖章后将上传交付。</p>
          </div>
        </div>

        <div class="seal-company-row">
          <span id="seal-company-label" class="seal-amount-label"><span class="required-mark">*</span>盖章公司</span>
          <el-radio-group
            v-model="sealCompany"
            aria-labelledby="seal-company-label"
            data-testid="seal-company-select"
            class="seal-company-group"
            :disabled="isUploading"
          >
            <el-radio
              v-for="company in SEAL_COMPANIES"
              :key="company.name"
              :value="company.name"
              border
              class="seal-company-option"
            >
              <span class="seal-company-name">{{ company.name }}</span>
              <span class="seal-company-rule">{{ sealCompanyRuleText(company) }}</span>
            </el-radio>
          </el-radio-group>
        </div>

        <div class="seal-amount-row">
          <label class="seal-amount-label" for="seal-amount-input"><span class="required-mark">*</span>文件金额（元）</label>
          <el-input-number
            id="seal-amount-input"
            v-model="sealAmount"
            data-testid="seal-amount-input"
            :min="0.01"
            :max="9999999999.99"
            :precision="2"
            :step="100"
            :controls="false"
            placeholder="请输入需盖章文件的金额"
            class="seal-amount-input"
            :disabled="isUploading"
          />
          <div class="seal-fee-hint" :class="{ 'is-empty': sealFee === null }" data-testid="seal-fee-hint">
            <el-icon><InfoFilled /></el-icon>
            <span v-if="!selectedCompany">请先选择盖章公司，不同公司的服务费标准不同</span>
            <span v-else-if="sealFee === null">请填写文件金额：不足 ¥1,000 按起步价 ¥{{ selectedCompany.minFee }}，¥1,000 及以上按文件金额的 {{ selectedCompany.ratePercent }}% 计算</span>
            <span v-else>预计服务费：<strong>¥{{ formatMoney(sealFee) }}</strong>（{{ describeSealFee(sealAmount, selectedCompany) }}）</span>
          </div>
        </div>

        <el-upload
          class="direct-document-uploader"
          drag
          action="#"
          :auto-upload="false"
          :show-file-list="false"
          :on-change="handleFileSelected"
          :disabled="isUploading"
        >
          <div class="uploader-inner">
            <div class="upload-icon-circle">
              <el-icon v-if="!isUploading"><UploadFilled /></el-icon>
              <el-icon v-else class="is-loading"><Loading /></el-icon>
            </div>
            <div class="upload-prompt">
              <span v-if="!isUploading" class="primary-text">点击选择文件，或将证明原件拖拽到此处</span>
              <span v-else class="primary-text">正在上传文件并扣除服务费，请稍候...</span>
              <span class="sub-text">支持任意格式文件（PDF、Word、Excel、图片等均可），选择文件后按上方所选公司和文件金额扣费并提交</span>
            </div>
          </div>
        </el-upload>
      </section>

      <!-- 工单列表区域 -->
      <section class="table-card">
        <div class="table-header">
          <div class="table-title-group">
            <h3>我的盖章记录</h3>
            <span class="total-tag">共 {{ documents.length }} 笔</span>
          </div>
          <div class="table-filters">
            <el-radio-group v-model="filterStatus" size="default" @change="() => fetchDocuments()">
              <el-radio-button label="ALL">全部</el-radio-button>
              <el-radio-button label="PENDING">待盖章</el-radio-button>
              <el-radio-button label="COMPLETED">已交付</el-radio-button>
              <el-radio-button label="REJECTED">已驳回</el-radio-button>
              <el-radio-button label="CANCELLED">已取消</el-radio-button>
            </el-radio-group>
            <el-button :icon="Refresh" circle @click="refreshAll" />
          </div>
        </div>

        <el-table
          v-loading="loadingList"
          :data="documents"
          stripe
          class="document-table"
          empty-text="暂无证明文件盖章记录"
        >
          <el-table-column label="ID" prop="id" width="80" align="center" />
          
          <el-table-column label="待盖章原文件" min-width="220">
            <template #default="{ row }">
              <div class="file-name-cell">
                <el-icon class="file-icon"><Document /></el-icon>
                <div class="file-info-group">
                  <span class="file-title" :title="row.sourceFileName">{{ row.sourceFileName }}</span>
                  <span class="file-size-hint">{{ formatFileSize(row.sourceFileSize) }}</span>
                </div>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="盖章公司" min-width="200">
            <template #default="{ row }">
              <span v-if="row.sealCompany" class="seal-company-text" :title="row.sealCompany">{{ row.sealCompany }}</span>
              <span v-else class="seal-amount-text is-legacy" title="规则调整前提交的记录未选择盖章公司">{{ formatSealCompany(row.sealCompany) }}</span>
            </template>
          </el-table-column>

          <el-table-column label="文件金额" width="130" align="right">
            <template #default="{ row }">
              <span v-if="row.sealAmount != null" class="seal-amount-text">¥ {{ formatMoney(row.sealAmount) }}</span>
              <span v-else class="seal-amount-text is-legacy" title="规则调整前提交的记录未填写文件金额">—</span>
            </template>
          </el-table-column>

          <el-table-column label="服务费" width="110" align="center">
            <template #default="{ row }">
              <span class="fee-text">¥ {{ formatMoney(row.feeAmount) }}</span>
            </template>
          </el-table-column>

          <el-table-column label="提交时间" width="165" align="center">
            <template #default="{ row }">
              <span>{{ formatDateTime(row.createdAt) }}</span>
            </template>
          </el-table-column>

          <el-table-column label="工单状态" width="120" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.status === 'PENDING'" type="warning" effect="dark" round>待盖章</el-tag>
              <el-tag v-else-if="row.status === 'COMPLETED'" type="success" effect="dark" round>已完成</el-tag>
              <el-tag v-else-if="row.status === 'REJECTED'" type="danger" effect="light" round>已驳回</el-tag>
              <el-tag v-else-if="row.status === 'CANCELLED'" type="info" effect="plain" round>已取消</el-tag>
            </template>
          </el-table-column>

          <el-table-column label="交付成品文件" min-width="220">
            <template #default="{ row }">
              <div v-if="row.status === 'COMPLETED'" class="sealed-file-cell">
                <el-icon class="sealed-icon"><CircleCheck /></el-icon>
                <span class="sealed-name" :title="row.sealedFileName">{{ row.sealedFileName || '已交付' }}</span>
              </div>
              <div v-else-if="row.status === 'REJECTED'" class="reject-reason-cell">
                <el-tooltip :content="row.rejectReason || '未提供具体原因'" placement="top">
                  <span class="reject-text">原因: {{ row.rejectReason || '已驳回退款' }}</span>
                </el-tooltip>
              </div>
              <div v-else-if="row.status === 'CANCELLED'" class="cancelled-hint">
                <span>用户已撤销，款项已退回</span>
              </div>
              <div v-else class="pending-hint">
                <el-icon class="is-loading"><Loading /></el-icon>
                <span>发票方盖章中...</span>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="操作" width="220" fixed="right" align="center">
            <template #default="{ row }">
              <!-- 待盖章状态：支持撤销申请 -->
              <div v-if="row.status === 'PENDING'" class="actions-group">
                <el-button
                  type="primary"
                  link
                  size="small"
                  :icon="Download"
                  @click="handleDownloadSource(row)"
                >
                  原件
                </el-button>
                <el-popconfirm
:title="`撤销后将自动将 ¥${formatMoney(row.feeAmount)} 服务费退回至您的盖章钱包，确认撤销吗？`"
                  confirm-button-text="确认撤销"
                  cancel-button-text="取消"
                  confirm-button-type="danger"
                  @confirm="handleCancelDocument(row)"
                >
                  <template #reference>
                    <el-button type="danger" link size="small" :icon="CloseBold">
                      撤销
                    </el-button>
                  </template>
                </el-popconfirm>
              </div>

              <!-- 已完成状态：支持下载交付文件、在线预览 -->
              <div v-else-if="row.status === 'COMPLETED'" class="actions-group">
                <el-button
                  type="primary"
                  size="small"
                  :icon="View"
                  @click="handlePreviewSealed(row)"
                >
                  预览
                </el-button>
                <el-button
                  type="success"
                  size="small"
                  :icon="Download"
                  @click="handleDownloadSealed(row)"
                >
                  下载交付
                </el-button>
              </div>

              <!-- 其他状态：允许下载原始备份 -->
              <div v-else class="actions-group">
                <el-button
                  type="info"
                  link
                  size="small"
                  :icon="Download"
                  @click="handleDownloadSource(row)"
                >
                  原件备份
                </el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </section>
    </main>

    <!-- 充值盖章额度弹窗 -->
    <el-dialog
      v-model="showRechargeDialog"
      title="充值盖章钱包额度"
      width="520px"
      :close-on-click-modal="false"
      destroy-on-close
      class="recharge-dialog"
      @close="handleRechargeDialogClose"
    >
      <el-form
        ref="rechargeFormRef"
        :model="rechargeForm"
        :rules="rechargeRules"
        label-position="top"
        @submit.prevent="handleSubmitRecharge"
      >
        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="recharge-intro-alert"
        >
          <template #title>
            <span>盖章服务费按所选盖章公司计算：文化传播公司不足 ¥1,000 按起步价 <strong>¥10.00</strong>、¥1,000 及以上按 <strong>1%</strong>；科技公司不足 ¥1,000 按起步价 <strong>¥20.00</strong>、¥1,000 及以上按 <strong>2%</strong>。充值金额将 1:1 存入您的独立盖章钱包中，工单驳回或撤销时全额自动退还。</span>
          </template>
        </el-alert>

        <el-form-item label="充值金额 (元)" prop="feeAmount" style="margin-top: 16px;">
          <div class="quick-amounts">
            <el-button
              v-for="amt in [50, 100, 200, 500]"
              :key="amt"
              size="small"
              :type="rechargeForm.feeAmount === amt ? 'primary' : 'default'"
              @click="rechargeForm.feeAmount = amt"
            >
              ¥{{ amt }}
            </el-button>
          </div>
          <el-input-number
            v-model="rechargeForm.feeAmount"
            :min="10"
            :max="29999"
            :step="10"
            :precision="2"
            controls-position="right"
            style="width: 100%; margin-top: 8px;"
            placeholder="请输入充值金额"
          />
          <span class="form-hint">按起步价 ¥10 计，约可盖章 <strong>{{ Math.floor((rechargeForm.feeAmount || 0) / 10) }}</strong> 次</span>
        </el-form-item>

        <el-form-item label="转账付款截图凭证" prop="screenshotUrl">
          <div v-if="displayProofUrl" class="proof-card">
            <div class="proof-card-header">
              <div class="proof-status-label">
                <i class="status-dot-success" />
                <span>{{ uploadingProof ? '凭证正在上传中...' : '凭证已就绪（点击图片可全屏放大）' }}</span>
              </div>
              <div class="proof-card-actions">
                <el-button size="small" type="primary" link :icon="UploadFilled" :disabled="uploadingProof" @click="triggerProofFileInput">
                  更换凭证
                </el-button>
                <el-button size="small" type="danger" link :icon="Delete" :disabled="uploadingProof" @click="removeProof">
                  移除重新上传
                </el-button>
              </div>
            </div>
            <div class="proof-img-container" v-loading="uploadingProof">
              <el-image
                :src="displayProofUrl"
                fit="contain"
                class="proof-img"
                :preview-src-list="[displayProofUrl]"
                preview-teleported
              >
                <template #placeholder>
                  <div class="proof-img-loading">
                    <el-icon class="is-loading"><Loading /></el-icon>
                    <span>凭证加载中...</span>
                  </div>
                </template>
                <template #error>
                  <div class="proof-img-error">
                    <el-icon :size="24"><Picture /></el-icon>
                    <span>图片加载失败，请重新上传</span>
                  </div>
                </template>
              </el-image>
            </div>
          </div>
          <el-upload
            v-else
            class="proof-uploader"
            drag
            action="#"
            :auto-upload="false"
            :show-file-list="false"
            accept=".jpg,.jpeg,.png,.webp"
            :on-change="handleProofUpload"
            :disabled="uploadingProof"
          >
            <div class="proof-upload-box">
              <el-icon v-if="!uploadingProof" class="upload-icon"><UploadFilled /></el-icon>
              <el-icon v-else class="upload-icon is-loading"><Loading /></el-icon>
              <div class="upload-text">
                <span>{{ uploadingProof ? '凭证上传中...' : '点击或将转账截图拖拽到此处' }}</span>
                <small>支持 JPG / PNG / WEBP 格式，单张不超过 5MB</small>
              </div>
            </div>
          </el-upload>

          <!-- 隐藏的文件选择器（用于更换凭证） -->
          <input
            ref="proofFileInputRef"
            type="file"
            accept=".jpg,.jpeg,.png,.webp"
            style="display: none"
            @change="handleHiddenFileInputChange"
          />
        </el-form-item>

        <el-form-item label="充值备注（可选）">
          <el-input
            v-model="rechargeForm.remark"
            maxlength="200"
            placeholder="可填写转账单号或公司名称等"
            show-word-limit
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <span class="dialog-footer">
          <el-button @click="handleRechargeDialogClose">取消</el-button>
          <el-button type="primary" :loading="submittingRecharge || uploadingProof" @click="handleSubmitRecharge">
            提交充值审核
          </el-button>
        </span>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CircleCheck,
  Clock,
  CloseBold,
  Delete,
  Document,
  DocumentChecked,
  Download,
  InfoFilled,
  Loading,
  Picture,
  Plus,
  Refresh,
  UploadFilled,
  View,
  Wallet
} from '@element-plus/icons-vue'
import AppHeader from '@/components/AppHeader.vue'
import { sealDocumentApi, type SealDocument, type UserSealQuota } from '@/api/sealDocument'
import { rechargeRequestApi } from '@/api/rechargeRequest'
import { getImageUrl } from '@/utils/imageUrl'
import { generateIdempotencyKey } from '@/utils/idempotency'
import { calculateSealFee, describeSealFee, isValidSealAmount, MIN_SEAL_FEE } from '@/utils/sealFee'
import { findSealCompany, formatSealCompany, SEAL_COMPANIES, sealCompanyRuleText } from '@/utils/sealCompany'
import { saveBlobResponse } from '@/utils/download'

// 钱包额度
const route = useRoute()
const sealQuota = reactive<UserSealQuota>({
  id: 0,
  userId: 0,
  balance: 0,
  totalRecharged: 0,
  totalDeducted: 0,
  availableCount: 0,
  updatedAt: ''
})

// 列表与加载
const documents = ref<SealDocument[]>([])
const loadingList = ref(false)
const filterStatus = ref('ALL')
const isUploading = ref(false)
/** 盖章公司全称（必选），服务费标准随公司不同 */
const sealCompany = ref<string | undefined>(undefined)
const selectedCompany = computed(() => findSealCompany(sealCompany.value))
/** 需盖章文件的金额（元），服务费 = max(所选公司起步价, 金额 × 所选公司费率) */
const sealAmount = ref<number | undefined>(undefined)
const sealFee = computed(() => calculateSealFee(sealAmount.value, selectedCompany.value))

// 充值弹窗
const showRechargeDialog = ref(false)
const uploadingProof = ref(false)
const submittingRecharge = ref(false)
const rechargeFormRef = ref()
const proofFileInputRef = ref<HTMLInputElement>()
const localProofUrl = ref('')
const rechargeForm = reactive({
  feeAmount: 50,
  screenshotUrl: '',
  remark: ''
})
const rechargeRules = {
  feeAmount: [
    { required: true, message: '请输入充值金额', trigger: 'change' },
    {
      validator: (_rule: any, value: any, callback: any) => {
        if (!value || value < 10) {
          callback(new Error('充值金额最低为 10 元'))
        } else if (value > 29999) {
          callback(new Error('充值金额最高为 29,999 元'))
        } else {
          callback()
        }
      },
      trigger: 'change'
    }
  ],
  screenshotUrl: [
    {
      validator: (_rule: any, value: any, callback: any) => {
        if (!value || !String(value).trim()) {
          callback(new Error('请上传转账付款截图凭证'))
        } else {
          callback()
        }
      },
      trigger: ['blur', 'change']
    }
  ]
}

const displayProofUrl = computed(() => {
  if (localProofUrl.value) return localProofUrl.value
  return getImageUrl(rechargeForm.screenshotUrl)
})

// 统计
const pendingCount = computed(() => documents.value.filter(d => d.status === 'PENDING').length)
const completedCount = computed(() => documents.value.filter(d => d.status === 'COMPLETED').length)

// 获取盖章额度
const fetchQuota = async () => {
  try {
    const res = await sealDocumentApi.getMySealQuota()
    if (res) {
      Object.assign(sealQuota, res)
    }
  } catch (err: any) {
    console.error('获取盖章额度失败', err)
  }
}

// 获取文件列表
// 多个刷新来源（轮询、广播、手动、切换筛选）可能并发请求，只采纳最后一次发起的响应，
// 避免较早发出的旧数据晚到后覆盖新状态。silent 用于后台轮询，不闪烁 loading、不弹错误。
let fetchSeq = 0
const fetchDocuments = async (silent = false) => {
  const seq = ++fetchSeq
  if (!silent) loadingList.value = true
  try {
    const res = await sealDocumentApi.getMyDocuments(filterStatus.value)
    if (seq !== fetchSeq) return
    documents.value = res || []
  } catch (err: any) {
    if (!silent && seq === fetchSeq) {
      ElMessage.error(err.message || '获取文件列表失败')
    }
  } finally {
    if (seq === fetchSeq) loadingList.value = false
  }
}

const refreshAll = () => {
  fetchQuota()
  fetchDocuments()
}

// 发票方在另一台设备上交付时，BroadcastChannel 收不到通知，需定时拉取。
// 仅在页面可见时轮询；切回页面时立即刷新一次。
const POLL_INTERVAL_MS = 15000
let pollTimer: number | null = null

const silentRefresh = () => {
  if (document.visibilityState !== 'visible') return
  fetchQuota()
  fetchDocuments(true)
}

const handleVisibilityChange = () => {
  if (document.visibilityState === 'visible') {
    silentRefresh()
  }
}

let docChannel: BroadcastChannel | null = null

const broadcastDocEvent = (type: string) => {
  if (typeof window !== 'undefined' && 'BroadcastChannel' in window) {
    try {
      const channel = new BroadcastChannel('bobapi-document-events')
      channel.postMessage({ type })
      channel.close()
    } catch (_) {}
  }
  window.dispatchEvent(new CustomEvent('document-updated', { detail: { type } }))
}

const broadcastRechargeCreated = () => {
  if (typeof window !== 'undefined' && 'BroadcastChannel' in window) {
    try {
      const channel = new BroadcastChannel('bobapi-recharge-events')
      channel.postMessage({ type: 'recharge-created' })
      channel.close()
    } catch (_) {}
  }
  window.dispatchEvent(new CustomEvent('recharge-created'))
}

const handleRealtimeUpdate = () => {
  refreshAll()
}

watch(
  () => route.query.action,
  (action: unknown) => {
    if (action === 'recharge') {
      openRechargeDialog()
    }
  }
)

onMounted(() => {
  refreshAll()
  if (route.query.action === 'recharge') {
    openRechargeDialog()
  }
  if (typeof window !== 'undefined' && 'BroadcastChannel' in window) {
    try {
      docChannel = new BroadcastChannel('bobapi-document-events')
      docChannel.onmessage = () => {
        refreshAll()
      }
    } catch (_) {}
  }
  window.addEventListener('document-updated', handleRealtimeUpdate)
  window.addEventListener('recharge-reviewed', handleRealtimeUpdate)
  pollTimer = window.setInterval(silentRefresh, POLL_INTERVAL_MS)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onBeforeUnmount(() => {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  if (docChannel) {
    docChannel.close()
    docChannel = null
  }
  if (localProofUrl.value) {
    URL.revokeObjectURL(localProofUrl.value)
    localProofUrl.value = ''
  }
  window.removeEventListener('document-updated', handleRealtimeUpdate)
  window.removeEventListener('recharge-reviewed', handleRealtimeUpdate)
})

// 用户选择文件后直接上传并扣费
const handleFileSelected = async (fileObj: any) => {
  const file = fileObj.raw
  if (!file) return

  // 必须先选择盖章公司并填写文件金额，服务费按公司标准与文件金额计算
  const company = selectedCompany.value
  if (!company) {
    ElMessage.warning('请先选择盖章公司')
    return
  }
  const fee = calculateSealFee(sealAmount.value, company)
  if (fee === null || !isValidSealAmount(sealAmount.value)) {
    ElMessage.warning('请先填写需盖章文件的金额')
    return
  }

  // 校验当前余额是否足够支付本次服务费
  if ((sealQuota.balance || 0) < fee) {
    ElMessageBox.confirm(
      `当前盖章钱包余额 ¥${formatMoney(sealQuota.balance)}，本次盖章（${company.name}）需 ¥${formatMoney(fee)}（${describeSealFee(sealAmount.value, company)}）。是否立即充值？`,
      '余额不足提示',
      {
        confirmButtonText: '立即充值',
        cancelButtonText: '取消',
        type: 'warning'
      }
    ).then(() => {
      openRechargeDialog()
    }).catch(() => {})
    return
  }

  isUploading.value = true
  try {
    const created = await sealDocumentApi.uploadDocument(file, sealAmount.value, company.name)
    ElMessage.success(`文件《${file.name}》已成功上传并扣除服务费 ¥${formatMoney(created?.feeAmount ?? fee)}，等待发票方盖章交付`)
    sealAmount.value = undefined
    await fetchQuota()
    await fetchDocuments()
    broadcastDocEvent('document-uploaded')
  } catch (err: any) {
    ElMessage.error(err.message || '文件上传提交失败')
  } finally {
    isUploading.value = false
  }
}

// 用户撤销申请
const handleCancelDocument = async (row: SealDocument) => {
  try {
    await sealDocumentApi.cancelDocument(row.id)
    ElMessage.success(`已撤销申请，¥${formatMoney(row.feeAmount)} 服务费已自动退还`)
    await fetchQuota()
    await fetchDocuments()
    broadcastDocEvent('document-cancelled')
  } catch (err: any) {
    ElMessage.error(err.message || '撤销失败')
  }
}

// 下载原件
const handleDownloadSource = async (row: SealDocument) => {
  try {
    const res = await sealDocumentApi.downloadSourceFile(row.id)
    saveBlobResponse(res, row.sourceFileName || '原件')
  } catch (err: any) {
    ElMessage.error(err.message || '下载原件失败')
  }
}

// 预览交付文件
const handlePreviewSealed = async (row: SealDocument) => {
  try {
    const res = await sealDocumentApi.previewSealedFile(row.id)
    const blob = res.data
    const url = window.URL.createObjectURL(blob)
    window.open(url, '_blank')
  } catch (err: any) {
    ElMessage.error(err.message || '预览交付文件失败')
  }
}

// 下载交付文件
const handleDownloadSealed = async (row: SealDocument) => {
  try {
    const res = await sealDocumentApi.downloadSealedFile(row.id)
    saveBlobResponse(res, row.sealedFileName || '盖章交付件')
  } catch (err: any) {
    ElMessage.error(err.message || '下载交付件失败')
  }
}

// 打开充值弹窗
const openRechargeDialog = () => {
  rechargeForm.feeAmount = 50
  rechargeForm.screenshotUrl = ''
  rechargeForm.remark = ''
  if (localProofUrl.value) {
    URL.revokeObjectURL(localProofUrl.value)
    localProofUrl.value = ''
  }
  showRechargeDialog.value = true
}

// 关闭/重置充值弹窗
const handleRechargeDialogClose = () => {
  showRechargeDialog.value = false
  rechargeForm.screenshotUrl = ''
  rechargeForm.remark = ''
  if (localProofUrl.value) {
    URL.revokeObjectURL(localProofUrl.value)
    localProofUrl.value = ''
  }
  rechargeFormRef.value?.resetFields()
}

// 处理上传凭证
const processProofUpload = async (file: File) => {
  const isImage = /\.(jpg|jpeg|png|webp)$/i.test(file.name)
  if (!isImage) {
    ElMessage.error('仅支持 JPG、PNG、WEBP 格式的图片文件')
    return
  }
  const isLt5M = file.size / 1024 / 1024 <= 5
  if (!isLt5M) {
    ElMessage.error('凭证图片大小不能超过 5MB')
    return
  }

  // 1. 本地即时生成 Blob 预览，0ms 呈现图片，无缝即视
  if (localProofUrl.value) {
    URL.revokeObjectURL(localProofUrl.value)
  }
  localProofUrl.value = URL.createObjectURL(file)

  uploadingProof.value = true
  try {
    const url = await rechargeRequestApi.uploadScreenshot(file)
    rechargeForm.screenshotUrl = url
    ElMessage.success('凭证上传成功')
    rechargeFormRef.value?.validateField('screenshotUrl')
  } catch (err: any) {
    ElMessage.error(err.message || '凭证上传失败，请重试')
    if (localProofUrl.value) {
      URL.revokeObjectURL(localProofUrl.value)
      localProofUrl.value = ''
    }
    rechargeForm.screenshotUrl = ''
  } finally {
    uploadingProof.value = false
  }
}

const handleProofUpload = async (fileObj: any) => {
  const file = fileObj.raw
  if (!file) return
  await processProofUpload(file)
}

const triggerProofFileInput = () => {
  proofFileInputRef.value?.click()
}

const handleHiddenFileInputChange = async (e: Event) => {
  const target = e.target as HTMLInputElement
  if (target.files && target.files[0]) {
    await processProofUpload(target.files[0])
    target.value = ''
  }
}

const removeProof = () => {
  if (localProofUrl.value) {
    URL.revokeObjectURL(localProofUrl.value)
    localProofUrl.value = ''
  }
  rechargeForm.screenshotUrl = ''
  rechargeFormRef.value?.validateField('screenshotUrl')
}

// 提交充值
const handleSubmitRecharge = async () => {
  if (!rechargeFormRef.value) return
  await rechargeFormRef.value.validate(async (valid: boolean) => {
    if (!valid) return
    submittingRecharge.value = true
    try {
      const idempotencyKey = generateIdempotencyKey('seal-recharge')
      await rechargeRequestApi.createRequest({
        requestType: 'SEAL',
        feeAmount: rechargeForm.feeAmount,
        screenshotUrl: rechargeForm.screenshotUrl,
        remark: rechargeForm.remark ? `[盖章钱包充值] ${rechargeForm.remark}` : '[盖章钱包充值]'
      }, idempotencyKey)

      ElMessage.success('充值申请提交成功，请等待管理员审核入账')
      handleRechargeDialogClose()
      broadcastRechargeCreated()
    } catch (err: any) {
      ElMessage.error(err.message || '提交充值申请失败')
    } finally {
      submittingRecharge.value = false
    }
  })
}

// 工具函数
const formatMoney = (val?: number | null) => {
  if (val === undefined || val === null) return '0.00'
  return Number(val).toFixed(2)
}

const formatFileSize = (bytes?: number) => {
  if (!bytes) return '0 KB'
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / (1024 * 1024)).toFixed(2) + ' MB'
}

const formatDateTime = (val?: string) => {
  if (!val) return '-'
  return val.replace('T', ' ').slice(0, 19)
}

</script>

<style scoped>
.user-document-page {
  min-height: 100vh;
  background-color: var(--color-bg, #f4f6f9);
  padding-bottom: 40px;
}

.main-content {
  max-width: 1360px;
  margin: 24px auto 0;
  padding: 0 20px;
  display: flex;
  flex-direction: column;
  gap: 20px;
}

/* 顶部概览网格 */
.overview-grid {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr 1fr;
  gap: 16px;
}

.stat-card {
  background: #fff;
  border-radius: 12px;
  padding: 20px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  border: 1px solid #ebeef5;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.balance-card {
  background: var(--color-surface, #fff);
  color: var(--color-text, #20252b);
  border: 1px solid var(--color-border, #e2e7e5);
}

.stat-header {
  display: flex;
  align-items: center;
  gap: 16px;
}

.stat-icon-badge {
  width: 52px;
  height: 52px;
  border-radius: 12px;
  background: var(--color-primary-soft, #e9f4f0);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  color: var(--color-primary, #12715b);
}

.stat-meta {
  display: flex;
  flex-direction: column;
}

.balance-card .stat-label {
  font-size: 13px;
  color: var(--color-text-secondary, #4d5863);
  font-weight: 500;
}

.balance-display {
  display: flex;
  align-items: baseline;
  gap: 4px;
}

.currency-symbol {
  font-size: 22px;
  color: var(--color-primary, #12715b);
  font-weight: 700;
}

.balance-number {
  font-size: 36px;
  font-weight: 800;
  letter-spacing: -0.5px;
  color: var(--color-text, #20252b);
}

.stat-footer {
  margin-top: 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.quota-count-tag {
  font-size: 13px;
  color: var(--color-text-secondary, #4d5863);
  background: var(--color-surface-muted, #f8faf9);
  border: 1px solid var(--color-border, #e2e7e5);
  padding: 4px 10px;
  border-radius: 6px;
}

.quota-count-tag strong {
  color: var(--color-primary, #12715b);
  font-size: 15px;
}

.recharge-btn {
  font-weight: 600;
}

.mini-stat {
  justify-content: center;
}

.mini-header {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
}

.icon-pending { color: #e6a23c; font-size: 20px; }
.icon-success { color: #67c23a; font-size: 20px; }
.icon-info { color: #409eff; font-size: 20px; }

.stat-value {
  font-size: 30px;
  font-weight: 700;
  margin: 10px 0 4px;
  color: #1e293b;
}

.text-warning { color: #d97706; }
.text-success { color: #16a34a; }

.stat-hint {
  font-size: 12px;
  color: #94a3b8;
}

/* 核心直接上传卡片 */
.upload-section-card {
  background: #fff;
  border-radius: 12px;
  padding: 24px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  border: 1px solid #ebeef5;
}

.section-heading {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 18px;
}

.seal-amount-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 14px;
  margin-bottom: 16px;
}

.seal-amount-label {
  font-size: 14px;
  font-weight: 600;
  color: #0f172a;
}

.required-mark {
  color: var(--el-color-danger);
  margin-right: 2px;
}

.seal-amount-input {
  width: 240px;
}

.seal-fee-hint {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  flex: 1 1 320px;
  padding: 8px 12px;
  border-radius: 6px;
  border: 1px solid color-mix(in srgb, var(--el-color-warning) 35%, transparent);
  background: color-mix(in srgb, var(--el-color-warning) 8%, transparent);
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.6;
}

.seal-fee-hint .el-icon {
  margin-top: 4px;
  color: var(--el-color-warning);
  flex-shrink: 0;
}

.seal-fee-hint.is-empty {
  border-color: var(--el-border-color-lighter);
  background: var(--el-fill-color-lighter);
}

.seal-fee-hint.is-empty .el-icon {
  color: var(--el-text-color-secondary);
}

.seal-amount-text.is-legacy {
  color: var(--el-text-color-placeholder);
}

.seal-company-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 14px;
  margin-bottom: 14px;
}

.seal-company-group {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.seal-company-group .seal-company-option {
  height: auto;
  margin-right: 0;
  padding: 8px 14px 8px 10px;
}

.seal-company-option :deep(.el-radio__label) {
  display: flex;
  flex-direction: column;
  gap: 2px;
  line-height: 1.4;
}

.seal-company-name {
  font-weight: 600;
}

.seal-company-rule {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.seal-company-text {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}

@media (max-width: 640px) {
  .seal-amount-input {
    width: 100%;
  }

  .seal-company-group,
  .seal-company-group .seal-company-option {
    width: 100%;
  }
}

.section-heading h2 {
  font-size: 18px;
  font-weight: 700;
  color: #0f172a;
  margin: 0 0 6px 0;
}

.section-desc {
  font-size: 13px;
  color: #64748b;
  margin: 0;
}

.direct-document-uploader :deep(.el-upload) {
  width: 100%;
}

.direct-document-uploader :deep(.el-upload-dragger) {
  width: 100%;
  border: 1px dashed var(--color-border, #e2e7e5);
  border-radius: 8px;
  background: var(--color-surface-muted, #f8faf9);
  padding: 36px 20px;
  transition: border-color 0.2s, background-color 0.2s;
}

.direct-document-uploader :deep(.el-upload-dragger:hover) {
  border-color: var(--color-primary, #12715b);
  background: var(--color-primary-soft, #e9f4f0);
}

.uploader-inner {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.upload-icon-circle {
  width: 64px;
  height: 64px;
  border-radius: 50%;
  background: var(--color-primary-soft, #e9f4f0);
  color: var(--color-primary, #12715b);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 32px;
}

.upload-prompt {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.upload-prompt .primary-text {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}

.upload-prompt .sub-text {
  font-size: 13px;
  color: #64748b;
}

/* 记录表格卡片 */
.table-card {
  background: #fff;
  border-radius: 12px;
  padding: 24px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  border: 1px solid #ebeef5;
}

.table-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 18px;
}

.table-title-group {
  display: flex;
  align-items: center;
  gap: 10px;
}

.table-title-group h3 {
  font-size: 17px;
  font-weight: 700;
  color: #0f172a;
  margin: 0;
}

.total-tag {
  font-size: 12px;
  color: #64748b;
  background: #f1f5f9;
  padding: 3px 8px;
  border-radius: 10px;
}

.table-filters {
  display: flex;
  align-items: center;
  gap: 12px;
}

.file-name-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.file-icon {
  font-size: 24px;
  color: #3b82f6;
  flex-shrink: 0;
}

.file-info-group {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.file-title {
  font-weight: 600;
  color: #1e293b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.file-size-hint {
  font-size: 12px;
  color: #94a3b8;
}

.fee-text {
  font-weight: 700;
  color: #0284c7;
}

.sealed-file-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #16a34a;
  font-weight: 600;
}

.sealed-icon {
  font-size: 18px;
}

.sealed-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reject-reason-cell .reject-text {
  color: #dc2626;
  font-size: 13px;
  cursor: pointer;
}

.pending-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #d97706;
  font-size: 13px;
}

.cancelled-hint {
  color: #94a3b8;
  font-size: 13px;
}

.actions-group {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}

/* 充值弹窗样式 */
.recharge-dialog {
  max-width: 95vw;
}

.recharge-intro-alert {
  line-height: 1.6;
  border-radius: 8px;
}

.quick-amounts {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
  margin-bottom: 8px;
  width: 100%;
}

.quick-amounts .el-button {
  width: 100%;
  margin-left: 0 !important;
  padding: 8px 4px;
  display: inline-flex;
  justify-content: center;
  align-items: center;
  font-size: 13px;
}

.form-hint {
  font-size: 12px;
  color: #64748b;
  margin-top: 6px;
  display: block;
}

.proof-uploader {
  width: 100%;
}

.proof-uploader :deep(.el-upload) {
  width: 100%;
  display: block;
}

.proof-uploader :deep(.el-upload-dragger) {
  width: 100%;
  padding: 24px 16px;
  border-radius: 8px;
  border: 1px dashed #cbd5e1;
  background: #f8fafc;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s ease;
  box-sizing: border-box;
}

.proof-uploader :deep(.el-upload-dragger:hover) {
  border-color: #059669;
  background: #f0fdf4;
}

.proof-upload-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.proof-upload-box .upload-icon {
  font-size: 36px;
  color: #059669;
}

.proof-upload-box .upload-text {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  color: #334155;
  font-size: 13px;
}

.proof-upload-box .upload-text small {
  color: #94a3b8;
  font-size: 12px;
}

.proof-card {
  width: 100%;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  box-sizing: border-box;
}

.proof-card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
}

.proof-status-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #059669;
  font-size: 12px;
  font-weight: 500;
}

.status-dot-success {
  display: inline-block;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #059669;
}

.proof-card-actions {
  display: flex;
  gap: 8px;
}

.proof-img-container {
  width: 100%;
  height: 180px;
  border-radius: 6px;
  border: 1px solid #e2e8f0;
  background: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.proof-img {
  width: 100%;
  height: 100%;
  cursor: zoom-in;
}

.proof-img :deep(.el-image__inner) {
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.proof-img-loading,
.proof-img-error {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: #94a3b8;
  font-size: 12px;
  height: 100%;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  width: 100%;
}

@media (max-width: 480px) {
  .quick-amounts {
    grid-template-columns: repeat(2, 1fr);
  }

  .dialog-footer {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 10px;
  }

  .dialog-footer .el-button {
    width: 100%;
    margin-left: 0 !important;
  }
}

@media (max-width: 1024px) {
  .overview-grid {
    grid-template-columns: 1fr 1fr;
  }
}

@media (max-width: 640px) {
  .overview-grid {
    grid-template-columns: 1fr;
  }
}
</style>
