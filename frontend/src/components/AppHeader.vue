<template>
  <header class="app-header" :class="{ 'has-admin-nav': userStore.role === 'ADMIN' }">
    <div class="header-brand">
      <span class="header-brand-mark"><Tickets /></span>
      <div class="header-copy">
        <span class="product-name">BOBAPI 发票管理系统</span>
        <h1>{{ title }}</h1>
      </div>
    </div>
    <nav v-if="userStore.role === 'ADMIN'" class="admin-nav" aria-label="管理员功能导航">
      <router-link to="/dashboard" exact-active-class="is-active">
        <DataAnalysis />
        <span>数据概览</span>
      </router-link>
      <router-link to="/admin" exact-active-class="is-active" class="nav-with-badge">
        <Files />
        <span>发票管理</span>
        <el-badge v-if="pendingRedFlushCount > 0" :value="pendingRedFlushCount" :max="99" class="nav-item-badge" />
      </router-link>
      <router-link to="/admin/documents" exact-active-class="is-active" class="nav-with-badge">
        <DocumentChecked />
        <span>文件管理</span>
        <el-badge v-if="pendingDocCount > 0" :value="pendingDocCount" :max="99" class="nav-item-badge" />
      </router-link>
      <router-link to="/admin/recharge-requests" exact-active-class="is-active" class="nav-with-badge">
        <Tickets />
        <span>充值审核</span>
        <el-badge v-if="pendingCount > 0" :value="pendingCount" :max="99" class="nav-item-badge" />
      </router-link>
      <router-link to="/admin/users" exact-active-class="is-active">
        <UserFilled />
        <span>用户管理</span>
      </router-link>
      <router-link to="/admin/announcements" exact-active-class="is-active">
        <Promotion />
        <span>公告管理</span>
      </router-link>
      <router-link to="/admin/api-docs" exact-active-class="is-active">
        <Notebook />
        <span>接口文档</span>
      </router-link>
    </nav>
    <nav v-else-if="userStore.role === 'INVOICE_CLERK'" class="admin-nav" aria-label="开票员功能导航">
      <router-link to="/admin" exact-active-class="is-active" class="nav-with-badge">
        <Files />
        <span>发票管理</span>
        <el-badge v-if="pendingRedFlushCount > 0" :value="pendingRedFlushCount" :max="99" class="nav-item-badge" />
      </router-link>
      <router-link to="/admin/documents" exact-active-class="is-active" class="nav-with-badge">
        <DocumentChecked />
        <span>文件管理</span>
        <el-badge v-if="pendingDocCount > 0" :value="pendingDocCount" :max="99" class="nav-item-badge" />
      </router-link>
    </nav>
    <nav v-else class="user-nav" aria-label="用户功能导航">
      <router-link to="/user" exact-active-class="is-active">
        <Files />
        <span>我的发票</span>
      </router-link>
      <router-link to="/user/documents" exact-active-class="is-active">
        <DocumentChecked />
        <span>文件管理</span>
      </router-link>
      <router-link to="/user/quota" exact-active-class="is-active">
        <Wallet />
        <span>我的余额</span>
      </router-link>
      <router-link to="/guide" exact-active-class="is-active">
        <Reading />
        <span>使用说明</span>
      </router-link>
    </nav>
    <div class="header-actions">
      <div class="announcement-action-wrapper">
        <el-badge
          :value="unreadAnnouncementCount"
          :max="99"
          :hidden="unreadAnnouncementCount === 0"
          class="announcement-badge"
        >
          <el-button
            class="header-guide-btn announcement-trigger"
            plain
            :icon="Promotion"
            :aria-label="unreadAnnouncementCount > 0 ? `系统公告（${unreadAnnouncementCount} 条未读）` : '系统公告'"
            @click="showAnnouncementHistory = true"
          >
            系统公告
          </el-button>
        </el-badge>
      </div>
      <div class="guide-action-wrapper">
        <el-tooltip content="查看系统使用说明（弹窗）" placement="bottom" :show-after="300">
          <el-button
            class="header-guide-btn"
            plain
            :icon="QuestionFilled"
            aria-label="查看使用说明"
            @click="handleOpenGuide('quota')"
          >
            使用说明
          </el-button>
        </el-tooltip>
      </div>
      <div v-if="userStore.role === 'ADMIN' || userStore.role === 'INVOICE_CLERK'" class="notification-bell-wrapper">
        <el-tooltip :content="bellTooltipContent" placement="bottom" :show-after="300">
          <div class="notification-bell" role="button" :aria-label="bellTooltipContent" @click="handleBellClick">
            <el-badge :value="totalPendingCount" :max="99" :hidden="totalPendingCount === 0" class="bell-badge">
              <Bell />
            </el-badge>
          </div>
        </el-tooltip>
      </div>
      <div class="user-chip">
        <span class="user-avatar">{{ userInitial }}</span>
        <span class="user-copy">
          <strong>{{ userStore.username }}</strong>
          <small>{{ roleLabel }}</small>
        </span>
      </div>
      <el-button :icon="SwitchButton" plain aria-label="退出登录" @click="handleLogout">退出登录</el-button>
    </div>
    <UserGuideDialog v-model="showGuideDialog" :initial-tab="guideInitialTab" />
    <AnnouncementHistoryDialog v-model="showAnnouncementHistory" />
  </header>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElNotification } from 'element-plus'
