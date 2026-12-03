// @vitest-environment happy-dom

import { describe, expect, it, vi } from 'vitest'
import { copyImageToClipboard, copyTextToClipboard } from './clipboard'

describe('copyTextToClipboard', () => {
  it('throws error when navigator.clipboard is not supported', async () => {
    const originalClipboard = navigator.clipboard
    Object.defineProperty(navigator, 'clipboard', {
      value: undefined,
      configurable: true
    })

    await expect(copyTextToClipboard('test')).rejects.toThrow('当前浏览器环境不支持复制到剪贴板')

    // Restore
    Object.defineProperty(navigator, 'clipboard', {
      value: originalClipboard,
      configurable: true
    })
  })

  it('calls navigator.clipboard.writeText with correct text', async () => {
    const mockWriteText = vi.fn().mockResolvedValue(undefined)
    
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText: mockWriteText },
      configurable: true,
      writable: true
    })

    const testText = 'Hello World'
    await copyTextToClipboard(testText)

    expect(mockWriteText).toHaveBeenCalledTimes(1)
    expect(mockWriteText).toHaveBeenCalledWith(testText)
  })

  it('throws error when writeText fails', async () => {
    const mockWriteText = vi.fn().mockRejectedValue(new Error('Write failed'))
    
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText: mockWriteText },
      configurable: true,
      writable: true
    })

    await expect(copyTextToClipboard('test')).rejects.toThrow()
  })
})

