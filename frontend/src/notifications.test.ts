import { createSSRApp, nextTick, reactive } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setLocale } from './i18n'
import { markRead, notificationLabels, notifications, unreadCount, watchNotificationCount } from './notifications'
import { session } from './session'
import NotificationsView from './views/NotificationsView.vue'

afterEach(() => {
  session.account = undefined
  session.generation = 0
  unreadCount.value = 0
  setLocale('en')
  vi.unstubAllGlobals()
})

describe('notifications', () => {
  it('fetches unread count for ORDER_PLACE customers and clears it on account change', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ unreadCount: 3 }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    }))
    vi.stubGlobal('fetch', fetchMock)

    const route = reactive({ path: '/', fullPath: '/' })
    session.account = { accountId: 'cust-1', login: 'a@example.test', roles: [], permissions: ['ORDER_PLACE'] }
    const stop = watchNotificationCount(route)
    await new Promise(resolve => setTimeout(resolve, 0))
    await nextTick()

    expect(fetchMock).toHaveBeenCalledWith('/api/v1/notifications/unread-count', expect.any(Object))
    expect(unreadCount.value).toBe(3)

    session.generation++
    session.account = undefined
    await nextTick()
    expect(unreadCount.value).toBe(0)
    stop()
  })

  it('calls the notifications list and CSRF-protected mark-read endpoints', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ items: [], page: 0, size: 20, hasNext: false, unreadCount: 0 }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-XSRF-TOKEN', token: 'tok-1' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ unreadCount: 0 }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }))
    vi.stubGlobal('fetch', fetchMock)

    const controller = new AbortController()
    await notifications(0, controller.signal)
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/notifications?page=0&size=20', expect.any(Object))

    await markRead('n/1', controller.signal)
    expect(fetchMock).toHaveBeenLastCalledWith('/api/v1/notifications/n%2F1/read', expect.objectContaining({
      method: 'POST',
      headers: expect.objectContaining({ 'X-XSRF-TOKEN': 'tok-1' }),
    }))
  })

  it('renders localized notification view shell and covers all 16 event types', async () => {
    session.account = { accountId: 'cust-1', login: 'a@example.test', roles: [], permissions: ['ORDER_PLACE'] }
    setLocale('vi-VN')
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/notifications', component: NotificationsView },
        { path: '/orders', component: { template: '<p>Orders</p>' } },
      ],
    })
    await router.push('/notifications')
    await router.isReady()

    const html = await renderToString(createSSRApp(NotificationsView).use(router))
    expect(html).toContain('Thông báo')
    expect(Object.keys(notificationLabels)).toHaveLength(16)
  })

  it('renders an explicit unavailable state for accounts without customer notification permission', async () => {
    session.account = { accountId: 'staff-1', login: 'staff@example.test', roles: ['CASHIER'], permissions: ['POS_SELL'] }
    setLocale('en')
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/notifications', component: NotificationsView },
        { path: '/', component: { template: '<p>Home</p>' } },
      ],
    })
    await router.push('/notifications')
    await router.isReady()

    const html = await renderToString(createSSRApp(NotificationsView).use(router))
    expect(html).toContain('Notifications unavailable')
    expect(html).toContain('This account does not have customer order notifications.')
  })
})
