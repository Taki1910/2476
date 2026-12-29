import { operationsApi } from './operations-api'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, type Component } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api, type Order, type PickupTask, type PaymentAttempt } from './api'
import { session } from './session'
import { commerceCount, setLocale, t } from './i18n'
import CommerceItems from './components/CommerceItems.vue'
import OrdersView from './views/OrdersView.vue'
import OrderStatusView from './views/OrderStatusView.vue'
import PaymentResultView from './views/PaymentResultView.vue'
import PickupQueueView from './views/PickupQueueView.vue'
import PickupDetailView from './views/PickupDetailView.vue'
import PeopleAccessView from './views/PeopleAccessView.vue'
import pickupDetailSource from './views/PickupDetailView.vue?raw'
import orderStatusSource from './views/OrderStatusView.vue?raw'

// Run the views' normal initial loads during SSR for component-level checks.
// These are unit fixtures, not browser or transaction acceptance evidence.
vi.mock('vue', async importOriginal => {
  const vue = await importOriginal<typeof import('vue')>()
  return { ...vue, onMounted: vue.onServerPrefetch }
})

const order: Order = {
  id: 'aaaaaaaa-0000-0000-0000-000000000010', orderReference: 'SC-AAAAAAAA',
  itemCount: 3, quantity: 4,merchandiseAmount:3390000,merchandiseDiscountAmount:0,shippingDiscountAmount:0,adjustments:[], totalAmount: 3390000, currency: 'VND', status: 'PAID',
  reservationId: null, reservationExpiresAt: null, priceQuoteId: null, priceVersionId: null,
  ownerAccountId: 'owner', responsibleBranchId: 'branch', createdAt: '2026-08-31T10:00:00Z',
  variantId: null, sku: null, size: null, locationId: 'location', locationCode: 'FLOOR', locationName: 'Demo Sales Floor',
  unitPriceAmount: null, pickupStatus: 'PAID_WAITING_PREPARATION', fulfillmentType: 'PICKUP',
  deliveryFeeAmount: 0, cancellationEligible: true,
  items: [
    { id: '1', reservationId: 'r1', priceVersionId: 'p1', variantId: 'v1', sku: 'COURT-39', size: '39', color: 'White', locationId: 'location', quantity: 1, unitPriceAmount: 1490000, totalAmount: 1490000 },
    { id: '2', reservationId: 'r2', priceVersionId: 'p2', variantId: 'v2', sku: 'RUNNER-42', size: '42', color: 'Black', locationId: 'location', quantity: 2, unitPriceAmount: 900000, totalAmount: 1800000 },
    { id: '3', reservationId: 'r3', priceVersionId: 'p3', variantId: 'v3', sku: 'TRAIL-40', size: '40', color: 'Beige', locationId: 'location', quantity: 1, unitPriceAmount: 100000, totalAmount: 100000 },
  ],
}
const task: PickupTask = {
  orderId: order.id, branchId: 'branch', branchCode: 'BRANCH', branchName: 'Demo Branch A',
  locationId: 'location', locationCode: 'FLOOR', locationName: 'Demo Sales Floor',
  sku: null, size: null, itemCount: 3, quantity: 4, items: order.items,
  orderStatus: 'PAID', fulfillmentType: 'PICKUP', fulfillmentStatus: 'PREPARED',
  fulfillmentId: 'pickup', deliveryFeeAmount: 0,
}

