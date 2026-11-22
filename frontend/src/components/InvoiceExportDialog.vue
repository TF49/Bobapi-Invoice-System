<template>
  <el-dialog
    :model-value="modelValue"
    title="导出开票记录"
    width="560px"
    class="invoice-export-dialog"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
    @open="handleOpen"
  >
    <div class="export-summary">
      将导出当前筛选结果 <strong class="export-count">{{ rows.length }}</strong> 条记录，请勾选需要导出的字段：
    </div>

    <div class="export-field-toolbar">
      <span class="export-selected">已选 {{ selectedKeys.length }} / {{ fields.length }} 项</span>
      <div>
        <el-button link type="primary" class="export-select-all" @click="selectAll">全选</el-button>
        <el-button link type="primary" class="export-clear" @click="clearAll">清空</el-button>
        <el-button link class="export-reset" @click="resetDefault">恢复默认</el-button>
      </div>
    </div>

    <el-checkbox-group v-model="selectedKeys" class="export-field-grid">
      <el-checkbox
        v-for="field in fields"
        :key="field.key"
        :value="field.key"
        class="export-field-checkbox"
      >
        {{ field.label }}
      </el-checkbox>
    </el-checkbox-group>

    <p v-if="disabledReason" class="export-hint">{{ disabledReason }}</p>

    <template #footer>
      <div class="dialog-footer">
        <el-button @click="emit('update:modelValue', false)">取消</el-button>
        <el-button
          type="primary"
          class="export-confirm"
          :disabled="Boolean(disabledReason)"
          :loading="exporting"
          @click="handleConfirm"
        >
          确定导出
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { Invoice } from '@/api/invoice'
import {
  exportInvoicesToExcel,
  getDefaultExportFieldKeys,
  getExportFields,
  loadExportFieldKeys,
  resolveExportFields,
  saveExportFieldKeys
} from '@/utils/invoiceExport'

const props = withDefaults(defineProps<{
  modelValue: boolean
  rows: Invoice[]
  isAdmin?: boolean
}>(), {
  isAdmin: false
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'exported', payload: { fileName: string; count: number }): void
}>()

const fields = computed(() => getExportFields(props.isAdmin))
const selectedKeys = ref<string[]>(loadExportFieldKeys(props.isAdmin))
const exporting = ref(false)

const disabledReason = computed(() => {
  if (props.rows.length === 0) return '当前筛选结果为空，没有可导出的记录'
  if (selectedKeys.value.length === 0) return '请至少勾选一个导出字段'
  return ''
})

const handleOpen = () => {
  selectedKeys.value = loadExportFieldKeys(props.isAdmin)
}

const selectAll = () => {
  selectedKeys.value = fields.value.map((field) => field.key)
}

const clearAll = () => {
  selectedKeys.value = []
}

const resetDefault = () => {
  selectedKeys.value = getDefaultExportFieldKeys(props.isAdmin)
}

const handleConfirm = () => {
  if (disabledReason.value) return
  exporting.value = true
  try {
    // 按字段定义顺序保存，保证列顺序稳定
    const keys = resolveExportFields(selectedKeys.value, props.isAdmin).map((field) => field.key)
    const fileName = exportInvoicesToExcel(props.rows, keys, props.isAdmin)
    saveExportFieldKeys(props.isAdmin, keys)
    ElMessage.success(`已导出 ${props.rows.length} 条记录`)
    emit('exported', { fileName, count: props.rows.length })
    emit('update:modelValue', false)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '导出失败，请重试')
  } finally {
    exporting.value = false
  }
}
</script>

<style scoped>
.export-summary {
  color: var(--el-text-color-regular);
  line-height: 1.6;
}

.export-count {
  color: var(--el-color-primary);
  font-size: 16px;
  margin: 0 2px;
}

.export-field-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 14px 0 8px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.export-selected {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.export-field-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 4px 12px;
}

.export-field-checkbox {
  margin-right: 0;
}

.export-hint {
  margin: 12px 0 0;
  color: var(--el-color-warning);
  font-size: 13px;
}

@media (max-width: 640px) {
  .export-field-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
