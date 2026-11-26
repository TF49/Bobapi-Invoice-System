<template>
  <section class="api-doc-panel" data-testid="api-doc-panel">
    <div class="api-doc-panel-head">
      <div class="api-doc-panel-title">
        <span class="api-doc-icon"><Notebook /></span>
        <div>
          <h3>接口文档 OPENAPI.md</h3>
          <p>对接开票、盖章开放接口的完整说明，接口有变化时会在这里发布新版本</p>
        </div>
      </div>
      <el-button :icon="Refresh" circle aria-label="刷新文档" :loading="loading" @click="load" />
    </div>

    <div v-if="loading && !current" class="api-doc-empty">正在加载...</div>
    <div v-else-if="!current" class="api-doc-empty" data-testid="api-doc-empty">管理员尚未发布接口文档</div>
    <template v-else>
      <div class="api-doc-current">
        <div class="api-doc-current-meta">
          <span class="api-doc-version" data-testid="api-doc-current-version">当前版本 {{ current.info.version }}</span>
          <span>更新于 {{ formatDocTime(current.info.updatedAt) }}</span>
          <span>{{ formatDocSize(current.info.fileSize) }}</span>
        </div>
        <p class="api-doc-current-summary" data-testid="api-doc-current-summary">{{ current.info.summary }}</p>
        <div class="api-doc-actions">
          <el-button type="primary" :icon="View" @click="openViewer(current)">在线查看</el-button>
          <el-button :icon="Download" :loading="downloading" @click="downloadCurrent">下载 OPENAPI.md</el-button>
          <el-button :icon="Clock" @click="openHistory">更新记录</el-button>
        </div>
      </div>

      <div class="api-doc-pull">
        <strong>程序自动获取最新文档</strong>（请求头携带 <code class="inline-code">X-API-KEY</code>）：
        <ul>
          <li><code class="inline-code">GET {{ OPEN_API_DOC_VERSION_PATH }}</code> 返回版本号、更新说明与 <code class="inline-code">contentSha256</code>，适合定时检查是否有新版本；</li>
          <li><code class="inline-code">GET {{ OPEN_API_DOC_MARKDOWN_PATH }}</code> 返回文档全文；带上次响应的 <code class="inline-code">ETag</code> 作为 <code class="inline-code">If-None-Match</code>，文档未变化时返回 <code class="inline-code">304</code>。</li>
        </ul>
      </div>
    </template>

    <el-dialog v-model="historyVisible" title="接口文档更新记录" width="760px" append-to-body>
      <el-table v-loading="historyLoading" :data="versions" empty-text="暂无更新记录" data-testid="api-doc-history">
        <el-table-column label="版本号" width="150">
          <template #default="{ row }">
            <div class="history-version">
              <strong>{{ row.version }}</strong>
              <el-tag v-if="row.current" type="success" size="small" effect="light">当前</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="更新说明" min-width="260">
          <template #default="{ row }"><span class="history-summary">{{ row.summary }}</span></template>
        </el-table-column>
        <el-table-column label="发布时间" width="150" align="center">
          <template #default="{ row }">{{ formatDocTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="viewVersion(row)">查看</el-button>
            <el-button link type="primary" @click="downloadVersion(row)">下载</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <ApiDocViewerDialog v-model="viewerVisible" :doc="viewingDoc" />
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Clock, Download, Notebook, Refresh, View } from '@element-plus/icons-vue'
import ApiDocViewerDialog from '@/components/ApiDocViewerDialog.vue'
import {
  apiDocApi,
  formatDocSize,
  formatDocTime,
  OPEN_API_DOC_MARKDOWN_PATH,
  OPEN_API_DOC_VERSION_PATH,
  type ApiDocVersion,
  type ApiDocWithContent
} from '@/api/apiDoc'
import { saveBlobResponse } from '@/utils/download'

const current = ref<ApiDocWithContent | null>(null)
const loading = ref(false)
const downloading = ref(false)
const versions = ref<ApiDocVersion[]>([])
const historyVisible = ref(false)
const historyLoading = ref(false)
const viewerVisible = ref(false)
const viewingDoc = ref<ApiDocWithContent | null>(null)

const load = async () => {
  loading.value = true
  try {
    current.value = await apiDocApi.getCurrent()
  } catch (error: any) {
    ElMessage.error(error?.message || '加载接口文档失败')
  } finally {
    loading.value = false
  }
}

const openViewer = (doc: ApiDocWithContent) => {
  viewingDoc.value = doc
  viewerVisible.value = true
}

const downloadCurrent = async () => {
  downloading.value = true
  try {
    saveBlobResponse(await apiDocApi.downloadCurrent(), `OPENAPI-${current.value?.info.version ?? 'latest'}.md`)
  } catch (error: any) {
    ElMessage.error(error?.message || '下载失败，请稍后重试')
  } finally {
    downloading.value = false
  }
}

const openHistory = async () => {
  historyVisible.value = true
  historyLoading.value = true
  try {
    versions.value = await apiDocApi.listVersions()
  } catch (error: any) {
    ElMessage.error(error?.message || '加载更新记录失败')
  } finally {
    historyLoading.value = false
  }
}

const viewVersion = async (row: ApiDocVersion) => {
  try {
    openViewer(await apiDocApi.getVersion(row.id))
  } catch (error: any) {
    ElMessage.error(error?.message || '加载文档失败')
  }
}

const downloadVersion = async (row: ApiDocVersion) => {
  try {
    saveBlobResponse(await apiDocApi.downloadVersion(row.id), `OPENAPI-${row.version}.md`)
  } catch (error: any) {
    ElMessage.error(error?.message || '下载失败，请稍后重试')
  }
}

onMounted(load)
</script>

<style scoped>
.api-doc-panel {
  padding: 18px 20px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  background: var(--el-bg-color);
  margin-bottom: 16px;
}

.api-doc-panel-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}

.api-doc-panel-title {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}

.api-doc-icon {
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

.api-doc-icon :deep(svg) {
  width: 18px;
  height: 18px;
}

.api-doc-panel-title h3 {
  margin: 0 0 4px;
  font-size: 16px;
  color: var(--el-text-color-primary);
}

.api-doc-panel-title p {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.api-doc-empty {
  margin-top: 14px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.api-doc-current {
  margin-top: 14px;
}

.api-doc-current-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 16px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.api-doc-version {
  font-weight: 600;
  color: var(--el-color-success);
}

.api-doc-current-summary {
  margin: 8px 0 12px;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  color: var(--el-text-color-regular);
}

.api-doc-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.api-doc-actions .el-button + .el-button {
  margin-left: 0;
}

.api-doc-pull {
  margin-top: 14px;
  font-size: 13px;
  line-height: 1.8;
  color: var(--el-text-color-regular);
}

.api-doc-pull ul {
  margin: 4px 0 0;
  padding-left: 20px;
}

.inline-code {
  background: var(--el-fill-color);
  padding: 2px 6px;
  border-radius: 4px;
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 12px;
  color: var(--el-text-color-primary);
  word-break: break-all;
}

.history-version {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.history-summary {
  white-space: pre-wrap;
  line-height: 1.6;
}
</style>
