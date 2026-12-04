<template>
  <el-dialog
    v-model="visible"
    title="批量导入发票申请"
    width="900px"
    class="batch-import-dialog"
    :close-on-click-modal="false"
    :before-close="handleBeforeClose"
    @closed="resetDialogState"
  >
    <div class="batch-import-container">
      <!-- 文件选择区域 -->
      <div class="file-section">
        <el-button type="primary" @click="downloadTemplate">
          <el-icon><Download /></el-icon>
          下载导入模板
        </el-button>
        
        <el-upload
          ref="uploadRef"
          :auto-upload="false"
          :show-file-list="false"
          :on-change="handleFileChange"
          accept=".csv,.xlsx"
          class="upload-area"
        >
          <el-button type="success">
            <el-icon><Upload /></el-icon>
            选择文件
          </el-button>
        </el-upload>
        
        <span v-if="selectedFile" class="file-name">{{ selectedFile.name }}</span>
      </div>

      <!-- 出票主体选择 -->
      <div class="seller-company-section">
        <span class="seller-section-label">出票主体：</span>
        <el-radio-group v-model="batchSellerCompany" size="default">
          <el-radio-button value="DEFAULT">普通公司（税率 6%~13%）</el-radio-button>
          <el-radio-button value="TECH">科技公司（普 1%~5% / 专 1%、3%）</el-radio-button>
        </el-radio-group>
        <span class="seller-section-tip">普通公司：普票免税/6%~13%，专票 6%~13%；科技公司：普票免税/1%~5%，专票 1%、3%；专票必须填写税率。扣除金额 = 开票金额 × 扣除费率，扣除费率 = 税率（免税按 0%）+ 加点（普通普票 3%、普通专票 4%、科技普票 4%、科技专票 5%）</span>
      </div>

      <!-- 状态提示 -->
      <el-alert
        v-if="parseStatus === 'PARSING'"
        type="info"
        :closable="false"
        show-icon
      >
        正在解析文件...
      </el-alert>

      <el-alert
        v-if="parseError"
        type="error"
        :closable="false"
        show-icon
      >
        {{ parseError }}
      </el-alert>

      <!-- 预览表格 -->
      <div v-if="parsedData.length > 0" class="preview-section">
        <div class="preview-header">
          <span>共 {{ parsedData.length }} 条记录</span>
          <el-tag v-if="hasErrors" type="danger">存在 {{ errorCount }} 条错误</el-tag>
          <el-tag v-else type="success">全部通过校验</el-tag>
          <span v-if="!hasErrors" class="preview-deduct-total" data-testid="batch-deduct-total">
            预计合计扣除：<strong>¥{{ previewTotalDeduct.toFixed(2) }}</strong>
          </span>
        </div>

        <el-table
          :data="paginatedParsedData"
          :max-height="400"
          border
          stripe
          class="preview-table"
        >
          <el-table-column prop="rowNumber" label="行号" width="60" />
          <el-table-column prop="companyName" label="公司名称" min-width="140" />
          <el-table-column prop="taxNumber" label="税号" width="150">
            <template #default="{ row }">
              <span>{{ row.taxNumber || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="specification" label="规格型号" width="110" show-overflow-tooltip>
            <template #default="{ row }">
              <span>{{ row.specification || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="unit" label="单位" width="70">
            <template #default="{ row }">
              <span>{{ row.unit || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="quantity" label="数量" width="75" align="right">
            <template #default="{ row }">
              <span>{{ row.quantity || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="unitPrice" label="单价" width="95" align="right">
            <template #default="{ row }">
              <span>{{ row.unitPrice ? `¥${normalizeAmount(row.unitPrice) || row.unitPrice}` : '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="taxRate" label="税率" width="70" align="center">
            <template #default="{ row }">
              <span>{{ formatTaxRate(normalizeTaxRate(row.taxRate) ?? row.taxRate) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="amount" label="开票金额" width="110" />
          <el-table-column label="扣除金额" width="140" align="right">
            <template #default="{ row }">
              <span v-if="rowDeduct(row) !== null" :title="`扣除费率 = ${describeDeductRate(normalizeTaxRate(row.taxRate), batchSellerCompany, normalizeInvoiceCategory(row.invoiceCategory))}`">
                ¥{{ rowDeduct(row)!.toFixed(2) }}（{{ rowDeductRate(row) }}%）
              </span>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="出票主体" width="105" align="center">
            <template #default>
              <el-tag :type="batchSellerCompany === 'TECH' ? 'warning' : 'info'" size="small">
                {{ batchSellerCompany === 'TECH' ? '科技公司' : '普通公司' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="invoiceCategory" label="票种" width="95" align="center">
            <template #default="{ row }">
              <span
                v-if="normalizeInvoiceCategory(row.invoiceCategory) === 'VAT_SPECIAL'"
                class="vat-special-badge"
                title="增值税专用发票（专票）"
              >
                <el-icon class="vat-special-ico"><Tickets /></el-icon>
                <span>专票</span>
              </span>
              <span v-else class="normal-badge" title="普通发票（普票）">
                <el-icon class="normal-ico"><Document /></el-icon>
                <span>普票</span>
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="invoiceType" label="开票类型" width="135">
            <template #default="{ row }">
              <el-tag
                v-if="(row.invoiceType?.trim() || '技术服务费') !== '技术服务费'"
                size="small"
                type="danger"
                effect="plain"
                class="warning-type-tag"
              >
                <el-icon class="warning-icon-inline"><Warning /></el-icon>
                <span>{{ row.invoiceType }}</span>
              </el-tag>
              <el-tag
                v-else
                size="small"
                type="info"
                effect="plain"
              >
                {{ row.invoiceType || '技术服务费' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.remark?.trim()" class="remark-warning-text">
                <el-icon class="warning-icon-inline"><Warning /></el-icon>
                <span>{{ row.remark }}</span>
              </span>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="校验状态" width="90">
            <template #default="{ row }">
              <el-tag v-if="row.error" type="danger" size="small">错误</el-tag>
              <el-tag v-else type="success" size="small">通过</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="error" label="错误信息" min-width="180" />
        </el-table>
        <div v-if="parsedData.length > 0" class="dialog-pagination-bar">
          <span>共 {{ parsedData.length }} 条记录</span>
          <el-pagination
            v-model:current-page="previewPage"
            v-model:page-size="previewPageSize"
            :page-sizes="[10, 20, 50, 100]"
            :total="parsedData.length"
            layout="sizes, prev, pager, next"
            small
            background
          />
        </div>
      </div>

      <!-- 提交结果 -->
      <div v-if="submitResult" class="result-section">
        <el-result
          :icon="submitResult.successCount === submitResult.total ? 'success' : 'warning'"
          :title="submitResult.successCount === submitResult.total ? '批量导入成功' : '部分导入失败'"
        >
          <template #sub-title>
            <div class="result-stats">
              <p>批次号: {{ submitResult.batchId }}</p>
              <p>总条数: {{ submitResult.total }}</p>
              <p>成功: {{ submitResult.successCount }}</p>
              <p>失败: {{ submitResult.failureCount }}</p>
              <p>总金额: ¥{{ submitResult.totalAmount }}</p>
              <el-table :data="paginatedResultItems" size="small" border>
                <el-table-column prop="rowNumber" label="原始行号" width="90" />
                <el-table-column prop="invoiceId" label="申请 ID" width="100" />
                <el-table-column prop="status" label="状态" width="90" />
              </el-table>
              <div v-if="submitResult.items.length > 0" class="dialog-pagination-bar">
                <span>共 {{ submitResult.items.length }} 条结果</span>
                <el-pagination
                  v-model:current-page="resultPage"
                  v-model:page-size="resultPageSize"
                  :page-sizes="[10, 20, 50]"
                  :total="submitResult.items.length"
                  layout="sizes, prev, pager, next"
                  small
                  background
                />
              </div>
            </div>
          </template>
        </el-result>
      </div>
    </div>

    <template #footer>
      <div class="batch-dialog-footer">
        <div class="batch-dialog-actions">
          <el-button @click="handleClose">{{ submitResult ? '关闭' : '取消' }}</el-button>
          <el-button
            v-if="parsedData.length > 0 && !submitResult"
            type="primary"
            :loading="submitting"
            :disabled="hasErrors"
            @click="handleSubmit"
          >
            确认导入
          </el-button>
        </div>
        <div v-if="parsedData.length > 0 && !submitResult" class="submit-dialog-tip">
          <el-icon class="submit-tip-icon"><InfoFilled /></el-icon>
          <span>提示：开发票需要 2 到 3 个工作日</span>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue';
import { ElMessage, type UploadFile, type UploadInstance } from 'element-plus';
import { Download, InfoFilled, Upload, Warning, Tickets, Document } from '@element-plus/icons-vue';
import {
  parseInvoiceFile,
  validateAllRows,
  findDuplicateRows,
  normalizeAmount,
  normalizeInvoiceCategory,
  normalizeTaxRate,
  downloadTemplate as downloadTemplateUtil,
  type ParsedInvoiceRow
} from '../utils/invoiceImport';
import { invoiceApi, type BatchInvoiceRowError } from '../api/invoice';
import { formatTaxRate, validateTaxRateFor, calculateDeductAmount, getDeductRatePercent, describeDeductRate } from '../utils/taxRate';
import { ApiRequestError } from '../utils/request';

const visible = defineModel<boolean>({ required: true });

const emit = defineEmits<{
  success: [];
}>();

// 文件相关
const uploadRef = ref<UploadInstance>();
const selectedFile = ref<File | null>(null);
const parseStatus = ref<'IDLE' | 'PARSING' | 'PREVIEW' | 'ERROR'>('IDLE');
const parseError = ref('');
const parsedData = ref<ParsedInvoiceRow[]>([]);
const batchSellerCompany = ref<'DEFAULT' | 'TECH'>('DEFAULT');
const previewPage = ref(1);
const previewPageSize = ref(10);

// 税率是否可选取决于批次出票主体（可在解析后切换）+ 行票种，因此在预览层动态叠加该校验
const previewRows = computed(() => parsedData.value.map(row => {
  if (row.error) {
    return row;
  }
  const taxRateError = validateTaxRateFor(row.taxRate, batchSellerCompany.value, normalizeInvoiceCategory(row.invoiceCategory));
  return taxRateError ? { ...row, error: taxRateError } : row;
}));

// 预计扣除金额：按批次出票主体 + 行票种 + 行税率计算（扣除金额 = 开票金额 × 扣除费率）
const rowDeductRate = (row: ParsedInvoiceRow): number | null => {
  const taxRate = normalizeTaxRate(row.taxRate);
  return taxRate ? getDeductRatePercent(taxRate, batchSellerCompany.value, normalizeInvoiceCategory(row.invoiceCategory)) : null;
};
const rowDeduct = (row: ParsedInvoiceRow): number | null => {
  const normalizedAmount = normalizeAmount(String(row.amount ?? ''));
  const amount = normalizedAmount === null ? NaN : Number(normalizedAmount);
  const taxRate = normalizeTaxRate(row.taxRate);
  if (!taxRate || !Number.isFinite(amount) || amount <= 0) return null;
  return calculateDeductAmount(amount, taxRate, batchSellerCompany.value, normalizeInvoiceCategory(row.invoiceCategory));
};
const previewTotalDeduct = computed(() =>
  Math.round(previewRows.value.reduce((sum, row) => sum + Math.round((rowDeduct(row) ?? 0) * 100), 0)) / 100);

const paginatedParsedData = computed(() => {
  const start = (previewPage.value - 1) * previewPageSize.value;
  return previewRows.value.slice(start, start + previewPageSize.value);
});

// 提交相关
const submitting = ref(false);
const submitResult = ref<{
  batchId: number;
  total: number;
  successCount: number;
  failureCount: number;
  totalAmount: string;
  items: Array<{ rowNumber: number; invoiceId: number; status: string; message: string }>;
} | null>(null);
const resultPage = ref(1);
const resultPageSize = ref(10);

const paginatedResultItems = computed(() => {
  if (!submitResult.value?.items) return [];
  const start = (resultPage.value - 1) * resultPageSize.value;
  return submitResult.value.items.slice(start, start + resultPageSize.value);
});

// 当前预览数据对应的批次幂等键
const idempotencyKey = ref('');

// 计算属性
const hasErrors = computed(() => previewRows.value.some(row => row.error));
const errorCount = computed(() => previewRows.value.filter(row => row.error).length);

// 下载模板
const downloadTemplate = () => {
  downloadTemplateUtil();
};

// 文件选择
const handleFileChange = async (uploadFile: UploadFile) => {
  const file = uploadFile.raw;
  if (!file) {
    parseStatus.value = 'ERROR';
    parseError.value = '未读取到文件内容，请重新选择';
    return;
  }

  // 每次更换文件都创建新批次；网络重试不会再次触发文件选择，因此会复用该 Key。
  idempotencyKey.value = generateIdempotencyKey();

  selectedFile.value = file;
  parseStatus.value = 'PARSING';
  parseError.value = '';
  parsedData.value = [];
  batchSellerCompany.value = 'DEFAULT';
  submitResult.value = null;
  previewPage.value = 1;
  resultPage.value = 1;

  const result = await parseInvoiceFile(file);

  if (!result.success) {
    parseStatus.value = 'ERROR';
    parseError.value = result.error || '文件解析失败';
    return;
  }

  // 前端校验
  const validatedRows = validateAllRows(result.data);

  // 检查重复行
  const duplicateRows = findDuplicateRows(validatedRows);
  duplicateRows.forEach(rowNumber => {
    const row = validatedRows.find(r => r.rowNumber === rowNumber);
    if (row) {
      row.error = '该行与批次内其他行完全重复';
    }
  });

  parsedData.value = validatedRows;
  parseStatus.value = 'PREVIEW';

};

// 生成幂等键
const generateIdempotencyKey = (): string => {
  return `batch-${Date.now()}-${Math.random().toString(36).substring(2, 15)}`;
};

// 提交
const handleSubmit = async () => {
  if (hasErrors.value) {
    ElMessage.error('请先修正错误数据');
    return;
  }

  submitting.value = true;

  try {
    const items = parsedData.value.map(row => ({
      rowNumber: row.rowNumber,
      companyName: row.companyName.trim(),
      taxNumber: row.taxNumber ? row.taxNumber.trim() : undefined,
      specification: row.specification?.trim() || undefined,
      unit: row.unit?.trim() || undefined,
      quantity: row.quantity?.trim() || undefined,
      unitPrice: row.unitPrice?.trim() ? (normalizeAmount(row.unitPrice) || row.unitPrice.trim()) : undefined,
      amount: normalizeAmount(row.amount) || row.amount,
      invoiceType: row.invoiceType.trim(),
      invoiceCategory: normalizeInvoiceCategory(row.invoiceCategory),
      sellerCompany: batchSellerCompany.value,
      taxRate: normalizeTaxRate(row.taxRate) ?? row.taxRate,
      remark: row.remark?.trim() || undefined
    }));

    const response = await invoiceApi.createInvoicesBatch(items, idempotencyKey.value);

    submitResult.value = {
      batchId: response.batchId,
      total: response.total,
      successCount: response.successCount,
      failureCount: response.failureCount,
      totalAmount: response.totalAmount,
      items: response.items
    };

    emit('success');
  } catch (error: unknown) {
    if (error instanceof ApiRequestError && error.code === 42202 && Array.isArray(error.data)) {
      applyServerRowErrors(error.data as BatchInvoiceRowError[]);
    }
  } finally {
    submitting.value = false;
  }
};

// 关闭
const handleClose = () => {
  if (submitting.value) {
    ElMessage.warning('正在提交中，请稍候');
    return;
  }

  visible.value = false;
};

const handleBeforeClose = (done: () => void) => {
  if (submitting.value) {
    ElMessage.warning('正在提交中，请稍候');
    return;
  }
  done();
};

const resetDialogState = () => {
  selectedFile.value = null;
  parseStatus.value = 'IDLE';
  parseError.value = '';
  parsedData.value = [];
  batchSellerCompany.value = 'DEFAULT';
  submitResult.value = null;
  idempotencyKey.value = '';
  previewPage.value = 1;
  resultPage.value = 1;
  uploadRef.value?.clearFiles();
};

const applyServerRowErrors = (errors: BatchInvoiceRowError[]) => {
  const messagesByRow = new Map<number, string[]>();
  for (const error of errors) {
    if (!Number.isInteger(error.rowNumber) || typeof error.message !== 'string') continue;
    const messages = messagesByRow.get(error.rowNumber) || [];
    messages.push(error.message);
    messagesByRow.set(error.rowNumber, messages);
  }

  parsedData.value = parsedData.value.map(row => {
    const messages = messagesByRow.get(row.rowNumber);
    return messages ? { ...row, error: messages.join('；') } : row;
  });
};
</script>

<style scoped>
.batch-import-container {
  padding: 20px 0;
}

.file-section {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 20px;
}

.seller-company-section {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
  padding: 12px 16px;
  background: #f8fafc;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
}

.seller-section-label {
  font-size: 14px;
  font-weight: 600;
  color: #334155;
  white-space: nowrap;
}

.seller-section-tip {
  font-size: 12px;
  color: #64748b;
}

.file-section {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.upload-area {
  display: inline-block;
}

.file-name {
  color: #606266;
  font-size: 13px;
  word-break: break-all;
}

.preview-section {
  margin-top: 20px;
}

.preview-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
  font-weight: 500;
  flex-wrap: wrap;
}

.preview-table {
  margin-top: 12px;
}

.dialog-pagination-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
  padding-top: 10px;
  flex-wrap: wrap;
}

.dialog-pagination-bar > span {
  color: #909399;
  font-size: 12px;
}

.result-section {
  margin-top: 20px;
}

.result-stats {
  text-align: left;
  margin-top: 16px;
}

.result-stats p {
  margin: 8px 0;
  color: #606266;
}

.warning-icon-inline {
  margin-right: 3px;
  font-size: 13px;
  vertical-align: -1.5px;
  flex-shrink: 0;
}

.warning-type-tag {
  display: inline-flex;
  align-items: center;
  font-weight: 600;
}

.vat-special-badge {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 1px 6px;
  background: linear-gradient(135deg, #fff7e6 0%, #ffe7ba 100%);
  border: 1px solid #ffd591;
  border-radius: 4px;
  color: #d48806;
  font-size: 11px;
  font-weight: 700;
  line-height: 18px;
  box-shadow: 0 1px 3px rgba(212, 136, 6, 0.15);
  letter-spacing: 0.5px;
  vertical-align: middle;
}

.vat-special-ico {
  font-size: 12px;
  color: #fa8c16;
  filter: drop-shadow(0 1px 1px rgba(212, 136, 6, 0.3));
}

.normal-badge {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 1px 6px;
  background: linear-gradient(135deg, #eff6ff 0%, #dbeafe 100%);
  border: 1px solid #bfdbfe;
  border-radius: 4px;
  color: #1d4ed8;
  font-size: 11px;
  font-weight: 600;
  line-height: 18px;
  box-shadow: 0 1px 3px rgba(37, 99, 235, 0.1);
  letter-spacing: 0.5px;
  vertical-align: middle;
}

.normal-ico {
  font-size: 12px;
  color: #2563eb;
}

.remark-warning-text {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  color: #f56c6c !important;
  font-weight: 550;
}

.remark-warning-text > span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.batch-dialog-footer {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
  width: 100%;
}

.batch-dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  width: 100%;
}

.submit-dialog-tip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  user-select: none;
}

.submit-dialog-tip .submit-tip-icon {
  font-size: 13px;
  color: #e6a23c;
}

@media (max-width: 600px) {
  .file-section {
    flex-direction: column;
    align-items: stretch;
  }

  .file-section .el-button,
  .upload-area,
  .upload-area :deep(.el-upload),
  .upload-area :deep(.el-upload .el-button) {
    width: 100%;
  }

  .batch-dialog-actions {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 10px;
  }

  .batch-dialog-actions .el-button {
    width: 100%;
    margin-left: 0 !important;
  }
}

.preview-deduct-total {
  margin-left: auto;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.preview-deduct-total strong {
  color: var(--el-color-warning);
}
</style>
