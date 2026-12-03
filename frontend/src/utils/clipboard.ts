/**
 * 将文本复制到系统剪贴板（支持现代 API 与 document.execCommand 降级）
 */
export async function copyTextToClipboard(text: string): Promise<void> {
  if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text)
      return
    } catch (err: any) {
      // 若因非安全上下文（如 HTTP）或权限拒绝，尝试降级
    }
  }

  // 降级兼容：用于非安全上下文（HTTP）或不支持 Clipboard API 的环境
  if (typeof document !== 'undefined' && typeof document.execCommand === 'function') {
    try {
      const textarea = document.createElement('textarea')
      textarea.value = text
      textarea.setAttribute('readonly', '')
      textarea.style.position = 'fixed'
      textarea.style.left = '-9999px'
      textarea.style.top = '-9999px'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.focus()
      textarea.select()
      const successful = document.execCommand('copy')
      document.body.removeChild(textarea)
      if (successful) {
        return
      }
    } catch {
      // 忽略错误并抛出统一步骤异常
    }
  }

  throw new Error('当前浏览器环境不支持复制到剪贴板')
}

export type ImageBlobSource = Blob | Promise<Blob> | (() => Promise<Blob>)

const DOCUMENT_NOT_FOCUSED_MSG = '写入剪贴板失败：当前页面未获得焦点，请点击页面后重试'
const PERMISSION_DENIED_MSG = '写入剪贴板失败：浏览器拒绝了剪贴板权限，请允许剪贴板访问后重试'

function tryRestoreDocumentFocus(): void {
  if (typeof document !== 'undefined' && typeof document.hasFocus === 'function' && !document.hasFocus()) {
    if (typeof window !== 'undefined' && typeof window.focus === 'function') {
      try {
        window.focus()
      } catch {
        // 忽略部分环境下的聚焦异常
      }
    }
  }
}

function isDocumentNotFocusedError(err: unknown): boolean {
  const message = String((err as { message?: unknown })?.message || '')
  return /document is not focused|not focused/i.test(message)
}

function isPermissionDeniedError(err: unknown): boolean {
  return (err as { name?: unknown })?.name === 'NotAllowedError' && !isDocumentNotFocusedError(err)
}

function toClipboardWriteError(err: any): Error {
  if (isDocumentNotFocusedError(err)) {
    return new Error(DOCUMENT_NOT_FOCUSED_MSG)
  }
  if (isPermissionDeniedError(err)) {
    return new Error(PERMISSION_DENIED_MSG)
  }
  return new Error(err?.message || '写入剪贴板失败，请检查浏览器权限')
}

async function toPngBlob(blob: Blob): Promise<Blob> {
  if (blob.type === 'image/png') {
    return blob
  }
  try {
    return await convertBlobToPng(blob)
  } catch {
    // 如果转换失败（例如非图片），保留原始 blob 尝试写入或抛出异常
    return blob
  }
}

/**
 * 将图片 Blob（或异步加载回调）复制到系统剪贴板
 */
export async function copyImageToClipboard(source: ImageBlobSource): Promise<void> {
  if (
    typeof navigator === 'undefined' ||
    typeof navigator.clipboard?.write !== 'function' ||
    typeof ClipboardItem === 'undefined'
  ) {
    throw new Error('当前浏览器环境不支持复制图片到剪贴板')
  }

  // 同步 PNG Blob 直接写入；异步加载或需转码的图片同步传入 Promise，保留点击时的焦点与激活态
  if (source instanceof Blob && source.type === 'image/png') {
    await executeWriteWithFocusRetry(() =>
      navigator.clipboard.write([
        new ClipboardItem({
          'image/png': source
        })
      ])
    )
    return
  }

  let hasSourceError = false
  let sourceError: unknown = null

  const resolveRawBlob = (): Promise<Blob> => {
    if (source instanceof Blob) {
      return Promise.resolve(source)
    }
    try {
      return Promise.resolve(typeof source === 'function' ? source() : source)
    } catch (err) {
      return Promise.reject(err)
    }
  }

  const rawBlobPromise = resolveRawBlob().catch((err) => {
    hasSourceError = true
    sourceError = err
    throw err
  })

  const pngBlobPromise = rawBlobPromise.then(toPngBlob)
  // 防止 clipboard.write 提前失败时触发未捕获的 Promise rejection
  pngBlobPromise.catch(() => {})

  const writePromiseClipboardItem = async (data: Blob | Promise<Blob>): Promise<void> => {
    await navigator.clipboard.write([
      new ClipboardItem({
        'image/png': data
      })
    ])
    await pngBlobPromise
  }

  try {
    await executeWriteWithFocusRetry(() => writePromiseClipboardItem(pngBlobPromise))
  } catch (err: any) {
    if (hasSourceError) {
      throw sourceError
    }

    // 若浏览器不支持在 ClipboardItem 中传入 Promise，降级为等待图片就绪后再写入
    if (err instanceof TypeError) {
      const resolvedPng = await pngBlobPromise
      await executeWriteWithFocusRetry(() => writePromiseClipboardItem(resolvedPng))
      return
    }

    throw err
  }
}

async function executeWriteWithFocusRetry(writeFn: () => Promise<void>): Promise<void> {
  const attempt = async () => {
    tryRestoreDocumentFocus()
    await writeFn()
  }

  try {
    await attempt()
  } catch (err: any) {
    if (isDocumentNotFocusedError(err)) {
      try {
        await attempt()
        return
      } catch (retryErr: any) {
        if (retryErr instanceof TypeError) {
          throw retryErr
        }
        throw toClipboardWriteError(retryErr)
      }
    }
    if (err instanceof TypeError) {
      throw err
    }
    throw toClipboardWriteError(err)
  }
}

function convertBlobToPng(blob: Blob): Promise<Blob> {
  return new Promise((resolve, reject) => {
    if (typeof HTMLCanvasElement === 'undefined' || typeof Image === 'undefined') {
      reject(new Error('环境不支持 Canvas 图片转换'))
      return
    }

    const img = new Image()
    const url = URL.createObjectURL(blob)
    img.onload = () => {
      URL.revokeObjectURL(url)
      const canvas = document.createElement('canvas')
      canvas.width = img.naturalWidth || img.width || 100
      canvas.height = img.naturalHeight || img.height || 100
      const ctx = canvas.getContext('2d')
      if (!ctx) {
        reject(new Error('无法创建 Canvas 上下文'))
        return
      }
      ctx.drawImage(img, 0, 0)
      canvas.toBlob((b) => {
        if (b) {
          resolve(b)
        } else {
          reject(new Error('图片转换 PNG 失败'))
        }
      }, 'image/png')
    }
    img.onerror = () => {
      URL.revokeObjectURL(url)
      reject(new Error('图片加载失败，无法复制'))
    }
    img.src = url
  })
}
