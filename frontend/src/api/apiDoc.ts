import request from '@/utils/request'
import type { AxiosResponse } from 'axios'

/** 接口文档（OPENAPI.md）版本信息，不含正文 */
export interface ApiDocVersion {
  id: number
  version: string
  summary: string
  fileName: string
  fileSize: number
  contentSha256: string
  current: boolean
  uploadedByName?: string | null
  createdAt: string
  updatedAt: string
}

export interface ApiDocWithContent {
  info: ApiDocVersion
  content: string
}

export interface ApiDocUploadPayload {
  file: File
  version: string
  summary: string
  publishAnnouncement: boolean
}

/** 下游程序拉取接口文档的地址（需携带 X-API-KEY） */
export const OPEN_API_DOC_VERSION_PATH = '/api/open/v1/docs/version'
export const OPEN_API_DOC_MARKDOWN_PATH = '/api/open/v1/docs/openapi.md'

export const apiDocApi = {
  /** 当前发布版本（含正文）；尚未发布时为 null */
  getCurrent() {
    return request.get<any, ApiDocWithContent | null>('/api-docs/current')
  },

  listVersions() {
    return request.get<any, ApiDocVersion[]>('/api-docs/versions')
  },

  getVersion(id: number) {
    return request.get<any, ApiDocWithContent>(`/api-docs/versions/${id}`)
  },

  downloadCurrent() {
    return request.get<Blob, AxiosResponse<Blob>>('/api-docs/current/download', { responseType: 'blob' })
  },

  downloadVersion(id: number) {
    return request.get<Blob, AxiosResponse<Blob>>(`/api-docs/versions/${id}/download`, { responseType: 'blob' })
  },

  /** 管理员上传新版本，上传后即为当前版本 */
  upload(payload: ApiDocUploadPayload) {
    const formData = new FormData()
    formData.append('file', payload.file)
    formData.append('version', payload.version)
    formData.append('summary', payload.summary)
    formData.append('publishAnnouncement', String(payload.publishAnnouncement))
    return request.post<any, ApiDocVersion>('/api-docs/admin/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },

  /** 管理员把历史版本恢复为当前版本 */
  setCurrent(id: number) {
    return request.put<any, ApiDocVersion>(`/api-docs/admin/versions/${id}/current`)
  }
}

export function formatDocSize(bytes?: number | null): string {
  if (!bytes) return '0 B'
  if (bytes < 1024) return `${bytes} B`
  return `${(bytes / 1024).toFixed(1)} KB`
}

export function formatDocTime(value?: string | null): string {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false
  }).format(date)
}

/** 默认版本号：当天日期，如 2026.11.26 */
export function defaultDocVersion(now = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${now.getFullYear()}.${pad(now.getMonth() + 1)}.${pad(now.getDate())}`
}
