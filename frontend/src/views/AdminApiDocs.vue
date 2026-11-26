<template>
  <div class="workspace-shell">
    <AppHeader title="接口文档管理" />

    <main class="workspace-content api-doc-admin">
      <section class="surface-panel">
        <header class="panel-header">
          <div class="panel-heading">
            <span class="panel-heading-icon"><Upload /></span>
            <div>
              <h2>发布新版本 OPENAPI.md</h2>
              <p>上传后立即成为当前版本，下游可在「我的余额 → OpenAPI 开发者密钥」查看下载，程序可凭 API Key 拉取</p>
            </div>
          </div>
        </header>

        <div class="panel-body">
          <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="upload-form">
            <el-form-item label="文档文件" prop="file" required>
              <div class="file-picker">
                <el-upload
                  action="#"
                  :auto-upload="false"
                  :show-file-list="false"
                  accept=".md,.markdown"
                  :on-change="handleFileChange"
                  data-testid="api-doc-file"
                >
                  <el-button :icon="Document">选择 .md 文件</el-button>
                </el-upload>
                <span v-if="form.file" class="file-name" data-testid="api-doc-file-name">
                  {{ form.file.name }}（{{ formatDocSize(form.file.size) }}）
                </span>
                <span v-else class="file-hint">仅支持 UTF-8 编码的 .md 文件，最大 2MB</span>
              </div>
            </el-form-item>

            <div class="form-row">
              <el-form-item label="版本号" prop="version" class="version-item">
                <el-input v-model="form.version" placeholder="如 2026.11.26" maxlength="50" data-testid="api-doc-version" />
              </el-form-item>
              <el-form-item label="通知用户" class="notify-item">
                <el-checkbox v-model="form.publishAnnouncement" data-testid="api-doc-announce">
                  同时发布站内公告，提醒下游升级接口
                </el-checkbox>
              </el-form-item>
            </div>

            <el-form-item label="更新说明" prop="summary">
              <el-input
                v-model="form.summary"
                type="textarea"
                :rows="4"
                maxlength="1000"
                show-word-limit
                placeholder="写明本次接口有哪些变化、对接方需要怎么改，例如：盖章上传接口新增必填参数 sealAmount（文件金额）"
                data-testid="api-doc-summary"
              />
            </el-form-item>

            <el-button type="primary" :icon="Upload" :loading="uploading" data-testid="api-doc-submit" @click="handleUpload">
              上传并发布
            </el-button>
          </el-form>
        </div>
      </section>

      <section class="surface-panel">
        <header class="panel-header">
          <div class="panel-heading">
            <span class="panel-heading-icon"><Files /></span>
            <div>
              <h2>版本记录</h2>
              <p>保留全部历史版本；上传有误时可把旧版本恢复为当前版本</p>
            </div>
          </div>
          <el-button :icon="Refresh" circle aria-label="刷新" @click="loadVersions" />
        </header>
        <div class="panel-body">
          <el-table v-loading="loading" :data="versions" empty-text="还没有上传过接口文档" data-testid="api-doc-versions">
            <el-table-column label="版本号" min-width="140">
              <template #default="{ row }">
                <div class="version-cell">
                  <strong>{{ row.version }}</strong>
                  <el-tag v-if="row.current" type="success" size="small" effect="light">当前版本</el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="更新说明" min-width="280">
              <template #default="{ row }">
                <span class="summary-cell" :title="row.summary">{{ row.summary }}</span>
              </template>
            </el-table-column>
            <el-table-column label="大小" width="90" align="right">
              <template #default="{ row }">{{ formatDocSize(row.fileSize) }}</template>
            </el-table-column>
            <el-table-column label="上传人" width="100" align="center">
              <template #default="{ row }">{{ row.uploadedByName || '-' }}</template>
            </el-table-column>
            <el-table-column label="上传时间" width="160" align="center">
              <template #default="{ row }">{{ formatDocTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="220" align="center" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" :icon="View" @click="handleView(row)">查看</el-button>
                <el-button link type="primary" :icon="Download" @click="handleDownload(row)">下载</el-button>
                <el-popconfirm
                  v-if="!row.current"
                  :title="`把 ${row.version} 恢复为当前版本？下游将拉取到该版本。`"
                  confirm-button-text="恢复"
                  cancel-button-text="取消"
                  @confirm="handleSetCurrent(row)"
                >
                  <template #reference>
                    <el-button link type="warning" :icon="RefreshLeft">设为当前</el-button>
                  </template>
                </el-popconfirm>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </section>
    </main>

    <ApiDocViewerDialog v-model="viewerVisible" :doc="viewingDoc" />
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules, type UploadFile } from 'element-plus'
import { Document, Download, Files, Refresh, RefreshLeft, Upload, View } from '@element-plus/icons-vue'
import AppHeader from '@/components/AppHeader.vue'
import ApiDocViewerDialog from '@/components/ApiDocViewerDialog.vue'
import {
  apiDocApi,
  defaultDocVersion,
  formatDocSize,
  formatDocTime,
  type ApiDocVersion,
  type ApiDocWithContent
} from '@/api/apiDoc'
import { saveBlobResponse } from '@/utils/download'