describe('copyImageToClipboard', () => {
  it('throws error when navigator.clipboard or ClipboardItem is not supported', async () => {
    const originalClipboard = navigator.clipboard
    Object.defineProperty(navigator, 'clipboard', {
      value: undefined,
      configurable: true
    })

    const blob = new Blob(['test'], { type: 'image/png' })
    await expect(copyImageToClipboard(blob)).rejects.toThrow('当前浏览器环境不支持复制图片到剪贴板')

    // Restore
    Object.defineProperty(navigator, 'clipboard', {
      value: originalClipboard,
      configurable: true
    })
  })

  it('calls navigator.clipboard.write when supported', async () => {
    const mockWrite = vi.fn().mockResolvedValue(undefined)
    
    // Mock ClipboardItem
    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob>) {
        this.types = Object.keys(items)
      }
    }

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })

    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    const blob = new Blob(['png data'], { type: 'image/png' })
    await copyImageToClipboard(blob)

    expect(mockWrite).toHaveBeenCalledTimes(1)
  })

  it('calls navigator.clipboard.write synchronously before async image loader resolves', async () => {
    let resolveBlob!: (blob: Blob) => void
    const deferredBlob = new Promise<Blob>((resolve) => {
      resolveBlob = resolve
    })

    const createdItems: Array<Record<string, Blob | Promise<Blob>>> = []
    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        this.types = Object.keys(items)
        createdItems.push(items)
      }
    }

    const mockWrite = vi.fn().mockImplementation(async (items: MockClipboardItem[]) => {
      await items[0].items['image/png']
    })

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })
    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    const copyPromise = copyImageToClipboard(() => deferredBlob)

    // 在异步图片尚未返回前，clipboard.write 必须在点击同一调用栈中已发起
    expect(mockWrite).toHaveBeenCalledTimes(1)
    expect(createdItems[0]['image/png']).toBeInstanceOf(Promise)

    resolveBlob(new Blob(['async png'], { type: 'image/png' }))
    await copyPromise
  })

  it('attempts window.focus and retries once when document is not focused initially', async () => {
    let focused = false
    const hasFocusSpy = vi.spyOn(document, 'hasFocus').mockImplementation(() => focused)
    const focusSpy = vi.spyOn(window, 'focus').mockImplementation(() => {
      focused = true
    })

    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        this.types = Object.keys(items)
      }
    }

    const mockWrite = vi.fn()
      .mockRejectedValueOnce(new DOMException("Failed to execute 'write' on 'Clipboard': Document is not focused.", 'NotAllowedError'))
      .mockResolvedValueOnce(undefined)

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })
    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    await copyImageToClipboard(async () => new Blob(['png'], { type: 'image/png' }))

    expect(focusSpy).toHaveBeenCalled()
    expect(mockWrite).toHaveBeenCalledTimes(2)

    hasFocusSpy.mockRestore()
    focusSpy.mockRestore()
  })

  it('throws friendly Chinese error when document remains unfocused after retry', async () => {
    const hasFocusSpy = vi.spyOn(document, 'hasFocus').mockReturnValue(false)
    const focusSpy = vi.spyOn(window, 'focus').mockImplementation(() => {})

    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        this.types = Object.keys(items)
      }
    }

    const notFocusedError = new DOMException("Failed to execute 'write' on 'Clipboard': Document is not focused.", 'NotAllowedError')
    const mockWrite = vi.fn().mockRejectedValue(notFocusedError)

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })
    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    await expect(
      copyImageToClipboard(async () => new Blob(['png'], { type: 'image/png' }))
    ).rejects.toThrow('写入剪贴板失败：当前页面未获得焦点，请点击页面后重试')

    expect(mockWrite).toHaveBeenCalledTimes(2)

    hasFocusSpy.mockRestore()
    focusSpy.mockRestore()
  })

  it('falls back to waiting for resolved blob when ClipboardItem rejects Promise input with TypeError', async () => {
    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        if (!(items['image/png'] instanceof Blob)) {
          throw new TypeError('Failed to construct ClipboardItem: value is not a Blob')
        }
        this.types = Object.keys(items)
      }
    }

    const mockWrite = vi.fn().mockResolvedValue(undefined)

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })
    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    const pngBlob = new Blob(['fallback png'], { type: 'image/png' })
    await copyImageToClipboard(async () => pngBlob)

    expect(mockWrite).toHaveBeenCalledTimes(1)
    expect(mockWrite.mock.calls[0][0][0].items['image/png']).toBe(pngBlob)
  })

  it('retries Promise ClipboardItem write immediately after focus recovery before async image resolves', async () => {
    let resolveBlob!: (blob: Blob) => void
    const deferredBlob = new Promise<Blob>((resolve) => {
      resolveBlob = resolve
    })

    let focused = false
    const hasFocusSpy = vi.spyOn(document, 'hasFocus').mockImplementation(() => focused)
    const focusSpy = vi.spyOn(window, 'focus').mockImplementation(() => {
      focused = true
    })

    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        this.types = Object.keys(items)
      }
    }

    const mockWrite = vi.fn()
      .mockRejectedValueOnce(new DOMException("Failed to execute 'write' on 'Clipboard': Document is not focused.", 'NotAllowedError'))
      .mockImplementationOnce(async (items: MockClipboardItem[]) => {
        await items[0].items['image/png']
      })

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })
    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    const copyPromise = copyImageToClipboard(() => deferredBlob)
    // 排空微任务队列（此时 deferredBlob 仍未 resolve），确认第二次重试已立即触发
    await new Promise(resolve => setTimeout(resolve, 0))

    expect(focusSpy).toHaveBeenCalled()
    expect(mockWrite).toHaveBeenCalledTimes(2)
    expect(mockWrite.mock.calls[1][0][0].items['image/png']).toBeInstanceOf(Promise)

    resolveBlob(new Blob(['delayed png'], { type: 'image/png' }))
    await copyPromise

    hasFocusSpy.mockRestore()
    focusSpy.mockRestore()
  })

  it('throws friendly Chinese error when NotAllowedError denies clipboard permission', async () => {
    class MockClipboardItem {
      types: string[]
      constructor(public items: Record<string, Blob | Promise<Blob>>) {
        this.types = Object.keys(items)
      }
    }

    const mockWrite = vi.fn().mockRejectedValue(
      new DOMException('Write permission denied.', 'NotAllowedError')
    )

    Object.defineProperty(window, 'ClipboardItem', {
      value: MockClipboardItem,
      configurable: true,
      writable: true
    })
    Object.defineProperty(navigator, 'clipboard', {
      value: { write: mockWrite },
      configurable: true,
      writable: true
    })

    await expect(
      copyImageToClipboard(new Blob(['png'], { type: 'image/png' }))
    ).rejects.toThrow('写入剪贴板失败：浏览器拒绝了剪贴板权限，请允许剪贴板访问后重试')
  })
})
