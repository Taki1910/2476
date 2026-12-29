import { describe, expect, it } from 'vitest'
import loginSource from './views/LoginView.vue?raw'
import notificationsSource from './views/NotificationsView.vue?raw'
import ordersSource from './views/OrdersView.vue?raw'
import presentationsSource from './views/ProductPresentationsView.vue?raw'
import storefrontSource from './views/StorefrontManagementView.vue?raw'
import productsSource from './views/ProductsView.vue?raw'
import productDetailSource from './views/ProductManagementDetailView.vue?raw'
import peopleSource from './views/PeopleAccessView.vue?raw'
import transfersSource from './views/InventoryTransfersView.vue?raw'
import refundsSource from './views/RefundOperationsView.vue?raw'
import pickupQueueSource from './views/PickupQueueView.vue?raw'
import pickupDetailSource from './views/PickupDetailView.vue?raw'
import shippingSource from './views/ShippingRulesView.vue?raw'
import promotionsSource from './views/PromotionsView.vue?raw'
import posSource from './views/PosView.vue?raw'
import reportsSource from './views/ReportsView.vue?raw'

describe('operations and customer UI/UX hardening', () => {
  it('guards unsaved drafts on in-app route leave without window.confirm', () => {
    for (const source of [presentationsSource, storefrontSource]) {
      expect(source).toContain('onBeforeRouteLeave')
      expect(source).toContain('<dialog')
      expect(source).not.toMatch(/window\.confirm|[^\w.]confirm\(/)
    }
    expect(presentationsSource).toContain("kind: 'switch-product'")
    expect(presentationsSource).toContain('Create draft to edit')
    expect(storefrontSource).toContain('restoreRemovedSection')
    expect(storefrontSource).toContain('restoreIgnoredCandidates')
    expect(storefrontSource).toContain('formatDateTime(management.published.publishedAt)')
  })

  it('never blocks opening an order when markRead fails and keeps OrdersView stable', () => {
    const openOrderBlock = notificationsSource.match(/async function openOrder[\s\S]*?router\.push/)?.[0] ?? ''
    expect(openOrderBlock).not.toMatch(/catch\s*\{[\s\S]*?return[\s\S]*?\}/)
    expect(notificationsSource).toContain('This account does not have customer order notifications.')
    expect(ordersSource).toContain('loading && !orders.length')
    expect(ordersSource).toContain("t('Page {page}'")
    expect(loginSource).toContain("Hide password")
    expect(loginSource).toContain("Show password")
  })

  it('separates ProductsView create errors and adds confirmations/focus feedback on management views', () => {
    expect(productsSource).toContain('createError')
    expect(productDetailSource).toContain('priceDialog')
    expect(productDetailSource).toContain('publishDialog')
    expect(productDetailSource).toContain('announceFeedback')
    expect(peopleSource).toContain('aria-selected')
    expect(peopleSource).toContain('detailHeading')
    expect(peopleSource).toContain('confirmDialog')
    expect(peopleSource).toContain('role="region" tabindex="0"')
    expect(transfersSource).toContain('stockQuery')
    expect(transfersSource).toContain('transfer-line-list')
    expect(transfersSource).toContain('confirmTransferAction')
  })

  it('hardens refunds, fulfillment, shipping rules, promotions, POS, and reports', () => {
    expect(refundsSource).toContain('dialogError')
    expect(refundsSource).toContain('aria-describedby="refund-execution-description"')
    expect(pickupQueueSource).toContain('filterCount(item.value)')
    expect(pickupQueueSource).toContain("t('Refresh')")
    expect(pickupDetailSource).toContain("error.value = t('Open a cashier shift at this location to collect cash.')")
    expect(shippingSource).toContain('locationLabel')
    expect(shippingSource).toContain('errorCopy(reason)')
    expect(shippingSource).toContain('formatDateTime(')
    expect(shippingSource).toContain("name==='publish'||name==='retire'||name==='invalidate'")
    expect(promotionsSource).toContain('errorCopy(')
    expect(promotionsSource).not.toContain('<main ')
    expect(promotionsSource).toContain('aria-current=')
    expect(posSource).toContain('cashInput.value?.focus()')
    expect(posSource).toContain('role="listbox"')
    expect(posSource).toContain('aria-activedescendant')
    expect(posSource).toContain("t('Add 50,000 VND')")
    expect(posSource).toContain("t('Clear selection')")
    expect(posSource).toContain('orderCode(receipt.orderId)')
    expect(reportsSource).toContain("t('SKUs with sales')")
    expect(reportsSource).toContain('inclusiveEndDate')
    expect(reportsSource).toContain('exportCsv')
    expect(reportsSource).toContain('orderCode(entry.orderId)')
  })
})