beforeEach(() => {
  vi.stubGlobal('localStorage', { getItem: vi.fn(), setItem: vi.fn(), removeItem: vi.fn() })
  vi.stubGlobal('window', { setTimeout: vi.fn(), setInterval: vi.fn(), clearTimeout: vi.fn(), clearInterval: vi.fn() })
  vi.spyOn(api, 'orders').mockResolvedValue({ items: [order], page: 0, size: 20, hasNext: false })
  vi.spyOn(api, 'order').mockResolvedValue(order)
  vi.spyOn(operationsApi, 'pickupQueue').mockResolvedValue([task])
  vi.spyOn(operationsApi, 'pickupTask').mockResolvedValue(task)
  vi.spyOn(api, 'paymentAttempt').mockResolvedValue({ id: 'attempt', orderId: order.id, status: 'SUCCEEDED', amount: order.totalAmount, expiresAt: '2026-08-31T10:15:00Z' } as PaymentAttempt)
  session.account = { accountId: 'manager', login: 'manager.demo', roles: ['OPERATIONS'], permissions: ['STAFF_MANAGE_SCOPED', 'POS_SELL', 'FULFILL_ORDER'] }
  vi.spyOn(operationsApi, 'staffAccess').mockResolvedValue([{ accountId: 'staff', login: 'staff.demo', status: 'ENABLED', baseRole: 'OPERATIONS', inheritedPermissions: ['FULFILL_ORDER'], directCapabilities: ['POS_SELL'], assignments: [{ branchId: 'branch', branchCode: 'DEMO', branchName: 'Demo Branch A', locationId: 'location', locationCode: 'DEMO-FLOOR', locationName: 'Demo Sales Floor' }] }])
  vi.spyOn(operationsApi, 'staffLocations').mockResolvedValue([{ branchId: 'branch', branchCode: 'DEMO', branchName: 'Demo Branch A', locationId: 'location', locationCode: 'DEMO-FLOOR', locationName: 'Demo Sales Floor' }])
  vi.spyOn(operationsApi, 'staffCapabilities').mockResolvedValue([{ code: 'POS_SELL' }, { code: 'FULFILL_ORDER' }])
})
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

async function render(view: Component, path: string) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:pathMatch(.*)*', component: view }] })
  await router.push(path)
  return renderToString(createSSRApp(view).use(router))
}