const MAX_SIZE = 2 * 1024 * 1024

const formRef = ref<FormInstance>()
const form = reactive({
  file: null as File | null,
  version: defaultDocVersion(),
  summary: '',
  publishAnnouncement: true
})

const rules: FormRules = {
  file: [{
    validator: (_rule, _value, callback) => callback(form.file ? undefined : new Error('请选择要上传的 OPENAPI.md 文件')),
    trigger: 'change'
  }],
  version: [
    { required: true, message: '请输入版本号', trigger: 'blur' },
    { pattern: /^[0-9A-Za-z][0-9A-Za-z._-]{0,49}$/, message: '版本号只能包含字母、数字、点、下划线和中划线', trigger: 'blur' }
  ],
  summary: [{ required: true, whitespace: true, message: '请填写更新说明，写明本次接口变化', trigger: 'blur' }]
}

const versions = ref<ApiDocVersion[]>([])
const loading = ref(false)
const uploading = ref(false)
const viewerVisible = ref(false)
const viewingDoc = ref<ApiDocWithContent | null>(null)

const handleFileChange = (uploadFile: UploadFile) => {
  const raw = uploadFile.raw
  if (!raw) return
  if (!/\.(md|markdown)$/i.test(raw.name)) {
    ElMessage.warning('只支持上传 .md 格式的接口文档')
    return
  }
  if (raw.size > MAX_SIZE) {
    ElMessage.warning('文档不能超过 2MB')
    return
  }
  form.file = raw
  formRef.value?.validateField('file').catch(() => undefined)
}

const loadVersions = async () => {
  loading.value = true
  try {
    versions.value = await apiDocApi.listVersions()
  } catch (error: any) {
    ElMessage.error(error?.message || '加载版本记录失败')
  } finally {
    loading.value = false
  }
}

const handleUpload = async () => {
  if (uploading.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid || !form.file) return
  uploading.value = true
  try {
    const created = await apiDocApi.upload({
      file: form.file,
      version: form.version.trim(),
      summary: form.summary.trim(),
      publishAnnouncement: form.publishAnnouncement
    })
    ElMessage.success(form.publishAnnouncement
      ? `已发布 ${created.version}，并已推送站内公告`
      : `已发布 ${created.version}`)
    form.file = null
    form.summary = ''
    form.version = defaultDocVersion()
    formRef.value?.clearValidate()
    await loadVersions()
  } catch (error: any) {
    ElMessage.error(error?.message || '上传失败，请稍后重试')
  } finally {
    uploading.value = false
  }
}

const handleView = async (row: ApiDocVersion) => {
  try {
    viewingDoc.value = await apiDocApi.getVersion(row.id)
    viewerVisible.value = true
  } catch (error: any) {
    ElMessage.error(error?.message || '加载文档失败')
  }
}

const handleDownload = async (row: ApiDocVersion) => {
  try {
    saveBlobResponse(await apiDocApi.downloadVersion(row.id), `OPENAPI-${row.version}.md`)
  } catch (error: any) {
    ElMessage.error(error?.message || '下载失败，请稍后重试')
  }
}

const handleSetCurrent = async (row: ApiDocVersion) => {
  try {
    await apiDocApi.setCurrent(row.id)
    ElMessage.success(`已将 ${row.version} 恢复为当前版本`)
    await loadVersions()
  } catch (error: any) {
    ElMessage.error(error?.message || '操作失败，请稍后重试')
  }
}

onMounted(loadVersions)
</script>

<style scoped>
.api-doc-admin {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.upload-form {
  max-width: 820px;
}

.file-picker {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 12px;
}

.file-name {
  font-size: 13px;
  color: var(--el-text-color-primary);
  word-break: break-all;
}

.file-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.form-row {
  display: flex;
  flex-wrap: wrap;
  gap: 0 24px;
}

.version-item {
  width: 240px;
}

.notify-item {
  flex: 1 1 280px;
}

.version-cell {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.summary-cell {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  white-space: pre-wrap;
  line-height: 1.6;
}

@media (max-width: 640px) {
  .version-item {
    width: 100%;
  }
}
</style>
