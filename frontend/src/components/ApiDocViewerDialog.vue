<template>
  <el-dialog
    v-model="visible"
    :title="doc ? `接口文档 ${doc.info.version}` : '接口文档'"
    width="960px"
    top="5vh"
    class="api-doc-viewer-dialog"
    append-to-body
    destroy-on-close
  >
    <div v-if="doc" class="api-doc-viewer">
      <div class="api-doc-meta" data-testid="api-doc-meta">
        <el-tag v-if="doc.info.current" type="success" size="small" effect="light">当前版本</el-tag>
        <el-tag v-else type="info" size="small" effect="plain">历史版本</el-tag>
        <span>版本 <strong>{{ doc.info.version }}</strong></span>
        <span>更新于 {{ formatDocTime(doc.info.updatedAt) }}</span>
        <span>{{ formatDocSize(doc.info.fileSize) }}</span>
      </div>
      <div class="api-doc-summary">
        <strong>更新说明：</strong>
        <span class="api-doc-summary-text">{{ doc.info.summary }}</span>
      </div>
      <div
        ref="contentRef"
        class="announcement-markdown api-doc-markdown"
        data-testid="api-doc-content"
        @click="handleContentClick"
        v-html="html"
      />
    </div>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button v-if="doc" type="primary" :icon="Download" :loading="downloading" @click="handleDownload">
        下载 OPENAPI-{{ doc.info.version }}.md
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download } from '@element-plus/icons-vue'
import { apiDocApi, formatDocSize, formatDocTime, type ApiDocWithContent } from '@/api/apiDoc'
import { renderMarkdown } from '@/utils/markdown'
import { saveBlobResponse } from '@/utils/download'

const visible = defineModel<boolean>({ required: true })
const props = defineProps<{ doc: ApiDocWithContent | null }>()

const downloading = ref(false)
const contentRef = ref<HTMLElement | null>(null)
const html = computed(() => renderMarkdown(props.doc?.content))

/** 与 GitHub 一致的标题锚点：小写，去掉标点（保留字母、数字、下划线、中划线和空格），空格转为中划线 */
const slugify = (text: string) =>
  text.trim().toLowerCase().replace(/[^\p{L}\p{M}\p{N}\p{Pc}\- ]/gu, '').replace(/ /g, '-')

/** 文档目录是锚点链接：在弹窗内滚动到对应标题，而不是打开新窗口 */
const handleContentClick = (event: MouseEvent) => {
  const link = (event.target as HTMLElement | null)?.closest('a')
  const href = link?.getAttribute('href')
  if (!link || !href || !href.startsWith('#')) return
  event.preventDefault()
  let target = ''
  try {
    target = decodeURIComponent(href.slice(1)).toLowerCase()
  } catch {
    target = href.slice(1).toLowerCase()
  }
  const headings = contentRef.value?.querySelectorAll<HTMLElement>('h1, h2, h3, h4, h5, h6') ?? []
  const heading = Array.from(headings).find(h => slugify(h.textContent || '') === target)
  heading?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

const handleDownload = async () => {
  if (!props.doc) return
  downloading.value = true
  try {
    const response = await apiDocApi.downloadVersion(props.doc.info.id)
    saveBlobResponse(response, `OPENAPI-${props.doc.info.version}.md`)
  } catch (error: any) {
    ElMessage.error(error?.message || '下载失败，请稍后重试')
  } finally {
    downloading.value = false
  }
}
</script>

<style scoped>
.api-doc-viewer {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.api-doc-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.api-doc-summary {
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  font-size: 13px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
}

.api-doc-summary-text {
  white-space: pre-wrap;
}

.api-doc-markdown {
  max-height: 62vh;
  overflow: auto;
  padding: 4px 4px 4px 0;
}

.api-doc-markdown :deep(pre) {
  overflow-x: auto;
}

.api-doc-markdown :deep(table) {
  display: block;
  overflow-x: auto;
}
</style>