describe.each(['en', 'vi-VN'] as const)('multi-item component rendering in %s', language => {
  beforeEach(() => setLocale(language))
  it('renders every line with snapshot quantities, color, unit price and subtotal', async () => {
    const html = await renderToString(createSSRApp(CommerceItems, { items: order.items }))
    for (const item of order.items) {
      expect(html).toContain(item.sku)
      expect(html).toContain(t(item.color!))
      expect(html).toContain(`${t('Quantity')} ${item.quantity}`)
    }
    expect(html).toContain(t('Subtotal'))
    expect(html).toContain(language === 'en' ? '1,800,000' : '1.800.000')
  })
  it('keeps history compact, with complete counts and the human order reference', async () => {
    const html = await render(OrdersView, '/orders')
    expect(html).toContain(order.orderReference)
    expect(html).toContain(commerceCount(3, 4))
    expect(html).not.toContain('commerce-item-price')
    expect(html).toContain(`/orders/${order.id}`)
  })
  it('renders every order detail line, not nullable legacy first-item fields', async () => {
    const html = await render(OrderStatusView, `/orders/${order.id}`)
    for (const item of order.items) expect(html).toContain(item.sku)
    expect(html).toContain(order.orderReference)
    expect(html).toContain(t('Cancel order {reference}?', { reference: order.orderReference }))
    expect(html).not.toContain('null')
  })
  it('retains the stored price breakdown on delivery detail and payment result', async () => {
    const delivery: Order = { ...order, fulfillmentType: 'DELIVERY', merchandiseAmount: 1490000,
      merchandiseDiscountAmount: 149000, deliveryFeeAmount: 80000, shippingDiscountAmount: 10000,
      totalAmount: 1411000, adjustments: [{ name: 'Court Weekend', layer: 'ORDER_AUTOMATIC', amount: 149000 }] }
    vi.mocked(api.order).mockResolvedValue(delivery)
    vi.mocked(api.paymentAttempt).mockResolvedValue({ id: 'attempt', orderId: order.id, status: 'SUCCEEDED', amount: delivery.totalAmount,
      expiresAt: '2026-08-31T10:15:00Z' } as PaymentAttempt)
    for (const [view, path] of [[OrderStatusView, `/orders/${order.id}`], [PaymentResultView, '/payment/result?attemptId=attempt']] as const) {
      const html = await render(view, path)
      for (const label of ['Order price breakdown', 'Merchandise discount', 'Delivery fee', 'Shipping discount', 'Order total', 'Automatic offer']) {
        expect(html).toContain(t(label))
      }
      expect(html).toContain(language === 'en' ? '1,411,000' : '1.411.000')
    }
  })
  it('provides payment recovery from a pending order after navigation or refresh', async () => {
    vi.mocked(api.order).mockResolvedValue({ ...order, status: 'PENDING_PAYMENT', pickupStatus: 'PENDING_PAYMENT', cancellationEligible: false })
    const html = await render(OrderStatusView, `/orders/${order.id}`)
    expect(html).toContain(t('Pay with VNPAY'))
    expect(html).toContain(t('Your items are held only until the payment deadline.'))
  })
  it.each(['COD', 'PAY_AT_PICKUP'] as const)('shows cash instructions without a VNPAY action for %s', async paymentMethod => {
    vi.mocked(api.order).mockResolvedValue({ ...order, paymentMethod, status: 'PENDING_PAYMENT',
      fulfillmentType: paymentMethod === 'COD' ? 'DELIVERY' : 'PICKUP',
      pickupStatus: 'PENDING_PAYMENT', cancellationEligible: false })
    const html = await render(OrderStatusView, `/orders/${order.id}`)
    expect(html).toContain(t(paymentMethod === 'COD' ? 'Cash on delivery' : 'Pay at pickup'))
    expect(html).not.toContain(t('Pay with VNPAY'))
    expect(html).not.toContain(t('Your items are held only until the payment deadline.'))
    expect(html).toContain(t('Cancel unpaid order'))
  })
  it('shows only recorded journey timestamps, including cancellation, in chronological order', async () => {
    vi.mocked(api.order).mockResolvedValue({ ...order, paidAt: '2026-08-31T10:01:00Z',
      acceptedAt: '2026-08-31T10:02:00Z', fulfillmentCancelledAt: '2026-08-31T10:03:00Z',
      pickupStatus: 'CANCELLED_REVERSAL_REVIEW', financialVoidStatus: 'REVIEW_REQUIRED' })
    const html = await render(OrderStatusView, `/orders/${order.id}`)
    const timeline = html.match(/<ol class="order-journey"[^>]*>([\s\S]*?)<\/ol>/)?.[1]
    expect(timeline).toBeDefined()
    const stamps = [...timeline!.matchAll(/datetime="([^"]+)"/g)].map(match => match[1])
    expect(stamps).toEqual([order.createdAt, '2026-08-31T10:01:00Z', '2026-08-31T10:02:00Z', '2026-08-31T10:03:00Z'])
    expect(timeline).not.toContain(t('Delivered'))
    expect(html).toContain(t('The order remains cancelled while the store confirms the VNPAY refund result.'))
    expect(html).not.toContain(t('Retry VNPAY refund'))
  })
  it('uses delivery-specific copy while a paid delivery waits for preparation', async () => {
    vi.mocked(api.order).mockResolvedValue({ ...order, fulfillmentType: 'DELIVERY' })
    const html = await render(OrderStatusView, `/orders/${order.id}`)
    expect(html).toContain(t('The store has your paid items reserved and will prepare them for delivery.'))
    expect(html).not.toContain(t('The store has your paid items reserved and will prepare them for pickup.'))
  })
  it('shows every line after verified payment', async () => {
    const html = await render(PaymentResultView, '/payment/result?attemptId=attempt')
    expect(html).toContain(t('Payment confirmed.'))
    expect(html).toContain(commerceCount(order.itemCount, order.quantity))
    expect(html).not.toContain(t('Variants'))
    for (const item of order.items) expect(html).toContain(item.sku)
  })
  it.each(['PAID', 'CANCELLED'] as const)('does not offer another payment from an old failed attempt when the order is %s', async status => {
    vi.mocked(api.order).mockResolvedValue({ ...order, status })
    vi.mocked(api.paymentAttempt).mockResolvedValue({ id: 'old-attempt', orderId: order.id, status: 'FAILED', amount: order.totalAmount, expiresAt: '2026-08-31T10:15:00Z' } as PaymentAttempt)
    const html = await render(PaymentResultView, '/payment/result?attemptId=old-attempt')
    expect(html).toContain(t(status === 'PAID' ? 'Payment confirmed.' : 'The reservation has ended.'))
    expect(html).not.toContain(t('Try VNPAY again'))
  })
  it('removes cancellation after COD dispatch', async () => {
    vi.mocked(api.order).mockResolvedValue({ ...order, status: 'PENDING_PAYMENT', paymentMethod: 'COD',
      fulfillmentType: 'DELIVERY', pickupStatus: 'OUT_FOR_DELIVERY', fulfillmentStatus: 'OUT_FOR_DELIVERY' })
    const html = await render(OrderStatusView, '/orders/' + order.id)
    expect(html).not.toContain(t('Cancel unpaid order'))
    expect(html).not.toContain(t('Cancel before dispatch'))
  })
  it('separates COD refusal from cashier collection at a matching register', async () => {
    vi.mocked(operationsApi.pickupTask).mockResolvedValue({ ...task, paymentMethod: 'COD', totalAmount: 200000,
      orderStatus: 'PENDING_PAYMENT', fulfillmentType: 'DELIVERY', fulfillmentStatus: 'OUT_FOR_DELIVERY' })
    const path = '/operations/fulfillments/' + order.id
    session.account!.permissions = ['FULFILL_ORDER']
    const operations = await render(PickupDetailView, path)
    expect(operations).toContain(t('Record refused delivery'))
    expect(operations).not.toContain(t('Collect cash'))
    expect(operations).not.toContain(t('Mark delivered'))
    session.account!.permissions = ['POS_SELL']
    vi.spyOn(operationsApi, 'currentPosShift').mockResolvedValueOnce(undefined).mockResolvedValue({
      id: 'shift', status: 'OPEN', register: { id: 'r', code: 'R', branchId: task.branchId,
        locationId: task.locationId, locationCode: task.locationCode, locationName: task.locationName },
      openedAt: order.createdAt, expectedCash: 0, currency: 'VND' })
    expect(await render(PickupDetailView, path)).toContain(t('Open a cashier shift at this location to collect cash.'))
    const cashier = await render(PickupDetailView, path)
    expect(cashier).toContain(t('Collect cash'))
    expect(cashier).not.toContain(t('Record refused delivery'))
  })
  it('keeps one pickup task for the order and lists all its lines', async () => {
    const queue = await render(PickupQueueView, '/operations/fulfillments')
    expect(queue.match(/class="pickup-row"/g)).toHaveLength(1)
    const detail = await render(PickupDetailView, `/operations/fulfillments/${order.id}`)
    for (const item of order.items) { expect(queue).toContain(item.sku); expect(detail).toContain(item.sku) }
    expect(detail).toContain(t('Hand over the whole order?'))
  })
  it('separates legacy recovery records from normal fulfillment totals', async () => {
    vi.mocked(operationsApi.pickupQueue).mockResolvedValue([task, { ...task, orderId: 'legacy-order', fulfillmentId: undefined, fulfillmentStatus: 'NOT_CREATED' }])
    const html = await render(PickupQueueView, '/operations/fulfillments')
    expect(html).toContain(t('Missing fulfillment records'))
    expect(html).toContain(t('{shown} shown · {total} normal tasks', { shown: 1, total: 1 }))
  })
  it('renders scoped People & Access with inherited and direct authority separated', async () => {
    const html = await render(PeopleAccessView, '/operations/people')
    expect(html).toContain('staff.demo')
    expect(html).toContain(t('Base role'))
    expect(html).toContain(t('POS_SELL'))
  })
})

describe('terminal command retry identity', () => {
  it('routes every fulfillment terminal action through one retained command key', () => {
    expect(pickupDetailSource).toContain("submitRetryableCommand(terminalCommand, JSON.stringify([action, task.value.fulfillmentId])")
    expect(pickupDetailSource.match(/await operationsApi\.handoverPickup/g)).toHaveLength(1)
    expect(pickupDetailSource.match(/await operationsApi\.dispatchFulfillment/g)).toHaveLength(1)
    expect(pickupDetailSource.match(/await operationsApi\.deliverFulfillment/g)).toHaveLength(1)
    expect(pickupDetailSource).not.toContain('crypto.randomUUID()')
  })

  it('keeps cancellation and void retry identities separate and explicit', () => {
    expect(orderStatusSource).toContain("JSON.stringify(['CANCEL', requestedId])")
    expect(orderStatusSource).toContain("JSON.stringify(['RETRY_VOID', requestedId])")
    expect(orderStatusSource.match(/api\.cancelConfirmed/g)).toHaveLength(1)
    expect(orderStatusSource.match(/api\.retryVoid/g)).toHaveLength(1)
    expect(orderStatusSource).not.toContain('crypto.randomUUID()')
  })
})
