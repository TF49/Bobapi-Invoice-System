import { ElMessage } from 'element-plus'
import { copyImageToClipboard } from '@/utils/clipboard'
import { ApiRequestError } from '@/utils/request'

export const PDF_COPY_UNSUPPORTED_MESSAGE = '该发票为 PDF 格式，暂不支持直接复制图片，请使用下载功能'

class PdfInvoiceCopyError extends Error {
  constructor() {
    super(PDF_COPY_UNSUPPORTED_MESSAGE)
    this.name = 'PdfInvoiceCopyError'
  }
}

/**
 * 复制发票图片到剪贴板并统一处理 PDF 提示与错误反馈。
 */
export async function copyInvoiceImage(
  loadBlob: () => Promise<Blob>,
  fileName?: string | null
): Promise<void> {
  if (fileName?.toLowerCase().endsWith('.pdf')) {
    ElMessage.warning(PDF_COPY_UNSUPPORTED_MESSAGE)
    return
  }

  try {
    await copyImageToClipboard(async () => {
      const blob = await loadBlob()
      if (blob.type === 'application/pdf') {
        throw new PdfInvoiceCopyError()
      }
      return blob
    })
    ElMessage.success('发票图片已复制到剪贴板')
  } catch (error: any) {
    if (error instanceof PdfInvoiceCopyError) {
      ElMessage.warning(error.message)
      return
    }
    console.error('复制发票图片失败', error)
    if (!(error instanceof ApiRequestError)) {
      const msg = error?.message || '复制图片失败，请稍后重试'
      ElMessage.error(msg)
    }
  }
}
