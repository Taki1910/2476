import { computed, ref, watch } from 'vue'
import type { RouteLocationNormalizedLoaded } from 'vue-router'
import { csrf, request } from './api'
import { session } from './session'

export const notificationLabels = {
  ORDER_CONFIRMED: 'Order received by the store',
  PAYMENT_RECEIVED: 'Payment received',
  READY_FOR_PICKUP: 'Ready for pickup',
  OUT_FOR_DELIVERY: 'Out for delivery',
  DELIVERED: 'Delivered',
  PICKED_UP: 'Picked up',
  ORDER_CANCELLED: 'Order cancelled',
  RETURN_REQUESTED: 'Return or exchange requested',
  RETURN_APPROVED: 'Request approved',
  RETURN_REJECTED: 'Request rejected',
  RETURN_CANCELLED: 'Request cancelled',
  RETURN_RECEIVED: 'Store received your item',
  RETURN_INSPECTED: 'Item inspected',
  EXCHANGE_ISSUED: 'Replacement issued',
  EXCHANGE_EXPIRED: 'Exchange expired',
  REFUND_COMPLETED: 'Refund completed',
}

export type OrderNotification = {
  id: string
  orderId: string
  orderReference: string
  type: keyof typeof notificationLabels
  createdAt: string
  readAt: string | null
}
type Count = { unreadCount: number }
type NotificationPage = Count & { items: OrderNotification[]; page: number; size: number; hasNext: boolean }

export const unreadCount = ref(0)
export const canViewNotifications = computed(() => session.account?.permissions.includes('ORDER_PLACE') ?? false)

export function watchNotificationCount(route: Pick<RouteLocationNormalizedLoaded, 'path' | 'fullPath'>) {
  return watch([() => session.generation, () => session.account?.accountId, canViewNotifications, () => route.fullPath],
    async ([generation, account, allowed], previous, onCleanup) => {
      if (!allowed || generation !== previous[0] || account !== previous[1]) unreadCount.value = 0
      // The inbox response already includes the current total.
      if (!allowed || route.path === '/notifications') return
      const controller = new AbortController()
      const { signal } = controller
      onCleanup(() => controller.abort())
      try {
        const result = await request<Count>('/notifications/unread-count', { signal })
        if (!signal.aborted) unreadCount.value = result.unreadCount
      } catch {
        if (!signal.aborted) unreadCount.value = 0
      }
    }, { immediate: true })
}

export function notifications(page: number, signal: AbortSignal) {
  return request<NotificationPage>(`/notifications?page=${page}&size=20`, { signal })
}

export async function markRead(id: string, signal: AbortSignal) {
  const { headerName, token } = await csrf(signal)
  signal.throwIfAborted()
  return request<Count>(`/notifications/${encodeURIComponent(id)}/read`, {
    method: 'POST', signal, headers: { [headerName]: token },
  })
}
