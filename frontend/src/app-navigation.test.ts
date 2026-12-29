import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, expect, it } from 'vitest'
import App from './App.vue'
import { setLocale } from './i18n'
import { session } from './session'

afterEach(() => { session.account = undefined; setLocale('en') })

it('makes permitted staff destinations discoverable in one named operations menu', async () => {
  session.account = { accountId: 'staff', login: 'staff', roles: [], permissions: ['POS_SELL', 'INVENTORY_TRANSFER'] }
  setLocale('en')
  const router = createRouter({ history: createMemoryHistory(), routes: ['/', '/promotions', '/cart', '/operations/fulfillments', '/operations/pos', '/operations/inventory/transfers']
    .map(path => ({ path, component: { template: '<p>Work</p>' } })) })
  await router.push('/operations/pos')
  await router.isReady()

  const html = await renderToString(createSSRApp(App).use(router))

  expect(html).toMatch(/<details[^>]*class="[^"]*operations-menu[^"]*"[^>]*>\s*<summary>Operations<\/summary>\s*<nav aria-label="Operations">/)
  expect(html).toContain('href="/operations/pos"')
  expect(html).toContain('href="/operations/inventory/transfers"')
  expect(html).not.toContain('href="/operations/reports"')
})

it.each(['ORDER_CANCEL', 'PAYMENT_RECONCILE'])('shows refund operations without fulfillment for %s', async permission => {
  session.account = { accountId: 'finance', login: 'finance', roles: [], permissions: [permission] }
  setLocale('en')
  const router = createRouter({ history: createMemoryHistory(), routes: ['/', '/promotions', '/cart', '/operations/refunds']
    .map(path => ({ path, component: { template: '<p>Work</p>' } })) })
  await router.push('/operations/refunds')
  await router.isReady()
  const html = await renderToString(createSSRApp(App).use(router))
  expect(html).toContain('href="/operations/refunds"')
  expect(html).not.toContain('href="/operations/fulfillments"')
})
