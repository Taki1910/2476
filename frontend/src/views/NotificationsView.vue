<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { formatDateTime } from '../format'
import { t } from '../i18n'
import { canViewNotifications, markRead, notificationLabels, notifications, unreadCount, type OrderNotification } from '../notifications'
import { session } from '../session'

const router = useRouter()
const items = ref<OrderNotification[]>([])
const page = ref(0)
const hasNext = ref(false)
const loading = ref(true)
const failed = ref(false)
const marking = ref(false)
const markFailed = ref(false)
const controller = new AbortController()
const generation = session.generation
const current = () => !controller.signal.aborted && generation === session.generation && canViewNotifications.value

async function load(next = page.value) {
  if (!current()) return
  loading.value = true
  failed.value = markFailed.value = false
  page.value = next
  try {
    const result = await notifications(next, controller.signal)
    if (!current()) return
    items.value = result.items
    hasNext.value = result.hasNext
    unreadCount.value = result.unreadCount
  } catch { failed.value = true }
  finally { loading.value = false }
}

async function openOrder(item: OrderNotification) {
  if (marking.value || !current()) return
  if (!item.readAt) {
    marking.value = true
    markFailed.value = false
    try {
      const result = await markRead(item.id, controller.signal)
      if (!current()) return
      unreadCount.value = result.unreadCount
    } catch {
      markFailed.value = true
    } finally { marking.value = false }
  }
  await router.push({ name: 'order-status', params: { id: item.orderId } })
}

onMounted(() => load())
onBeforeUnmount(() => controller.abort())
</script>

<template>
  <div v-if="canViewNotifications" class="orders-page">
    <div class="orders-heading"><h1>{{ t('Notifications') }}</h1><RouterLink class="text-button" to="/orders">{{ t('My Orders') }}</RouterLink></div>
    <div v-if="loading" class="queue-loading" role="status">{{ t('Loading notifications…') }}</div>
    <section v-else-if="failed" class="inline-state" role="alert">
      <h2>{{ t('Notifications unavailable') }}</h2>
      <button type="button" class="text-button" @click="load()">{{ t('Try again') }}</button>
    </section>
    <div v-else class="orders-list" :aria-busy="marking">
      <p v-if="!items.length" class="orders-empty">{{ t('No notifications yet.') }}</p>
      <p v-if="markFailed" class="form-error" role="alert">{{ t('Could not mark this notification as read. Select it again to retry.') }}</p>
      <button v-for="item in items" :key="item.id" type="button" class="notification-row" :disabled="marking" @click="openOrder(item)">
        <span>
          <strong v-if="!item.readAt" class="eyebrow">{{ t('Unread') }}</strong>
          <strong>{{ t(notificationLabels[item.type] ?? 'Order update') }}</strong>
          <span>{{ t('Order reference') }} · {{ item.orderReference }}</span>
          <time :datetime="item.createdAt">{{ formatDateTime(item.createdAt) }}</time>
        </span>
        <span class="sr-only">{{ t('View order') }}</span><span aria-hidden="true">→</span>
      </button>
      <div v-if="page || hasNext" class="orders-pagination">
        <button class="text-button" type="button" :disabled="marking || !page" @click="load(page - 1)">{{ t('Previous') }}</button>
        <span>{{ t('Page {page}', { page: page + 1 }) }}</span>
        <button class="text-button" type="button" :disabled="marking || !hasNext" @click="load(page + 1)">{{ t('Next') }}</button>
      </div>
    </div>
  </div>
  <section v-else class="orders-page inline-state" role="status">
    <h1>{{ t('Notifications unavailable') }}</h1>
    <p>{{ t('This account does not have customer order notifications.') }}</p>
    <RouterLink class="text-button" to="/">{{ t('Storefront') }}</RouterLink>
  </section>
</template>

<style scoped>
.notification-row { width: 100%; padding: 1.25rem .5rem; display: flex; align-items: center; justify-content: space-between; gap: 1rem; text-align: left; border: 0; border-bottom: 1px solid var(--line); background: transparent; }
.notification-row:hover, .notification-row:focus-visible { background: var(--white); }
.notification-row > span:first-child { display: grid; gap: .45rem; overflow-wrap: anywhere; }
.notification-row .eyebrow { color: var(--accent-surface); }
.notification-row time { font-size: .875rem; }
</style>