import {
  Bell,
  DataAnalysis,
  DocumentChecked,
  Files,
  Notebook,
  Promotion,
  QuestionFilled,
  Reading,
  SwitchButton,
  Tickets,
  UserFilled,
  Wallet
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { rechargeRequestApi } from '@/api/rechargeRequest'
import { invoiceApi } from '@/api/invoice'
import { sealDocumentApi } from '@/api/sealDocument'
import UserGuideDialog from '@/components/UserGuideDialog.vue'
import AnnouncementHistoryDialog from '@/components/AnnouncementHistoryDialog.vue'
import { useAnnouncementStore } from '@/stores/announcement'

defineProps<{ title: string }>()

const router = useRouter()
const userStore = useUserStore()
const announcementStore = useAnnouncementStore()
const showAnnouncementHistory = ref(false)
const unreadAnnouncementCount = computed(() => announcementStore.unread.length)
const pendingCount = ref(0)
const pendingRedFlushCount = ref(0)
const pendingDocCount = ref(0)
let timer: number | null = null
let rechargeBroadcastChannel: BroadcastChannel | null = null
let invoiceBroadcastChannel: BroadcastChannel | null = null
let documentBroadcastChannel: BroadcastChannel | null = null

const roleLabel = computed(() => {
  if (userStore.role === 'ADMIN') return '管理员'
  if (userStore.role === 'INVOICE_CLERK') return '开票员'
  return '普通用户'
})

const showGuideDialog = ref(false)
const guideInitialTab = ref<'quota' | 'invoice' | 'faq'>('quota')

const handleOpenGuide = (tab: 'quota' | 'invoice' | 'faq' = 'quota') => {
  guideInitialTab.value = tab
  showGuideDialog.value = true
}

const handleOpenUserGuideEvent = (e: Event) => {
  const customEvent = e as CustomEvent<{ tab?: 'quota' | 'invoice' | 'faq' }>
  const targetTab = customEvent.detail?.tab || 'quota'
  handleOpenGuide(targetTab)
}

const userInitial = computed(() => userStore.username.trim().slice(0, 1).toUpperCase() || 'U')

const totalPendingCount = computed(() => {
  if (userStore.role === 'ADMIN') {
    return pendingCount.value + pendingRedFlushCount.value + pendingDocCount.value
  }
  if (userStore.role === 'INVOICE_CLERK') {
    return pendingRedFlushCount.value + pendingDocCount.value
  }
  return 0
})

const bellTooltipContent = computed(() => {
  if (userStore.role === 'ADMIN') {
    const parts: string[] = []
    if (pendingCount.value > 0) parts.push(`充值待审核: ${pendingCount.value}`)
    if (pendingRedFlushCount.value > 0) parts.push(`红冲待处理: ${pendingRedFlushCount.value}`)
    if (pendingDocCount.value > 0) parts.push(`文件待盖章: ${pendingDocCount.value}`)
    return parts.length > 0 ? parts.join('，') : '暂无待办通知'
  }
  if (userStore.role === 'INVOICE_CLERK') {
    const parts: string[] = []
    if (pendingRedFlushCount.value > 0) parts.push(`红冲待处理: ${pendingRedFlushCount.value}`)
    if (pendingDocCount.value > 0) parts.push(`文件待盖章: ${pendingDocCount.value}`)
    return parts.length > 0 ? parts.join('，') : '暂无待办通知'
  }
  return '通知'
})

const handleLogout = async () => {
  if (timer !== null) {
    clearInterval(timer)
    timer = null
  }
  userStore.logout()
  ElMessage.success('已退出登录')
  await router.replace('/login')
}

const handleBellClick = () => {
  if (userStore.role === 'INVOICE_CLERK') {
    if (pendingDocCount.value > 0 && pendingRedFlushCount.value === 0) {
      router.push('/admin/documents')
    } else {
      router.push({ path: '/admin', query: { status: 'RED_FLUSH_PENDING' } })
    }
    return
  }
  if (userStore.role === 'ADMIN') {
    if (pendingDocCount.value > 0 && pendingCount.value === 0 && pendingRedFlushCount.value === 0) {
      router.push('/admin/documents')
    } else if (pendingRedFlushCount.value > 0 && pendingCount.value === 0) {
      router.push({ path: '/admin', query: { status: 'RED_FLUSH_PENDING' } })
    } else {
      router.push('/admin/recharge-requests')
    }
  }
}

const loadPendingCount = async () => {
  if (userStore.role === 'ADMIN' && userStore.token) {
    try {
      const count = await rechargeRequestApi.getPendingCount()
      pendingCount.value = Number(count) || 0
    } catch (error: any) {
      // 忽略未登录或网络中断静默处理
    }
  }
}

const loadPendingRedFlushCount = async (notifyNew = false) => {
  if ((userStore.role === 'ADMIN' || userStore.role === 'INVOICE_CLERK') && userStore.token) {
    try {
      const prevCount = pendingRedFlushCount.value
      const count = await invoiceApi.getPendingRedFlushCount()
      const newCount = Number(count) || 0
      pendingRedFlushCount.value = newCount
      if (notifyNew && newCount > prevCount) {
        ElNotification({
          title: '发票红冲待处理提醒',
          message: `收到新的发票红冲申请（当前共有 ${newCount} 笔待处理），点击可前往处理`,
          type: 'warning',
          duration: 6000,
          onClick: () => {
            router.push({ path: '/admin', query: { status: 'RED_FLUSH_PENDING' } })
          }
        })
      }
    } catch (error: any) {
      // 忽略未登录或网络中断静默处理
    }
  }
}

const loadPendingDocCount = async (notifyNew = false) => {
  if ((userStore.role === 'ADMIN' || userStore.role === 'INVOICE_CLERK') && userStore.token) {
    try {
      const prevCount = pendingDocCount.value
      const count = await sealDocumentApi.getPendingCount()
      const newCount = Number(count) || 0
      pendingDocCount.value = newCount
      if (notifyNew && newCount > prevCount) {
        ElNotification({
          title: '文件盖章待处理提醒',
          message: `收到新的证明文件盖章申请（当前共有 ${newCount} 笔待处理），点击可前往交付`,
          type: 'warning',
          duration: 6000,
          onClick: () => {
            router.push('/admin/documents')
          }
        })
      }
    } catch (_) {
      // 忽略错误
    }
  }
}

const handleRefreshAll = () => {
  loadPendingCount()
  loadPendingRedFlushCount(false)
  loadPendingDocCount(false)
}

const handleRedFlushAppliedEvent = () => {
  loadPendingRedFlushCount(true)
}

const handleDocumentUpdatedEvent = (e: Event) => {
  const customEvent = e as CustomEvent<{ type?: string }>
  loadPendingDocCount(customEvent.detail?.type === 'document-uploaded')
}

onMounted(() => {
  handleRefreshAll()

  // 1. 定时每 8 秒轮询一次
  timer = window.setInterval(handleRefreshAll, 8000)

  // 2. 跨标签页即时同步
  if (typeof window !== 'undefined' && 'BroadcastChannel' in window) {
    try {
      rechargeBroadcastChannel = new BroadcastChannel('bobapi-recharge-events')
      rechargeBroadcastChannel.onmessage = () => {
        loadPendingCount()
      }
    } catch (_) {}

    try {
      invoiceBroadcastChannel = new BroadcastChannel('bobapi-invoice-events')
      invoiceBroadcastChannel.onmessage = (event) => {
        if (event.data?.type === 'invoice-red-flush-applied') {
          loadPendingRedFlushCount(true)
        } else {
          loadPendingRedFlushCount(false)
        }
      }
    } catch (_) {}

    try {
      documentBroadcastChannel = new BroadcastChannel('bobapi-document-events')
      documentBroadcastChannel.onmessage = (event) => {
        loadPendingDocCount(event.data?.type === 'document-uploaded')
      }
    } catch (_) {}
  }

  // 3. 标签页激活 / 窗口聚焦 / 自定义事件即时拉取
  window.addEventListener('visibilitychange', handleRefreshAll)
  window.addEventListener('focus', handleRefreshAll)
  window.addEventListener('recharge-created', handleRefreshAll)
  window.addEventListener('recharge-reviewed', handleRefreshAll)
  window.addEventListener('invoice-red-flush-applied', handleRedFlushAppliedEvent)
  window.addEventListener('invoice-red-flush-processed', handleRefreshAll)
  window.addEventListener('document-updated', handleDocumentUpdatedEvent)
  window.addEventListener('open-user-guide', handleOpenUserGuideEvent)
})

onBeforeUnmount(() => {
  if (timer !== null) {
    clearInterval(timer)
    timer = null
  }
  if (rechargeBroadcastChannel) {
    rechargeBroadcastChannel.close()
    rechargeBroadcastChannel = null
  }
  if (invoiceBroadcastChannel) {
    invoiceBroadcastChannel.close()
    invoiceBroadcastChannel = null
  }
  if (documentBroadcastChannel) {
    documentBroadcastChannel.close()
    documentBroadcastChannel = null
  }
  window.removeEventListener('visibilitychange', handleRefreshAll)
  window.removeEventListener('focus', handleRefreshAll)
  window.removeEventListener('recharge-created', handleRefreshAll)
  window.removeEventListener('recharge-reviewed', handleRefreshAll)
  window.removeEventListener('invoice-red-flush-applied', handleRedFlushAppliedEvent)
  window.removeEventListener('invoice-red-flush-processed', handleRefreshAll)
  window.removeEventListener('document-updated', handleDocumentUpdatedEvent)
  window.removeEventListener('open-user-guide', handleOpenUserGuideEvent)
})
</script>

<style scoped>
.nav-with-badge {
  position: relative;
  display: inline-flex;
  align-items: center;
}

.nav-item-badge {
  margin-left: 4px;
}

.nav-item-badge :deep(.el-badge__content) {
  background-color: #e53935 !important;
  color: #ffffff !important;
  font-weight: 700;
  font-size: 10px;
  height: 16px;
  line-height: 16px;
  min-width: 16px;
  padding: 0 4px;
  border-radius: 8px;
  border: 1px solid var(--color-surface, #ffffff);
}

.app-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  min-height: 82px;
  padding: 14px 32px;
  background: var(--color-surface);
  border-bottom: 1px solid var(--color-border);
}

.header-brand,
.header-actions,
.user-chip,
.admin-nav,
.admin-nav a {
  display: flex;
  align-items: center;
}

.header-brand {
  min-width: 0;
  gap: 13px;
}

.header-brand-mark {
  display: grid;
  flex: 0 0 auto;
  width: 42px;
  height: 42px;
  place-items: center;
  color: #fff;
  background: var(--color-primary);
  border-radius: 7px;
}

.header-brand-mark :deep(svg) {
  width: 22px;
  height: 22px;
}

.header-copy {
  min-width: 0;
  white-space: nowrap;
}

.product-name {
  display: block;
  margin-bottom: 2px;
  color: var(--color-text-muted);
  font-size: 11px;
  font-weight: 650;
}

h1 {
  overflow: hidden;
  margin: 0;
  color: var(--color-text);
  font-size: 19px;
  font-weight: 680;
  line-height: 1.35;
  letter-spacing: 0;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.guide-action-wrapper {
  display: flex;
  align-items: center;
}

.header-guide-btn {
  font-size: 12.5px;
  color: var(--color-primary);
  border-color: var(--color-border);
}

.header-guide-btn:hover {
  color: var(--color-primary-hover);
  background: var(--color-primary-soft);
  border-color: var(--color-primary);
}

.notification-bell-wrapper {
  display: flex;
  align-items: center;
}

.notification-bell {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 38px;
  cursor: pointer;
  color: var(--color-text-muted);
  border-radius: 8px;
  transition: background-color 160ms ease, color 160ms ease;
}

.notification-bell:hover {
  color: var(--color-primary);
  background: var(--color-primary-soft);
}

.announcement-action-wrapper {
  display: flex;
  align-items: center;
}

.announcement-badge :deep(.el-badge__content) {
  background-color: var(--color-danger);
  border: 2px solid var(--color-surface, #ffffff);
  font-weight: 700;
  font-size: 11px;
  height: 18px;
  line-height: 14px;
  min-width: 18px;
  padding: 0 5px;
}

.bell-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.bell-badge :deep(svg) {
  width: 20px;
  height: 20px;
}

.bell-badge :deep(.el-badge__content) {
  background-color: #e53935 !important;
  color: #ffffff !important;
  font-weight: 700;
  font-size: 11px;
  height: 18px;
  line-height: 18px;
  min-width: 18px;
  padding: 0 5px;
  border-radius: 9px;
  border: 2px solid var(--color-surface, #ffffff);
  box-shadow: 0 2px 4px rgba(229, 57, 53, 0.35);
}

.admin-nav {
  flex: 0 0 auto;
  padding: 3px;
  background: var(--color-surface-muted);
  border: 1px solid var(--color-border);
  border-radius: 7px;
}

.admin-nav a {
  gap: 6px;
  min-height: 34px;
  padding: 0 12px;
  color: var(--color-text-muted);
  border-radius: 5px;
  font-size: 12px;
  font-weight: 650;
  text-decoration: none;
  transition: color 160ms ease, background-color 160ms ease, box-shadow 160ms ease;
}

.admin-nav a:hover {
  color: var(--color-primary);
}

.admin-nav a.is-active {
  color: var(--color-primary);
  background: var(--color-surface);
  box-shadow: 0 1px 3px rgba(24, 39, 34, 0.1);
}

.admin-nav svg {
  width: 15px;
  height: 15px;
}

.user-nav {
  flex: 0 0 auto;
  padding: 3px;
  background: var(--color-surface-muted);
  border: 1px solid var(--color-border);
  border-radius: 7px;
}

.user-nav a {
  gap: 6px;
  min-height: 34px;
  padding: 0 12px;
  color: var(--color-text-muted);
  border-radius: 5px;
  font-size: 12px;
  font-weight: 650;
  text-decoration: none;
  transition: color 160ms ease, background-color 160ms ease, box-shadow 160ms ease;
}

.user-nav a:hover {
  color: var(--color-primary);
}

.user-nav a.is-active {
  color: var(--color-primary);
  background: var(--color-surface);
  box-shadow: 0 1px 3px rgba(24, 39, 34, 0.1);
}

.user-nav svg {
  width: 15px;
  height: 15px;
}

.user-chip {
  gap: 9px;
}

.user-avatar {
  display: grid;
  width: 34px;
  height: 34px;
  place-items: center;
  color: var(--color-primary);
  background: var(--color-primary-soft);
  border: 1px solid #d5e6e0;
  border-radius: 50%;
  font-size: 13px;
  font-weight: 700;
}

.user-copy {
  display: grid;
  gap: 1px;
  min-width: 72px;
}

.user-copy strong {
  overflow: hidden;
  max-width: 136px;
  color: var(--color-text);
  font-size: 12px;
  font-weight: 650;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-copy small {
  color: var(--color-text-muted);
  font-size: 10px;
}

/* 管理员导航项较多：中等宽度屏幕上导航单独占一行，避免挤压左侧系统名称 */
@media (min-width: 769px) and (max-width: 1440px) {
  .app-header.has-admin-nav {
    flex-wrap: wrap;
    row-gap: 12px;
  }

  .app-header.has-admin-nav .admin-nav {
    order: 3;
    width: 100%;
    overflow-x: auto;
  }

  .app-header.has-admin-nav .header-actions {
    margin-left: auto;
  }
}

@media (max-width: 768px) {
  .app-header {
    flex-wrap: wrap;
    gap: 12px;
    min-height: 68px;
    padding: max(12px, env(safe-area-inset-top, 12px)) max(14px, env(safe-area-inset-right, 14px)) 12px max(14px, env(safe-area-inset-left, 14px));
  }

  .header-brand-mark {
    width: 36px;
    height: 36px;
  }

  .product-name,
  .user-chip {
    display: none;
  }

  h1 {
    font-size: 16px;
  }

  .header-actions {
    gap: 8px;
  }

  .header-actions :deep(.el-button span) {
    display: none;
  }

  .header-actions :deep(.el-button) {
    width: 38px;
    height: 38px;
    min-height: 38px;
    padding: 0;
  }

  .admin-nav,
  .user-nav {
    order: 3;
    width: 100%;
    display: flex;
    overflow-x: auto;
    -webkit-overflow-scrolling: touch;
  }

  .admin-nav a,
  .user-nav a {
    flex: 1 0 auto;
    justify-content: center;
    min-width: max-content;
    padding: 0 10px;
    font-size: 12px;
  }
}
</style>
