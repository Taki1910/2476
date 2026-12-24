import { operationsApi } from './operations-api'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { compile, createRenderer, nextTick, ssrContextKey, type App, type Component, type ComponentOptions } from 'vue'
import { parse } from 'vue/compiler-sfc'
import { createMemoryHistory, createRouter } from 'vue-router'
import CartView from './views/CartView.vue'
import OrderStatusView from './views/OrderStatusView.vue'
import PaymentResultView from './views/PaymentResultView.vue'
import paymentResultSource from './views/PaymentResultView.vue?raw'
import VouchersView from './views/VouchersView.vue'
import vouchersSource from './views/VouchersView.vue?raw'
import orderStatusSource from './views/OrderStatusView.vue?raw'
import AppShell from './App.vue'
import appShellSource from './App.vue?raw'
import cartSource from './views/CartView.vue?raw'
import CommerceItems from './components/CommerceItems.vue'
import itemsSource from './components/CommerceItems.vue?raw'
import DemoPickupDetails from './components/DemoPickupDetails.vue'
import demoPickupSource from './components/DemoPickupDetails.vue?raw'
import OrderPriceBreakdown from './components/OrderPriceBreakdown.vue'
import ReturnRequestsPanel from './components/ReturnRequestsPanel.vue'
import returnsPanelSource from './components/ReturnRequestsPanel.vue?raw'
import { returnApi, type ReturnPage } from './return-api'
import orderPricesSource from './components/OrderPriceBreakdown.vue?raw'
import ProductView from './views/ProductView.vue'
import productSource from './views/ProductView.vue?raw'
import CatalogView from './views/CatalogView.vue'
import catalogSource from './views/CatalogView.vue?raw'
import RegisterView from './views/RegisterView.vue'
import registerSource from './views/RegisterView.vue?raw'
import PromotionsView from './views/PromotionsView.vue'
import promotionsSource from './views/PromotionsView.vue?raw'
import PickupDetailView from './views/PickupDetailView.vue'
import pickupDetailSource from './views/PickupDetailView.vue?raw'
import PosView from './views/PosView.vue'
import posSource from './views/PosView.vue?raw'
import ShippingRulesView from './views/ShippingRulesView.vue'
import shippingRulesSource from './views/ShippingRulesView.vue?raw'
import ReportsView from './views/ReportsView.vue'
import reportsSource from './views/ReportsView.vue?raw'
import InventoryTransfersView from './views/InventoryTransfersView.vue'
import inventoryTransfersSource from './views/InventoryTransfersView.vue?raw'
import FitAssistant from './components/FitAssistant.vue'
import fitAssistantSource from './components/FitAssistant.vue?raw'
import ProductPresentationSummary from './components/ProductPresentationSummary.vue'
import productPresentationSummarySource from './components/ProductPresentationSummary.vue?raw'
import StorefrontIntentLinks from './components/StorefrontIntentLinks.vue'
import storefrontIntentLinksSource from './components/StorefrontIntentLinks.vue?raw'
import { api, ApiError, type CartQuote, type FitAnalysis, type GeoReference, type Order, type ProductDetail, type ProductSummary, type PromotionCampaign, type PromotionRule, type ManagedVoucherClaim, type ReconciliationEntry, type SavedVoucher } from './api'
import { activateCart, addToCart, cart, setCartQuantity } from './cart'
import { readCheckout } from './checkout'
import { formatVnd } from './format'
import { session } from './session'
import { setLocale, t } from './i18n'

// Vue's own renderer is sufficient for interaction tests; no DOM dependency or
// simulated API server. Real browser/SQL acceptance is a separate main-agent pass.
type Node = { tag: string; text: string; props: Record<string, unknown>; children: Node[]; parent: Node | null; focus: () => void; options: Node[]; addEventListener: () => void; getRootNode: () => null; showModal: () => void; close: () => void }
const node = (tag: string, text = ''): Node => ({ tag, text, props: {}, children: [], parent: null, focus: vi.fn(), options: [], addEventListener: vi.fn(), getRootNode: () => null, showModal: vi.fn(), close: vi.fn() })
const renderer = createRenderer<Node, Node>({
  createElement: tag => node(tag), createText: text => node('#text', text), createComment: text => node('#comment', text),
  setText: (target, text) => { target.text = text },
  setElementText: (target, text) => { target.text = text; target.children = [] },
  patchProp: (target, key, _old, value) => { target.props[key] = value },
  parentNode: target => target.parent,
  nextSibling: target => target.parent?.children[target.parent.children.indexOf(target) + 1] ?? null,
  insert: (target, parent, anchor = null) => {
    if (target.parent) target.parent.children.splice(target.parent.children.indexOf(target), 1)
    target.parent = parent
    parent.children.splice(anchor ? parent.children.indexOf(anchor) : parent.children.length, 0, target)
  },
  remove: target => { target.parent?.children.splice(target.parent.children.indexOf(target), 1); target.parent = null },
})
// Vitest's Node transform emits SSR templates. Compile the same templates for
// Vue's in-memory client renderer, preserving their real setup/event functions.
function clientComponent(component: Component, source: string): ComponentOptions {
  const options = component as ComponentOptions
  const setup = options.setup!
  return { ...options, render: compile(parse(source).descriptor.template!.content), setup(props, context) {
    return { ...setup(props, context) as Record<string, unknown> }
  } }
}
const cartComponent = clientComponent(CartView, cartSource)
cartComponent.components = {
  CommerceItems: clientComponent(CommerceItems, itemsSource),
  DemoPickupDetails: clientComponent(DemoPickupDetails, demoPickupSource),
  OrderPriceBreakdown: clientComponent(OrderPriceBreakdown, orderPricesSource),
}
const orderComponent = clientComponent(OrderStatusView, orderStatusSource)
orderComponent.components = { ...cartComponent.components, ReturnRequestsPanel: clientComponent(ReturnRequestsPanel, returnsPanelSource) }
const paymentResultComponent = clientComponent(PaymentResultView, paymentResultSource)
paymentResultComponent.components = cartComponent.components
const shellComponent = clientComponent(AppShell, appShellSource)
shellComponent.components = { ProductComparison: { render: () => null } }
const productComponent = clientComponent(ProductView, productSource)
const productPresentationSummaryComponent = clientComponent(ProductPresentationSummary, productPresentationSummarySource)
productComponent.components = { FitAssistant: clientComponent(FitAssistant, fitAssistantSource), ProductPresentationSummary: productPresentationSummaryComponent }
const catalogComponent = clientComponent(CatalogView, catalogSource)
const registerComponent = clientComponent(RegisterView, registerSource)
const storefrontIntentLinksComponent = clientComponent(StorefrontIntentLinks, storefrontIntentLinksSource)
catalogComponent.components = { StorefrontHomepage: { render: () => null }, StorefrontIntentLinks: storefrontIntentLinksComponent, ProductPresentationSummary: productPresentationSummaryComponent }
const promotionsComponent = clientComponent(PromotionsView, promotionsSource)
const posComponent = clientComponent(PosView, posSource)
const shippingRulesComponent = clientComponent(ShippingRulesView, shippingRulesSource)
const inventoryTransfersComponent = clientComponent(InventoryTransfersView, inventoryTransfersSource)
// The Node-only template compiler needs runtime syntax; erase TS non-null assertions only.
const reportsComponent = clientComponent(ReportsView, reportsSource.replace(/(?<=[\w)])!(?=[.)\]])/g, ''))
function text(target: Node): string { return target.tag === '#comment' ? '' : target.text + target.children.map(text).join('') }
function find(target: Node, predicate: (target: Node) => boolean): Node | undefined {
  if (predicate(target)) return target
  for (const child of target.children) { const result = find(child, predicate); if (result) return result }
}
function findAll(target: Node, predicate: (target: Node) => boolean): Node[] {
  return [...(predicate(target) ? [target] : []), ...target.children.flatMap(child => findAll(child, predicate))]
}
async function settle() { for (let i = 0; i < 8; i++) { await Promise.resolve(); await nextTick() } }
function deferred<T>() {
  let resolve!: (value: T) => void, reject!: (reason: unknown) => void
  const promise = new Promise<T>((done, fail) => { resolve = done; reject = fail })
  return { promise, resolve, reject }
}

const A = 'aaaaaaaa-0000-0000-0000-000000000001'
const B = 'bbbbbbbb-0000-0000-0000-000000000002'
const quote: CartQuote = {
  id: 'quote', quotedAt: '2099-01-01T00:00:00Z', expiresAt: '2099-01-01T00:15:00Z', currency: 'VND',
  fulfillmentType: 'PICKUP', merchandiseAmount: 550000, merchandiseDiscountAmount:0,shippingFeeAmount: 0,shippingDiscountAmount:0, totalAmount: 550000,adjustments:[],
  items: [
    { variantId: A, productName: 'Court Classic', sku: 'COURT-39', size: '39', color: 'White', priceVersionId: 'p1', quantity: 1, unitPriceAmount: 150000, totalAmount: 150000 },
    { variantId: B, productName: 'Metro Runner', sku: 'RUN-42', size: '42', color: 'Black', priceVersionId: 'p2', quantity: 2, unitPriceAmount: 200000, totalAmount: 400000 },
  ],
  pickupLocations: [{ id: 'location', code: 'FLOOR', name: 'Sales floor' }],
}
const order = { id: 'one-order', orderReference: 'SC-ORDER', status: 'PENDING_PAYMENT', totalAmount: quote.totalAmount, quantity: 3, items: quote.items } as unknown as Order
const fitProduct = {
  id: 'fit-product', name: 'Court Classic', category: null, collection: null, featured: false, newArrival: false,
  campaignEligible: false, merchandisingRank: 0, heroImage: null, primaryImage: null, fitSupported: true,
  pricing: { state: 'SINGLE' as const, minimumAmount: 1200000, maximumAmount: 1200000, currency: 'VND' as const },
  media: [{ url: '/products/court-classic.png', position: 0, alt: 'Court Classic' }],
  presentation: null, evidence: null, fitSummary: { fitTendency: 'TRUE_TO_SIZE' as const, widthProfile: 'REGULAR' as const },
  fitGuidance: {
    sizeSystem: 'EU' as const, fitTendency: 'TRUE_TO_SIZE' as const, widthProfile: 'REGULAR' as const,
    fitAssistantSupported: true,
    ranges: [
      { size: '40', minimumFootLengthMm: 248, maximumFootLengthMm: 255, minimumFootWidthMm: 90, maximumFootWidthMm: 100 },
      { size: '41', minimumFootLengthMm: 255, maximumFootLengthMm: 262, minimumFootWidthMm: 92, maximumFootWidthMm: 102 },
    ],
  },
  variants: [
    { id: 'ink-40', sku: 'FIT-INK-40', size: '40', color: 'Ink', availability: 'UNAVAILABLE' as const, amount: 1200000 },
    { id: 'chalk-41', sku: 'FIT-CHALK-41', size: '41', color: 'Chalk', availability: 'AVAILABLE' as const, amount: 1200000 },
    { id: 'chalk-40', sku: 'FIT-CHALK-40', size: '40', color: 'Chalk', availability: 'AVAILABLE' as const, amount: 1200000 },
  ],
  options: [
    { color: 'Chalk', sizes: [
      { size: '40', variantId: 'chalk-40', sku: 'FIT-CHALK-40', availability: 'AVAILABLE' as const, amount: 1200000, availableAlternativeColors: [] },
      { size: '41', variantId: 'chalk-41', sku: 'FIT-CHALK-41', availability: 'AVAILABLE' as const, amount: 1200000, availableAlternativeColors: [] },
    ] },
    { color: 'Ink', sizes: [
      { size: '40', variantId: 'ink-40', sku: 'FIT-INK-40', availability: 'UNAVAILABLE' as const, amount: 1200000, availableAlternativeColors: ['Chalk'] },
      { size: '41', variantId: null, sku: null, availability: 'UNAVAILABLE' as const, amount: null, availableAlternativeColors: ['Chalk'] },
    ] },
  ],
} satisfies ProductDetail
const twoMedia = [
  { url: '/products/court-primary.png', position: 0, alt: 'Court Classic' },
  { url: '/products/court-hero.png', position: 1, alt: 'Court Classic' },
]
const fitGuidance = fitProduct.fitGuidance
const fitSuccess: FitAnalysis = {
  status: 'SUCCESS', footLengthMm: 250.6, footWidthMm: 97.8, recommendedSize: '40', alternativeSize: '41',
  analysisConfidence: 'HIGH', explanation: 'FIT_TENDENCY_TRUE', recommendedAvailable: true,
  selectedColorAvailable: false, availableColors: ['Chalk'],
}
let root: Node
let app: App<Node>
let saved: Map<string, string>
async function mount(component: Component = cartComponent, path = '/cart') {
  if (component === cartComponent && cart.owner && !saved.has(`shoe-commerce:cart:v2:${cart.owner}`)) {
    saved.set(`shoe-commerce:cart:v2:${cart.owner}`, JSON.stringify({ owner: cart.owner, items: cart.items }))
  }
  root = node('root')
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/orders/:id', component: orderComponent },
    { path: '/operations/refunds', name: 'refund-operations', component: { render: () => null } },
    { path: '/products/:id', component: CartView },
    { path: '/:pathMatch(.*)*', component: CartView },
  ] })
  await router.push(path)
  app = renderer.createApp(component).use(router).provide(ssrContextKey, {})
  app.mount(root)
  await settle()
  return router
}
async function click(label: string) {
  const button = find(root, target => target.tag === 'button' && text(target) === t(label))
  expect(button, label).toBeDefined()
  expect(button!.props.disabled).not.toBe(true)
  ;(button!.props.onClick as () => void)()
  await settle()
}
beforeEach(() => {
  saved = new Map()
  vi.stubGlobal('localStorage', { getItem: (key: string) => saved.get(key) ?? null, setItem: (key: string, value: string) => saved.set(key, value), removeItem: (key: string) => saved.delete(key) })
  const sessionSaved = new Map<string, string>()
  vi.stubGlobal('sessionStorage', { getItem: (key: string) => sessionSaved.get(key) ?? null,
    setItem: (key: string, value: string) => sessionSaved.set(key, value), removeItem: (key: string) => sessionSaved.delete(key) })
  vi.stubGlobal('window', { setInterval: vi.fn(), clearInterval: vi.fn() })
  vi.stubGlobal('Document', class {})
  vi.stubGlobal('ShadowRoot', class {})
  session.account = { accountId: 'owner', login: 'customer', roles: [], permissions: ['ORDER_PLACE'] }
  cart.items = quote.items.map(line => ({ ...line, productId: line.variantId, amount: 150000, currency: 'VND', image: null }))
  cart.storageError = false
  cart.owner = 'owner'
  vi.spyOn(api, 'cartQuote').mockResolvedValue(quote)
  vi.spyOn(api, 'cartCheckout').mockResolvedValue(order)
  vi.spyOn(api, 'savedVouchers').mockResolvedValue({items:[],page:0,size:20,hasNext:false})
  vi.spyOn(returnApi, 'list').mockResolvedValue({ returns: [], items: [], hasMore: false, requestUntil: null })
  setLocale('en')
})
afterEach(() => { app?.unmount(); vi.useRealTimers(); vi.restoreAllMocks(); vi.unstubAllGlobals() })

describe('post-fulfillment return requests', () => {
  it('sends a size exchange for a published replacement from the completed order', async () => {
    vi.spyOn(api, 'order').mockResolvedValue({ ...order, id: 'a', status: 'PAID', pickupStatus: 'PICKED_UP', locationName: 'Test store' })
    vi.mocked(returnApi.list).mockResolvedValue({ returns: [], hasMore: false, requestUntil: '2099-01-05T00:00:00Z', items: [{
      orderItemId: 'shoe-line', sku: 'SHOE-40', size: '40', color: 'Ink', remainingQuantity: 2,
      replacements: [{ variantId: 'replacement-41', size: '41', color: 'Ink' }],
    }] })
    const create = vi.spyOn(returnApi, 'create').mockResolvedValue({ returnId: 'saved-exchange' })
    await mount(orderComponent, '/orders/a')
    const update = async (element: Node | undefined, value: string) => {
      expect(element).toBeDefined()
      ;(element!.props['onUpdate:modelValue'] as (value: string) => void)(value)
      await settle()
    }
    expect(returnApi.list).toHaveBeenCalledWith('a', false, 0)
    const form = find(root, target => target.tag === 'form' && target.props.class === 'return-form')!
    await update(findAll(form, target => target.tag === 'select')[0], 'SIZE_EXCHANGE')
    await update(findAll(form, target => target.tag === 'select')[1], 'shoe-line')
    await update(findAll(form, target => target.tag === 'select')[2], 'replacement-41')
    await update(find(form, target => target.tag === 'textarea'), 'The shoe is too small')
    await (form.props.onSubmit as (event: { preventDefault: () => void }) => Promise<void>)({ preventDefault() {} })
    await settle()
    expect(create).toHaveBeenCalledWith('a', false, expect.any(String), { kind: 'SIZE_EXCHANGE', reason: 'The shoe is too small',
      items: [{ orderItemId: 'shoe-line', quantity: 1, targetVariantId: 'replacement-41' }] })
  })

  it('shows a cancel action only for the owner’s requested return', async () => {
    vi.spyOn(api, 'order').mockResolvedValue({ ...order, id: 'a', status: 'PAID', pickupStatus: 'DELIVERED', locationName: 'Test store' })
    const page: ReturnPage = { items: [], hasMore: false, requestUntil: '2099-01-05T00:00:00Z', returns: [{
      returnId: 'request-a', status: 'REQUESTED', reason: 'Size does not fit', kind: 'REFUND_RETURN', closureReason: null,
      createdAt: '2099-01-01T00:00:00Z', exchangeHeldUntil: null, refundStatus: null, approvedRefundAmount: null, items: [],
    }] }
    page.returns.push({ ...page.returns[0]!, returnId: 'request-b', status: 'APPROVED' })
    vi.mocked(returnApi.list).mockResolvedValue(page)
    const cancel = vi.spyOn(returnApi, 'action').mockImplementation(async () => {
      vi.mocked(returnApi.list).mockResolvedValue({ ...page, returns: page.returns.map(row =>
        row.returnId === 'request-a' ? { ...row, status: 'CANCELLED' } : row) })
      return { status: 'CANCELLED' }
    })
    await mount(orderComponent, '/orders/a')
    expect(findAll(root, target => target.tag === 'button' && text(target) === 'Cancel request')).toHaveLength(1)
    await click('Cancel request')
    const dialog = find(root, target => target.tag === 'dialog' && target.props['aria-labelledby'] === 'return-action-title')!
    const confirm = find(dialog, target => target.tag === 'form')!
    await (confirm.props.onSubmit as (event: { preventDefault: () => void }) => Promise<void>)({ preventDefault() {} })
    await settle()
    expect(cancel).toHaveBeenCalledWith('a', false, 'request-a', 'cancel', expect.any(String), undefined)
    expect(find(root, target => target.tag === 'button' && text(target) === 'Cancel request')).toBeUndefined()
  })
})

describe('guest registration cart handoff', () => {
  const guestLine = { productId: 'shoe', productName: 'Shoe', variantId: A, sku: 'SHOE-A', size: '40', color: 'Black', image: null, amount: 1200000, currency: 'VND' as const }
  const otherLine = { ...guestLine, variantId: B, sku: 'SHOE-B', size: '41' }
  function guestDemand() {
    cart.owner = null; cart.items = []
    addToCart(guestLine); setCartQuantity(A, 2)
    addToCart(otherLine); setCartQuantity(B, 3)
  }
  async function register() {
    await mount(registerComponent, '/register')
    for (const [id, value] of [['register-login', 'new.customer'], ['register-password', 'long-password-123'], ['register-confirmation', 'long-password-123']]) {
      const input = find(root, target => target.props.id === id)!
      ;(input as unknown as { value: string }).value = value
      ;(input.addEventListener as ReturnType<typeof vi.fn>).mock.calls.find(([event]) => event === 'input')?.[1]({ target: input })
    }
    const form = find(root, target => target.tag === 'form')!
    await (form.props.onSubmit as (event: { preventDefault: () => void }) => Promise<void>)({ preventDefault() {} })
    await settle()
  }
  beforeEach(() => {
    vi.stubGlobal('BroadcastChannel', class { postMessage() {} close() {} })
    vi.stubGlobal('Document', class {})
    vi.stubGlobal('ShadowRoot', class {})
    session.account = undefined
    guestDemand()
  })
  it('registers, logs in, merges two guest variants with account demand, and reloads once', async () => {
    saved.set('shoe-commerce:cart:v2:new', JSON.stringify({ owner: 'new', items: [{ ...guestLine, quantity: 9 }] }))
    vi.spyOn(api, 'register').mockResolvedValue({ accountId: 'new', login: 'new.customer' })
    vi.spyOn(api, 'login').mockResolvedValue({ accountId: 'new', login: 'new.customer', roles: [], permissions: ['ORDER_PLACE'] })
    await register()
    expect(api.register).toHaveBeenCalledWith('new.customer', 'long-password-123')
    expect(api.login).toHaveBeenCalledWith('new.customer', 'long-password-123')
    expect(session.account?.accountId).toBe('new')
    expect(cart.owner).toBe('new')
    expect(cart.items.map(({ variantId, quantity }) => ({ variantId, quantity }))).toEqual([{ variantId: A, quantity: 10 }, { variantId: B, quantity: 3 }])
    expect(saved.has('shoe-commerce:cart:v2:guest')).toBe(false)
    cart.items = []; cart.owner = null
    activateCart('new')
    expect(cart.items.map(({ variantId, quantity }) => ({ variantId, quantity }))).toEqual([{ variantId: A, quantity: 10 }, { variantId: B, quantity: 3 }])
  })
  it('preserves guest demand when registration or auto-login fails', async () => {
    vi.spyOn(api, 'register').mockRejectedValueOnce(new Error('registration rejected')).mockResolvedValueOnce({ accountId: 'new', login: 'new.customer' })
    vi.spyOn(api, 'login').mockRejectedValue(new Error('login rejected'))
    await register()
    expect(cart.owner).toBeNull()
    expect(cart.items.map(item => item.quantity)).toEqual([2, 3])
    expect(api.login).not.toHaveBeenCalled()
    app.unmount()
    await register()
    expect(cart.owner).toBeNull()
    expect(cart.items.map(item => item.quantity)).toEqual([2, 3])
    expect(saved.has('shoe-commerce:cart:v2:guest')).toBe(true)
  })
})

describe('order refresh privacy and recovery', () => {
  const privateOrder = { ...order, id: 'a', orderReference: 'PRIVATE-A', receiverName: 'Private receiver',
    locationName: 'Test floor', locationCode: 'FLOOR', itemCount: 2, currency: 'VND', deliveryFeeAmount: 0,
    receiverPhone: '0900000000', deliveryAddress: 'Private address', fulfillmentType: 'DELIVERY',
    pickupStatus: 'PENDING_PAYMENT', cancellationEligible: true, createdAt: '2026-10-01T00:00:00Z' } as Order

  it.each([401, 403, 404])('removes private details and actions after refresh returns %s', async status => {
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder).mockRejectedValueOnce(new ApiError(status, 'DENIED', ''))
    await mount(orderComponent, '/orders/a')
    expect(text(root)).toContain('Private address')
    await click('Refresh status')
    expect(text(root)).not.toContain('Private address')
    expect(text(root)).not.toContain('Private receiver')
    expect(text(root)).not.toContain('PRIVATE-A')
    expect(find(root, target => target.tag === 'dialog')).toBeUndefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Pay with VNPAY'))).toBeUndefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Cancel before dispatch'))).toBeUndefined()
    expect(find(root, target => target.props.role === 'alert')).toBeDefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Try again'))).toBeDefined()
  })

  it('allows an explicit retry after a temporary network failure without stale actions', async () => {
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder)
      .mockRejectedValueOnce(new TypeError('Failed to fetch')).mockResolvedValueOnce(privateOrder)
    await mount(orderComponent, '/orders/a')
    await click('Refresh status')
    expect(text(root)).toContain(t('The service is temporarily unavailable. Please retry.'))
    expect(text(root)).not.toContain('Private address')
    await click('Try again')
    expect(text(root)).toContain('Private address')
    expect(find(root, target => target.props.role === 'alert')).toBeUndefined()
  })

  it('clears the old order on a fast ID change and ignores its late refresh', async () => {
    const old = deferred<Order>(), latest = deferred<Order>()
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder).mockReturnValueOnce(old.promise).mockReturnValueOnce(latest.promise)
    const router = await mount(orderComponent, '/orders/a')
    await click('Refresh status')
    await router.push('/orders/b'); await settle()
    expect(text(root)).not.toContain('Private address')
    latest.resolve({ ...privateOrder, id: 'b', orderReference: 'CURRENT-B', deliveryAddress: 'Current address' }); await settle()
    old.resolve(privateOrder); await settle()
    expect(text(root)).toContain('CURRENT-B')
    expect(text(root)).not.toContain('PRIVATE-A')
    expect(text(root)).not.toContain('Private address')
  })

  it.each(['pending', 'failed'] as const)('retries B after A is %s without restoring A', async state => {
    const old = deferred<Order>(), retry = deferred<Order>()
    const currentOrder = { ...privateOrder, id: 'b', orderReference: 'CURRENT-B',
      receiverName: 'Receiver B', receiverPhone: '0800000000', deliveryAddress: 'Address B' }
    const reads = vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder)
      .mockReturnValueOnce(old.promise).mockRejectedValueOnce(new TypeError('B unavailable'))
      .mockReturnValueOnce(retry.promise)
    const router = await mount(orderComponent, '/orders/a')
    await click('Refresh status')
    if (state === 'failed') { old.reject(new TypeError('A unavailable')); await settle() }
    await router.push('/orders/b'); await settle()
    expect(find(root, n => n.props.role === 'alert')).toBeDefined()
    await click('Try again')
    expect(reads.mock.calls.map(args => args[0])).toEqual(['a', 'a', 'b', 'b'])
    expect(text(find(root, n => n.props.role === 'status')!)).toBe(t('Loading authoritative order status…'))
    expect(text(root)).not.toContain('PRIVATE-A')
    retry.resolve(currentOrder); await settle()
    if (state === 'pending') { old.resolve(privateOrder); await settle() }
    expect(text(root)).toContain('CURRENT-B')
    expect(text(root)).toContain('Address B')
    for (const secret of ['PRIVATE-A', 'Private receiver', '0900000000', 'Private address']) {
      expect(text(root)).not.toContain(secret)
    }
    expect(find(root, n => n.props.role === 'alert' || n.props.role === 'status')).toBeUndefined()
  })

  it.each(['PICKUP', 'DELIVERY'] as const)('renders authoritative location name and code for %s', async fulfillmentType => {
    vi.spyOn(api, 'order').mockResolvedValue({ ...privateOrder, fulfillmentType,
      locationName: 'Fixture location', locationCode: 'LOC-42' })
    await mount(orderComponent, '/orders/a')
    const label = t(fulfillmentType === 'PICKUP' ? 'Pickup location' : 'Dispatch location')
    const term = find(root, n => n.tag === 'dt' && text(n) === label)
    expect(term).toBeDefined()
    const value = term!.parent!.children.find(n => n.tag === 'dd')
    expect(value).toBeDefined()
    expect(text(value!)).toBe('Fixture location · LOC-42')
    expect(find(root, n => n.tag === 'dt' && text(n) === t(fulfillmentType === 'PICKUP' ? 'Dispatch location' : 'Pickup location'))).toBeUndefined()
  })

  it('clears private details and transaction actions while refresh remains deferred', async () => {
    const pending = deferred<Order>()
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder).mockReturnValueOnce(pending.promise)
    await mount(orderComponent, '/orders/a')
    expect(text(root)).toContain('PRIVATE-A')
    expect(find(root, n => n.tag === 'button' && text(n) === t('Pay with VNPAY'))).toBeDefined()
    expect(find(root, n => n.tag === 'button' && text(n) === t('Cancel before dispatch'))).toBeDefined()
    await click('Refresh status')
    const status = find(root, n => n.props.role === 'status')
    expect(status).toBeDefined()
    expect(text(status!)).toBe(t('Loading authoritative order status…'))
    for (const secret of ['PRIVATE-A', 'Private receiver', '0900000000', 'Private address']) expect(text(root)).not.toContain(secret)
    expect(find(root, n => n.tag === 'dialog')).toBeUndefined()
    expect(find(root, n => n.tag === 'button')).toBeUndefined()
    expect(find(root, n => n.props.role === 'alert')).toBeUndefined()
    pending.reject(new TypeError('offline')); await settle()
    expect(find(root, n => n.props.role === 'status')).toBeUndefined()
    expect(find(root, n => n.props.role === 'alert')).toBeDefined()
    expect(text(root)).not.toContain('PRIVATE-A')
  })

  it.each([false, true])('clears the actual app shell on account change (pending refresh: %s)', async pending => {
    vi.stubGlobal('window', { addEventListener: vi.fn(), removeEventListener: vi.fn(), setInterval: vi.fn(), clearInterval: vi.fn() })
    vi.stubGlobal('BroadcastChannel', class { close() {} })
    session.loaded = true; session.unavailable = false
    const old = deferred<Order>()
    const reads = vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder)
    if (pending) reads.mockReturnValueOnce(old.promise)
    reads.mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN', ''))
    await mount(shellComponent, '/orders/a')
    expect(text(root)).toContain('Private address')
    if (pending) await click('Refresh status')
    session.account = { accountId: 'other', login: 'other', roles: [], permissions: ['ORDER_PLACE'] }
    session.generation++
    await settle()
    old.resolve(privateOrder); await settle()
    expect(text(root)).not.toContain('Private address')
    expect(text(root)).not.toContain('PRIVATE-A')
    expect(find(root, target => target.tag === 'button' && text(target) === t('Pay with VNPAY'))).toBeUndefined()
  })
})

describe('transfer task filtering', () => {
  it('filters returned transfers and removes stale actions after a failed refresh', async () => {
    vi.spyOn(operationsApi, 'inventoryTransferOptions').mockResolvedValue({ locations: [], stock: [] })
    const reads = vi.spyOn(operationsApi, 'inventoryTransfers').mockResolvedValue([
      { transferId: 'draft-one', sourceLocationId: 'a', sourceLocationCode: 'A', sourceLocationName: 'A', destinationLocationId: 'b', destinationLocationCode: 'B', destinationLocationName: 'B', status: 'DRAFT', createdAt: '2026-10-01T00:00:00Z', dispatchedAt: null, receivedAt: null, items: [], replayed: false },
      { transferId: 'received-two', sourceLocationId: 'a', sourceLocationCode: 'A', sourceLocationName: 'A', destinationLocationId: 'b', destinationLocationCode: 'B', destinationLocationName: 'B', status: 'RECEIVED', createdAt: '2026-10-01T00:00:00Z', dispatchedAt: '2026-10-02T00:00:00Z', receivedAt: '2026-10-03T00:00:00Z', items: [], replayed: false },
    ])
    await mount(inventoryTransfersComponent, '/operations/inventory/transfers')
    const filter = find(root, target => target.tag === 'select' && !!target.props.onChange && text(target).includes('(2)'))!
    expect(text(root)).toContain('draft-one')
    ;(filter.props.onChange as Function)({ target: { value: 'RECEIVED' } })
    await settle()
    expect(text(root)).not.toContain('draft-one')
    expect(text(root)).toContain('received-two')
    ;(filter.props.onChange as Function)({ target: { value: 'DISPATCHED' } })
    await settle()
    expect(text(root)).toContain(t('No transfers match this status.'))
    reads.mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN', 'Denied'))
    await click('Refresh')
    expect(text(filter)).toContain('(0)')
    expect(text(root)).not.toContain('received-two')
    expect(find(root, target => target.props.role === 'alert')).toBeDefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Dispatch'))).toBeUndefined()
  })
})

describe('reporting interaction', () => {
  const context = { from:'2026-08-27T17:00:00Z',to:'2026-08-29T17:00:00Z',asOf:'2026-08-29T05:00:00Z',businessTimezone:'Asia/Ho_Chi_Minh' as const,
    scope:{branchId:'branch',branchCode:'BR',branchName:'Test branch',locationId:'location',locationCode:'LOC',locationName:'Test floor'} }
  const net = {context,onlineGross:'180000',posGross:'0',grossSales:'180000',successfulVoids:'180000',netSales:'0',exceptionAmount:'0',exceptionCount:0,currency:'VND' as const,
    merchandiseGross:'200000',itemDiscount:'0',orderDiscount:'50000',voucherDiscount:'0',merchandiseNetBeforeReversal:'150000',shippingGross:'30000',shippingDiscount:'0',shippingNetBeforeReversal:'30000',merchandiseVoids:'150000',shippingVoids:'30000',unallocatedLegacyVoids:'0'}
  const products = {context,rows:[{variantId:'variant',sku:'DISCOUNTED-SKU',size:'40',onlineGross:'200000',posGross:'0',grossSales:'200000',successfulVoids:'150000',netSales:'0',itemDiscount:'0',orderDiscount:'50000',voucherDiscount:'0',merchandiseNetBeforeReversal:'150000'}],
    onlineGross:'200000',posGross:'0',grossSales:'200000',successfulVoids:'150000',netSales:'0',currency:'VND' as const,itemDiscount:'0',orderDiscount:'50000',voucherDiscount:'0',merchandiseNetBeforeReversal:'150000',unallocatedLegacyVoids:'0'}
  function reportsFixture(entries: ReconciliationEntry[] = []) {
    vi.spyOn(operationsApi,'reportScope').mockResolvedValue({asOf:context.asOf,businessTimezone:context.businessTimezone,defaultFromDate:'2026-08-28',defaultToDate:'2026-08-30',locations:[context.scope]})
    vi.spyOn(operationsApi,'netSales').mockResolvedValue(net)
    vi.spyOn(operationsApi,'productSales').mockResolvedValue(products)
    vi.spyOn(operationsApi,'inventoryReport').mockResolvedValue({context,rows:[],movements:[],reservations:[]})
    vi.spyOn(operationsApi,'reconciliation').mockResolvedValue({context,entries,exceptionAmount:entries.length ? '125000' : '0',exceptionCount:entries.length,currency:'VND'})
  }
  const paymentException: ReconciliationEntry = { category:'PAYMENT_REVIEW',referenceId:'attempt-1',orderId:'order-1',
    status:'REVIEW_REQUIRED',amount:'125000',netEffect:'0',occurredAt:context.asOf,exception:true }
  const reconciliationTotals = {context,exceptionAmount:'125000',exceptionCount:1,currency:'VND' as const}
  async function nextPage(label: string) {
    const pager = find(root,node => node.props['aria-label'] === t(label))!
    const next = find(pager,node => node.tag === 'button' && text(node) === t('Next'))!
    void (next.props.onClick as () => Promise<void>)()
    await settle()
  }

  it('keeps actionable exceptions visible while paging a full mixed ledger', async () => {
    reportsFixture()
    const payment = {...paymentException,category:'ONLINE_CAPTURE',exception:false,orderId:'capture-order'}
    vi.mocked(operationsApi.reconciliation).mockImplementation(async (_from,_to,_location,paging) => {
      const page = paging?.page ?? 0
      const entries = paging?.exceptionsOnly ? [paymentException] : Array.from({length:50}, (_,index) => ({
        ...payment, referenceId:`capture-${page}-${index}`, orderId:`capture-order-${page}-${index}`,
      }))
      return {...reconciliationTotals,entries,pagination:{page,size:50,hasNext:!paging?.exceptionsOnly && page === 0}}
    })
    await mount(reportsComponent,'/reports')

    expect(text(root)).toContain('order-1')
    expect(text(root)).toContain('capture-order-0-49')
    await nextPage('Reconciliation pages')
    expect(operationsApi.reconciliation).toHaveBeenLastCalledWith('2026-08-28','2026-08-30','location',{page:1,size:50})
    expect(operationsApi.inventoryReport).toHaveBeenCalledTimes(1)
    expect(operationsApi.netSales).toHaveBeenCalledTimes(1)
    expect(text(root)).toContain('capture-order-1-49')
    expect(text(root)).toContain('order-1')
  })

  it('clears report data and invalidates pending pages when location access is revoked', async () => {
    session.account = { accountId:'operator',login:'operator',roles:['OPERATIONS'],permissions:['REPORT_VIEW','PAYMENT_RECONCILE'] }
    reportsFixture([paymentException])
    const firstInventory = {context,rows:[],movements:[],reservations:[],pagination:{page:0,size:50,hasNext:true}}
    const pendingInventory = deferred<typeof firstInventory>()
    vi.mocked(operationsApi.inventoryReport).mockImplementation(async (_location,_sku,paging) =>
      paging?.page === 1 ? pendingInventory.promise : firstInventory)
    vi.mocked(operationsApi.reconciliation).mockImplementation(async (_from,_to,_location,paging) => {
      if (paging?.page === 1) throw new ApiError(403,'ACCESS_DENIED','location revoked')
      return {...reconciliationTotals,entries:[paymentException],pagination:{page:0,size:50,hasNext:!paging?.exceptionsOnly}}
    })
    await mount(reportsComponent,'/reports')
    expect(text(root)).toContain(t('Reconcile with VNPAY'))

    await nextPage('Inventory pages')
    await nextPage('Reconciliation pages')
    pendingInventory.resolve({...firstInventory,pagination:{page:1,size:50,hasNext:false}})
    await settle()

    expect(text(root)).toContain(t('This account is not authorized for this action or location.'))
    expect(text(root)).not.toContain('DISCOUNTED-SKU')
    expect(text(root)).not.toContain('order-1')
    expect(text(root)).not.toContain(t('Reconcile with VNPAY'))
    expect(find(root,node => node.props['aria-label'] === t('Inventory pages'))).toBeUndefined()
  })

  it('shows reversal conflicts in both locales without offering a capture reconciliation action', async () => {
    session.account = { accountId:'operator',login:'operator',roles:['OPERATIONS'],permissions:['REPORT_VIEW','PAYMENT_RECONCILE'] }
    reportsFixture([{...paymentException, category:'REVERSAL_EVIDENCE_CONFLICT', referenceId:'conflict-1'}])
    await mount(reportsComponent,'/reports')
    expect(text(root)).toContain('Reversal evidence conflict')
    expect(text(root)).toContain('Successful reversals')
    expect(text(root)).toContain('VNPAY evidence conflicts with the recorded reversal.')
    expect(text(root)).not.toContain(t('Reconcile with VNPAY'))
    setLocale('vi-VN'); await settle()
    expect(text(root)).toContain('Xung đột chứng từ hoàn tiền')
    expect(text(root)).toContain('Hoàn tiền đã ghi nhận')
    expect(text(root)).toContain('Chứng từ VNPAY mâu thuẫn với giao dịch hoàn tiền đã ghi.')
  })

  it('renders server merchandise discounts, shipping and legacy explanation in both locales', async () => {
    reportsFixture()
    vi.mocked(operationsApi.netSales).mockResolvedValue({...net,unallocatedLegacyVoids:'150000'})
    await mount(reportsComponent,'/reports')
    expect(text(root)).toContain('Merchandise before discounts')
    expect(text(root)).toContain('Shipping reversals')
    expect(text(root)).toContain('Legacy reversals are not assigned to products')
    expect(text(root)).toContain('50,000')
    expect(text(root)).toContain('30,000')
    setLocale('vi-VN'); await settle()
    expect(text(root)).toContain('Tiền hàng trước giảm giá')
    expect(text(root)).toContain('Hoàn phí vận chuyển')
  })
  it('discards stale report groups and hides old results when a refresh fails', async () => {
    reportsFixture(); await mount(reportsComponent,'/reports')
    const stale=deferred<typeof net>()
    vi.mocked(operationsApi.netSales).mockReturnValueOnce(stale.promise).mockResolvedValueOnce({...net,netSales:'777'})
    const submit=()=>{ (find(root,n=>n.tag==='form')!.props.onSubmit as (event:unknown)=>void)({preventDefault:()=>{}}) }
    submit(); await settle(); submit(); await settle()
    expect(text(root)).toContain('777')
    stale.resolve({...net,netSales:'999'}); await settle()
    expect(text(root)).toContain('777'); expect(text(root)).not.toContain('999')
    vi.mocked(operationsApi.productSales).mockRejectedValueOnce(new ApiError(403,'ACCESS_DENIED','private'))
    submit(); await settle()
    expect(text(root)).not.toContain('DISCOUNTED-SKU')
    expect(text(root)).toContain(t('This account is not authorized for this action or location.'))
  })
  it('shows one explicit QueryDr action only to an authorized operator and reports the safe outcome', async () => {
    session.account = { accountId: 'operator', login: 'operator', roles: ['OPERATIONS'], permissions: ['REPORT_VIEW', 'PAYMENT_RECONCILE'] }
    reportsFixture([{ category:'PAYMENT_REVIEW',referenceId:'attempt-1',orderId:'order-1',status:'REVIEW_REQUIRED',amount:'125000',netEffect:'0',occurredAt:context.asOf,exception:true }])
    vi.mocked(operationsApi.reconciliation).mockImplementation(async (_from,_to,_location,paging) => {
      const page = paging?.page ?? 0
      return {...reconciliationTotals,entries:paging?.exceptionsOnly ? [paymentException] : [],
        pagination:{page,size:50,hasNext:page === 0}}
    })
    vi.mocked(operationsApi.inventoryReport).mockImplementation(async (_location,_sku,paging) => {
      const page = paging?.page ?? 0
      return {context,rows:[],movements:[],reservations:[],pagination:{page,size:50,hasNext:page === 0}}
    })
    const reconcile = vi.spyOn(operationsApi,'reconcilePaymentAttempt').mockResolvedValue({attemptId:'attempt-1',orderId:'order-1',providerReference:'PAY123',previousState:'REVIEW_REQUIRED',currentState:'REVIEW_REQUIRED',outcome:'STILL_REVIEW_REQUIRED',resolved:false,replayed:false})
    await mount(reportsComponent,'/reports')

    await nextPage('Inventory pages')
    await nextPage('Reconciliation pages')
    await nextPage('Exception pages')
    await click('Reconcile with VNPAY')

    expect(reconcile).toHaveBeenCalledOnce()
    expect(operationsApi.inventoryReport).toHaveBeenLastCalledWith('location','',{page:1,size:50})
    expect(operationsApi.reconciliation).toHaveBeenNthCalledWith(5,'2026-08-28','2026-08-30','location',{page:1,size:50})
    expect(operationsApi.reconciliation).toHaveBeenLastCalledWith('2026-08-28','2026-08-30','location',{page:1,size:50,exceptionsOnly:true})
    expect(text(root)).toContain(t('Still requires review'))
  })
  it('does not expose the financial action without PAYMENT_RECONCILE', async () => {
    session.account = { accountId: 'reader', login: 'reader', roles: ['OPERATIONS'], permissions: ['REPORT_VIEW'] }
    reportsFixture([{ category:'PAYMENT_REVIEW',referenceId:'attempt-1',orderId:'order-1',status:'REVIEW_REQUIRED',amount:'125000',netEffect:'0',occurredAt:context.asOf,exception:true }])
    await mount(reportsComponent,'/reports')

    expect(find(root, target => target.tag === 'button' && text(target) === t('Reconcile with VNPAY'))).toBeUndefined()
  })
})

describe('cart view interaction', () => {
  it.each(['en', 'vi-VN'] as const)('keeps the guest cart review-only before sign-in in %s', async language => {
    setLocale(language)
    session.account = undefined
    cart.owner = null
    const pendingStateWrite = vi.fn()
    vi.stubGlobal('sessionStorage', { getItem: vi.fn(), setItem: pendingStateWrite, removeItem: vi.fn() })

    const router = await mount()
    const rendered = text(root)

    expect(rendered).toContain(t('Reference price'))
    expect(rendered).toContain(t('Estimated merchandise subtotal'))
    expect(rendered).toContain(t('Selections'))
    expect(rendered).toContain(`${t('Size')} 39 · ${t('White')}`)
    expect(rendered).not.toContain('COURT-39')
    expect(rendered).not.toContain('SKU')
    expect(rendered).toContain(t('Your cart will be kept when you sign in.'))
    expect(rendered).toContain(t('After sign-in, choose pickup or delivery and apply eligible offers or a voucher code.'))
    if (language === 'vi-VN') {
      expect(rendered).toContain('Giá tham khảo')
      expect(rendered).toContain('Đăng nhập để xem tổng tiền hiện tại')
      expect(rendered).toContain('Giỏ hàng sẽ được giữ nguyên khi bạn đăng nhập.')
    }
    expect(find(root, target => target.props.type === 'radio')).toBeUndefined()
    expect(find(root, target => target.props.id === 'saved-voucher')).toBeUndefined()
    expect(find(root, target => target.props.id === 'voucher-code')).toBeUndefined()
    expect(api.cartQuote).not.toHaveBeenCalled()
    expect(api.savedVouchers).not.toHaveBeenCalled()

    const signIn = find(root, target => target.tag === 'button' && text(target) === t('Sign in to see your current total'))!
    await (signIn.props.onClick as () => Promise<void>)()
    await settle()

    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.returnTo).toBe('/cart')
    expect(cart.items).toHaveLength(2)
    expect(pendingStateWrite).not.toHaveBeenCalled()
  })
  it('asks for fulfillment once while keeping the quoted pickup details usable', async () => {
    await mount()
    await click('Check price & availability')

    expect(text(root).split(t('How should we fulfill this order?'))).toHaveLength(2)
    expect(find(root, target => target.props.id === 'pickup-location')).toBeDefined()
  })
  it('updates simulated directions only for the demo pickup location selected in the quote', async () => {
    const floor = '14a4e131-1b19-3221-8962-0b024bb85bdd'
    const stock = 'c11c1e2d-2498-3cc0-b4ef-88fe159ddf9e'
    vi.mocked(api.cartQuote).mockResolvedValue({ ...quote, pickupLocations: [
      { id: floor, code: 'DEMO-FLOOR', name: 'Demo Sales Floor' },
      { id: stock, code: 'DEMO-STOCK', name: 'Demo Stockroom' },
      { id: 'other-location', code: 'DEMO-FLOOR', name: 'Another branch' },
    ] })
    await mount()
    await click('Check price & availability')
    expect(text(root)).toContain(t('12 Simulation Street, Zone A, Demo City'))
    const select = find(root, target => target.props.id === 'pickup-location')!
    const change = select.props.onChange as (event: unknown) => void
    change({ target: { value: stock } })
    await settle()
    expect(text(root)).toContain(t('24 Simulation Street, Zone B, Demo City'))
    expect(text(root)).toContain(t('Use Gate B and show your order reference at the visitor desk.'))
    change({ target: { value: 'other-location' } })
    await settle()
    expect(text(root)).not.toContain(t('Demo pickup address'))
  })
  it.each([true, false])('selects wards directly while preserving the request format (guest %s)', async guest => {
    if (guest) { session.account = undefined; cart.owner = null }
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP.HCM' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'Quận 1' }, { code: 'VN79', label: 'TP.HCM' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'w1', label: 'Sài Gòn' }])
    const estimate = vi.spyOn(api, 'shippingEstimate').mockReturnValue(new Promise(() => {}))
    await mount()
    if (guest) await click('Estimate delivery before signing in')
    else (find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
    await settle()
    for (const [field, value] of [['delivery-province', '79'], ['delivery-ward', 'w1']]) {
      expect(find(root, target => target.props.id === 'delivery-district')).toBeUndefined()
      const select = find(root, target => target.props.id === field)!
      expect(select.props.disabled).toBeFalsy()
      ;(select.props.onChange as (event: unknown) => void)({ target: { value } })
      await settle()
    }
    expect(api.wards).toHaveBeenCalledWith('79', 'VN79')
    await click(guest ? 'Calculate estimate' : 'Check price & availability')
    expect((guest ? estimate : vi.mocked(api.cartQuote)).mock.calls[0][1]).toMatchObject({
      destinationProvinceCode: '79', destinationDistrictCode: 'VN79', destinationWardCode: 'w1',
    })
  })
  it('estimates delivery for a guest from area alone without creating a quote', async () => {
    session.account = undefined
    cart.owner = null
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'Ho Chi Minh City' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'District 1' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'DEMO-760-01', label: 'Ben Nghe Ward' }])
    const pending = deferred<Awaited<ReturnType<typeof api.shippingEstimate>>>()
    const estimate = vi.spyOn(api, 'shippingEstimate').mockReturnValue(pending.promise)
    await mount()
    await click('Estimate delivery before signing in')
    for (const [field, value] of [['province', '79'], ['district', '760'], ['ward', 'DEMO-760-01']]) {
      const select = find(root, target => target.props.id === `delivery-${field}`)!
      ;(select.props.onChange as (event: unknown) => void)({ target: { value } })
      await settle()
    }
    expect(find(root, target => target.props.id === 'receiver-name')).toBeUndefined()
    await click('Calculate estimate')
    expect(estimate.mock.calls[0][1]).toEqual({ destinationProvinceCode: '79', destinationDistrictCode: '760', destinationWardCode: 'DEMO-760-01' })
    pending.resolve({ currency: 'VND', calculatedAt: '2026-12-01T02:00:00Z', merchandiseAmount: 550000, shippingFeeAmount: 80000, estimatedTotalAmount: 630000, deliveryDays: { min: 3, max: 5 } })
    await settle()
    expect(text(root)).toContain(t('Estimated total before offers'))
    expect(text(root)).toContain(formatVnd(630000))
    expect(text(root)).toContain(t('Estimated delivery in {min}–{max} days', { min: 3, max: 5 }))
    expect(api.cartQuote).not.toHaveBeenCalled()
    expect(api.cartCheckout).not.toHaveBeenCalled()
    cart.items[1].quantity = 3
    await settle()
    expect(text(root)).not.toContain(t('Estimated total before offers'))
  })
  it('quotes delivery using area alone and requires recipient details before checkout', async () => {
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'Ho Chi Minh City' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'District 1' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'DEMO-760-01', label: 'Ben Nghe Ward' }])
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(400, 'DELIVERY_ADDRESS_INVALID', 'private detail', undefined, undefined, { addressLine: 'INVALID' }))
    await mount()
    ;(find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
    await settle()
    ;(find(root, target => target.props.id === 'delivery-province')!.props.onChange as (event: unknown) => void)({ target: { value: '79' } })
    await settle()
    ;(find(root, target => target.props.id === 'delivery-district')!.props.onChange as (event: unknown) => void)({ target: { value: '760' } })
    await settle()
    await click('Check price & availability')
    expect(api.cartQuote).not.toHaveBeenCalled()
    expect(text(root)).toContain(t('Choose a valid ward.'))
    ;(find(root, target => target.props.id === 'delivery-ward')!.props.onChange as (event: unknown) => void)({ target: { value: 'DEMO-760-01' } })
    await settle()
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.calls[0][1]).toEqual({
      type: 'DELIVERY', destinationProvinceCode: '79', destinationDistrictCode: '760', destinationWardCode: 'DEMO-760-01',
    })
    const confirm = find(root, node => node.tag === 'button' && text(node) === t('Confirm total & create order'))!
    expect(confirm.props.disabled).toBe(true)
    expect(text(root)).toContain(t('Complete recipient details to place your order.'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
    for (const [id, value] of [['receiver-name', 'Nguyen Van A'], ['receiver-phone', '0900000000'], ['delivery-address-line', '12 Nguyen Hue']] as const) {
      ;(find(root, target => target.props.id === id)!.props.onInput as (event: unknown) => void)({ target: { value } })
    }
    await settle()
    expect(api.cartQuote).toHaveBeenCalledOnce()
    await click('Confirm total & create order')
    expect(find(root, target => target.props.id === 'delivery-address-line')?.props['aria-invalid']).toBe('true')
    expect(text(root)).toContain(t('Enter a valid street and house address.'))
    expect(text(root)).not.toContain('private detail')
    expect(text(root)).toContain(t('Retry saved checkout'))
    ;(find(root, target => target.props.id === 'delivery-ward')!.props.onChange as (event: unknown) => void)({ target: { value: 'DEMO-760-02' } })
    await settle()
    expect(text(root)).not.toContain(t('Retry saved checkout'))
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.lastCall?.[1]).toMatchObject({ destinationWardCode: 'DEMO-760-02' })
  })
  it('renders stacked item, order, and delivery savings with the authoritative total', async () => {
    const promoted={...quote,fulfillmentType:'DELIVERY' as const,merchandiseAmount:550000,merchandiseDiscountAmount:70000,shippingFeeAmount:80000,shippingDiscountAmount:80000,totalAmount:480000,adjustments:[
      {name:'Item offer',layer:'ITEM',amount:50000},{name:'Order offer',layer:'ORDER_AUTOMATIC',amount:20000},{name:'Delivery offer',layer:'SHIPPING',amount:80000},
    ]} as CartQuote
    vi.mocked(api.cartQuote).mockResolvedValue(promoted)
    await mount();await click('Check price & availability')
    expect(text(root)).toContain('Item offer');expect(text(root)).toContain('Order offer');expect(text(root)).toContain('Delivery offer')
    expect(text(root)).toContain(t('Estimated merchandise subtotal')); expect(text(root)).toContain('450,000')
    expect(text(root)).toContain('550,000');expect(text(root)).toContain('50,000');expect(text(root)).toContain('20,000');expect(text(root)).toContain('80,000');expect(text(root)).toContain('480,000')
  })
  it('does not invent a shipping saving for pickup', async () => {
    await mount();await click('Check price & availability')
    expect(text(root)).not.toContain(t('Shipping offer'));expect(text(root)).not.toContain(t('Free shipping'))
  })
  it('requires a fresh quote after an offer-change conflict', async () => {
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(409,'PROMOTION_QUOTE_STALE','offer changed'))
    await mount();await click('Check price & availability');await click('Confirm total & create order')
    expect(text(root)).toContain(t('Automatic offers changed. Request a fresh quote before checkout.'))
    expect(api.cartCheckout).toHaveBeenCalledOnce()
  })
  it('clears a submitted search immediately and ignores the old delayed response', async () => {
    let resolveOld!: (value: Awaited<ReturnType<typeof api.discovery>>) => void
    vi.spyOn(api, 'discovery').mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
      .mockResolvedValue({ query: 'runner', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    vi.spyOn(api, 'products').mockResolvedValue([{ id: A, name: 'Full catalog shoe', fromAmount: 1, availableVariantCount: 1, presentation: null }] as never)
    const router = await mount(catalogComponent, '/?q=court')
    const input = find(root, target => target.props.id === 'product-search')!
    await (input.props.onInput as (event: unknown) => Promise<void>)({ target: { value: '   ' } })
    await settle()
    expect(router.currentRoute.value.query.q).toBeUndefined()
    expect(api.products).toHaveBeenLastCalledWith()
    expect(text(root)).toContain('Full catalog shoe')
    resolveOld({ query: 'court', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(root)).toContain('Full catalog shoe')
    ;(input.props.onInput as (event: unknown) => Promise<void>)({ target: { value: 'runner' } })
    await router.replace({ path: '/', query: { q: 'runner' } })
    await settle()
    expect(router.currentRoute.value.query.q).toBe('runner')
    expect(api.discovery).toHaveBeenLastCalledWith('runner')
    expect(text(root)).toContain('Results for “runner”')
  })
  it('debounces draft autocomplete, limits visible options, and keeps submitted results separate', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const products = Array.from({ length: 8 }, (_, index) => ({ id: `${A}-${index}`, name: `Runner ${index}`, availableVariantCount: 1 })) as ProductSummary[]
    vi.spyOn(api, 'discovery').mockResolvedValue({ query: 'runner', results: products, suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    for (const value of ['r', 'run', 'runner']) (input.props.onInput as Function)({ target: { value } })
    await settle()
    expect(api.discovery).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(api.discovery).toHaveBeenCalledTimes(1)
    expect(api.discovery).toHaveBeenCalledWith('runner')
    expect(findAll(root, target => target.props.role === 'option')).toHaveLength(6)
    expect(text(root)).not.toContain('Results for “runner”')
    vi.useRealTimers()
  })
  it('ignores stale autocomplete success and error after clear, and keeps keyboard focus on input', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const old = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    vi.spyOn(api, 'discovery').mockReturnValueOnce(old.promise).mockResolvedValue({ query: 'court', results: [{ id: A, name: 'Court shoe', availableVariantCount: 1, presentation: null, evidence: null, fitSummary: null }] as ProductSummary[], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250)
    ;(input.props.onInput as Function)({ target: { value: 'court' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    old.reject(new Error('old failure')); await settle()
    expect(text(root)).toContain('Court shoe')
    expect(input.props['aria-expanded']).toBe(true)
    ;(input.props.onKeydown as Function)({ key: 'ArrowDown', preventDefault() {} }); await settle()
    expect(input.props['aria-activedescendant']).toBeTruthy()
    expect(input.focus).not.toHaveBeenCalled()
    ;(input.props.onKeydown as Function)({ key: 'Enter', preventDefault() {} }); await vi.advanceTimersByTimeAsync(0); await settle()
    expect(router.currentRoute.value.path).toBe(`/products/${A}`)
    vi.useRealTimers()
  })
  it('clears stale autocomplete on Escape, input clear, route change, and unmount', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const old = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    vi.spyOn(api, 'discovery').mockReturnValueOnce(old.promise).mockResolvedValue({ query: 'court', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(root)).toContain(t('Searching products…'))
    ;(input.props.onKeydown as Function)({ key: 'Escape', preventDefault() {} }); await settle()
    expect(input.props['aria-expanded']).toBe(false)
    old.resolve({ query: 'runner', results: [{ id: A, name: 'Old runner', availableVariantCount: 1 }] as ProductSummary[], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(root)).not.toContain('Old runner')
    ;(input.props.onInput as Function)({ target: { value: 'co' } })
    ;(input.props.onInput as Function)({ target: { value: '' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(api.discovery).toHaveBeenCalledTimes(1)
    ;(input.props.onInput as Function)({ target: { value: 'court' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    await router.replace('/?q=court'); await settle()
    expect(input.props['aria-expanded']).toBe(false)
    ;(input.props.onInput as Function)({ target: { value: 'trail' } })
    app.unmount()
    await vi.runOnlyPendingTimersAsync()
    expect(api.discovery).toHaveBeenCalledTimes(3)
  })
  it('shows empty and error recovery without changing submitted results, including Vietnamese copy', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValueOnce({ query: 'zz', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }).mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ query: 'zz', results: [], suggestions: [{ id: A, name: 'Nearby shoe', availableVariantCount: 1 }] as ProductSummary[], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'zz' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(root)).toContain(t('No suggestions yet. Press Enter to search.'))
    ;(input.props.onInput as Function)({ target: { value: 'zzz' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(root)).toContain(t('Suggestions unavailable. Keep typing or search.'))
    setLocale('vi-VN'); await settle()
    expect(text(root)).toContain('Chưa tải được gợi ý')
    const retry = find(root, target => target.tag === 'button' && text(target) === t('Try again'))!
    ;(retry.props.onClick as Function)()
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(root)).toContain('Nearby shoe')
    expect(text(root)).toContain('Sản phẩm tương tự')
    expect(text(root)).not.toContain('Results for “zzz”')
  })
  it('keeps free Enter submission and Tab editing while ArrowUp selects the last option', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({ query: 'runner', results: [{ id: A, name: 'First shoe', presentation: null, evidence: null, fitSummary: null }, { id: B, name: 'Last shoe', presentation: null, evidence: null, fitSummary: null }] as ProductSummary[], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    const prevent = vi.fn()
    ;(input.props.onKeydown as Function)({ key: 'Enter', preventDefault: prevent })
    ;(input.props.onKeydown as Function)({ key: 'Tab', preventDefault: prevent })
    expect(prevent).not.toHaveBeenCalled()
    const form = find(root, target => target.tag === 'form' && target.props.role === 'search')!
    await (form.props.onSubmit as Function)({ preventDefault() {} }); await vi.advanceTimersByTimeAsync(0); await settle()
    expect(router.currentRoute.value.query.q).toBe('runner')
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    ;(input.props.onKeydown as Function)({ key: 'ArrowUp', preventDefault: prevent }); await settle()
    expect(input.props['aria-activedescendant']).toBe('product-search-option-1')
    ;(input.props.onKeydown as Function)({ key: 'Escape', preventDefault: prevent }); await settle()
    expect(input.props['aria-expanded']).toBe(false)
    expect(router.currentRoute.value.path).toBe('/')
  })
  it('keeps the new loading state when an older autocomplete request finishes', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const old = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    const current = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    vi.spyOn(api, 'discovery').mockReturnValueOnce(old.promise).mockReturnValueOnce(current.promise)
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    ;(input.props.onInput as Function)({ target: { value: 'court' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    old.reject(new Error('stale')); await settle()
    expect(text(root)).toContain(t('Searching products…'))
    expect(text(root)).not.toContain(t('Suggestions unavailable. Keep typing or search.'))
    current.resolve({ query: 'court', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(root)).toContain(t('No suggestions yet. Press Enter to search.'))
  })
  it('does not flash an empty autocomplete message while debouncing a keystroke', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const pending = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    vi.spyOn(api, 'discovery').mockReturnValueOnce(pending.promise)
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'run' } }); await settle()
    expect(text(root)).not.toContain(t('No suggestions yet. Press Enter to search.'))
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(root)).toContain(t('Searching products…'))
    pending.resolve({ query: 'run', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(root)).toContain(t('No suggestions yet. Press Enter to search.'))
    vi.useRealTimers()
  })
  it('keeps exact discovery results separate from available recovery suggestions', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'purple trail', results: [],
      suggestions: [{
        id: A, name: 'Available trail shoe', category: 'Trail', collection: null, featured: false,
        newArrival: false, campaignEligible: false, merchandisingRank: 1, heroImage: null, primaryImage: null,
        variantCount: 2, availableVariantCount: 1, fromAmount: 1500000, presentation: null,
        evidence: null, fitSummary: null,
      }],
      interpreted: { colors: [], categories: ['TRAIL'], maximumPrice: null, skuLookup: false },
    })
    await mount(catalogComponent, '/?q=purple%20trail')

    expect(text(root)).toContain('Results for “purple trail”')
    expect(text(root)).toContain('No exact matches')
    expect(text(root)).toContain('You might like')
    expect(text(root)).toContain('Available trail shoe')
    expect(api.discovery).toHaveBeenCalledWith('purple trail')
  })
  it('sends selected supported intent filters through the existing q route and discovery API', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({ query: 'running black under 1500000', results: [], suggestions: [], interpreted: { colors: ['BLACK'], categories: ['RUNNING'], maximumPrice: 1500000, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    const form = find(root, target => target.tag === 'form' && target.props.class === 'storefront-intent-filters')!
    const selects = findAll(form, target => target.tag === 'select')
    ;(selects[0]!.props.onChange as Function)({ target: { value: 'running' } })
    ;(selects[1]!.props.onChange as Function)({ target: { value: 'black' } })
    ;(find(form, target => target.tag === 'input')!.props.onInput as Function)({ target: { value: '1500000' } })
    await (form.props.onSubmit as Function)({ preventDefault() {} })
    await settle()
    const query = 'running black under 1500000'
    expect(router.currentRoute.value.query.q).toBe(query)
    expect(api.discovery).toHaveBeenLastCalledWith(query)
    await router.replace('/?q=running%20under%202%20million')
    await settle()
    expect(find(form, target => target.tag === 'input')!.props.value).toBe('')
    await (find(form, target => target.tag === 'button' && text(target) === t('Clear filters'))!.props.onClick as Function)()
    await settle()
    expect(router.currentRoute.value.query.q).toBeUndefined()
  })
  it('keeps a failed routed search labelled with the current query', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'discovery')
      .mockResolvedValueOnce({ query: 'first', results: [], suggestions: [], interpreted: { colors: ['WHITE'], categories: [], maximumPrice: null, skuLookup: false } })
      .mockRejectedValueOnce(new ApiError(503, 'CATALOG_UNAVAILABLE', 'try again'))
    const router = await mount(catalogComponent, '/?q=first')

    await router.replace('/?q=second')
    await settle()

    expect(text(root)).toContain('Results for “second”')
    expect(text(root)).not.toContain('Results for “first”')
  })
  it('explains recognized shopper intent and keeps search context on product links', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'white running under 2 million',
      results: [{
        id: A, name: 'Metro Runner', category: 'Running', collection: null, featured: false,
        newArrival: false, campaignEligible: false, merchandisingRank: 1, heroImage: null, primaryImage: null,
        variantCount: 2, availableVariantCount: 2, fromAmount: 1500000, presentation: null,
        evidence: null, fitSummary: null,
      }],
      suggestions: [],
      interpreted: { colors: ['WHITE'], categories: ['RUNNING'], maximumPrice: 2000000, skuLookup: false },
    })

    await mount(catalogComponent, '/?q=white%20running%20under%202%20million')

    expect(text(root)).toContain('Results for “white running under 2 million”')
    expect(text(root)).toContain(`Matched: White · Running · Up to ${formatVnd(2000000)}`)
    const productLink = find(root, target => String(target.props.class).includes('product-card'))!
    expect(decodeURIComponent(String(productLink.props.href)).replaceAll('+', ' '))
      .toBe(`/products/${A}?q=white running under 2 million`)
  })
  it('offers all products and supported intent paths when discovery has no recovery suggestions', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'purple moon boot', results: [], suggestions: [],
      interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false },
    })

    await mount(catalogComponent, '/?q=purple%20moon%20boot')

    const recovery = find(root, target => String(target.props.class).includes('discovery-recovery'))!
    expect(text(recovery)).toContain('Try a broader product name, color, use, or price.')
    expect(text(recovery)).toContain(t('View all products'))
    expect(text(recovery)).toContain(t('Road running'))
    expect(text(recovery)).toContain(t('Everyday wear'))
    expect(text(recovery)).toContain(t('Trail'))
  })
  it('keeps the default catalog preview to six products and expands only through the view route', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    const catalog = Array.from({ length: 8 }, (_, index): ProductSummary => ({
      id: `product-${index}`, name: `Product ${index}`, category: 'Running', collection: 'Metro Motion',
      featured: false, newArrival: false, campaignEligible: true, merchandisingRank: index,
      heroImage: null, primaryImage: null, variantCount: 4, availableVariantCount: 3, fromAmount: 1000000 + index,
      presentation: null,
      evidence: { intendedUse: 'ROAD_RUNNING', primarySurface: 'ROAD_TRACK', upperConstruction: 'MESH_TEXTILE', cutProfile: 'LOW_TOP', primarySoleProfile: 'FLEX_GROOVED' },
      fitSummary: null,
    }))
    vi.spyOn(api, 'products').mockResolvedValue(catalog)

    const router = await mount(catalogComponent, '/')
    expect(findAll(root, target => target.props.class === 'product-card')).toHaveLength(6)
    expect(text(root)).toContain(t('View all products'))
    expect(text(root)).toContain(t('Road running'))

    const input = find(root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as (event: unknown) => void)({ target: { value: 'not submitted' } })
    await router.push('/?view=all')
    await settle()
    expect(findAll(root, target => target.props.class === 'product-card')).toHaveLength(8)
    expect(text(root)).not.toContain(t('View all products'))
    expect(find(root, target => target.props.id === 'product-search')!.props.value).toBe('')
    expect(find(root, target => target.props.id === 'catalog-heading')!.focus).not.toHaveBeenCalled()
    expect(api.products).toHaveBeenCalledOnce()

    ;(find(root, target => target.props.id === 'product-search')!.props.onInput as (event: unknown) => void)({ target: { value: 'another draft' } })
    router.back()
    await vi.waitFor(() => expect(router.currentRoute.value.query.view).toBeUndefined())
    await settle()
    expect(find(root, target => target.props.id === 'product-search')!.props.value).toBe('')
    expect(findAll(root, target => target.props.class === 'product-card')).toHaveLength(6)
    expect(api.products).toHaveBeenCalledOnce()
  })
  it('guards rapid add activation and announces the current quantity', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, variants: [{ ...fitProduct.variants[1], id: A }], options: [{ color: 'Chalk', sizes: [{ ...fitProduct.options[0].sizes[1], variantId: A }] }] })
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')
    const size = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option'))!
    ;(size.props.onClick as () => void)()
    await settle()
    const add = find(root, target => target.tag === 'button' && text(target) === t('Add to cart'))!
    ;(add.props.onClick as () => void)()
    ;(add.props.onClick as () => void)()
    await settle()
    expect(cart.items[0].quantity).toBe(1)
    expect(text(root)).toContain('Added Court Classic · In cart: 1')
    setLocale('vi-VN'); await settle()
    expect(text(root)).toContain('Đã thêm Court Classic · Trong giỏ: 1')
    expect(add.props.disabled).toBe(true)
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(JSON.parse(saved.get('shoe-commerce:cart:v2:owner')!).items[0].quantity).toBe(1)
  })
  it('buys now once and opens the cart only after the add succeeds', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const router = await mount(productComponent, '/products/fit-product')
    await click('Chalk')
    const size = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option'))!
    ;(size.props.onClick as () => void)()
    await settle()

    const push = vi.spyOn(router, 'push')
    const buy = find(root, target => target.tag === 'button' && text(target) === t('Buy now'))!
    ;(buy.props.onClick as () => void)()
    ;(buy.props.onClick as () => void)()
    await settle()

    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].quantity).toBe(1)
    expect(push).toHaveBeenCalledWith('/cart')
  })
  it('keeps buy now unavailable without an available variant and stays put when adding fails', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const router = await mount(productComponent, '/products/fit-product?variant=ink-40')
    expect(find(root, target => target.tag === 'button' && text(target) === t('Buy now'))?.props.disabled).toBe(true)

    await click('Chalk')
    const size = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('40'))!
    ;(size.props.onClick as () => void)()
    await settle()
    const push = vi.spyOn(router, 'push')
    cart.items = [{
      productId: fitProduct.id, productName: fitProduct.name, variantId: 'chalk-40', sku: 'FIT-CHALK-40',
      size: '40', color: 'Chalk', image: null, amount: 1200000, currency: 'VND', quantity: 10,
    }]

    await click('Buy now')

    expect(push).not.toHaveBeenCalled()
    expect(cart.items[0].quantity).toBe(10)
  })
  it.each(['en', 'vi-VN'] as const)('requires a distinct review/confirm step and shows the changed second line in %s', async language => {
    setLocale(language)
    await mount()
    await click('Check price & availability')
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(text(root)).toContain(t('{name} · Size {size} is now {amount}. Review the updated total before continuing.', { name: 'Metro Runner', size: '42', amount: language === 'en' ? '200,000\u00a0₫' : '200.000\u00a0₫' }))
    expect(text(root)).toContain(language === 'en' ? '550,000\u00a0₫' : '550.000\u00a0₫')
    await click('Confirm total & create order')
    expect(api.cartCheckout).toHaveBeenCalledOnce()
    expect(vi.mocked(api.cartCheckout).mock.calls[0].slice(0, 2)).toEqual(['quote', [{ variantId: A, quantity: 1 }, { variantId: B, quantity: 2 }]])
    expect(text(root)).toContain('SC-ORDER')
    expect(text(root)).toContain('Metro Runner')
    expect(cart.items).toHaveLength(0)
  })
  it('replays the exact cash receipt after a lost response without reloading a cashier-only task', async () => {
    session.account!.permissions = ['POS_SELL']
    const detail = clientComponent(PickupDetailView, pickupDetailSource)
    detail.components = { ...cartComponent.components, ReversalReviewPanel: {}, ReturnRequestsPanel: {} }
    const location = { locationId: 'shop', branchId: 'b', locationCode: 'S', locationName: 'Store' }
    const task = vi.spyOn(operationsApi, 'pickupTask').mockResolvedValueOnce({ ...location, orderId: order.id,
      branchName: 'Branch', branchCode: 'B', items: [], itemCount: 1, sku: null, size: null, quantity: 1,
      deliveryFeeAmount: 0, fulfillmentId: 'f', fulfillmentStatus: 'OUT_FOR_DELIVERY', fulfillmentType: 'DELIVERY',
      paymentMethod: 'COD', totalAmount: 900000, orderStatus: 'PENDING_PAYMENT' }).mockRejectedValue(new ApiError(404, 'NOT_FOUND', 'Gone'))
    vi.spyOn(operationsApi, 'currentPosShift').mockResolvedValue({ id: 'shift', status: 'OPEN',
      register: { ...location, id: 'r', code: 'R' }, openedAt: '2026-12-01', expectedCash: 0, currency: 'VND' })
    const collect = vi.spyOn(operationsApi, 'collectCash').mockRejectedValueOnce(new TypeError('offline'))
      .mockResolvedValue({ ...location, id: 'f', orderId: order.id, type: 'DELIVERY', status: 'DELIVERED', createdAt: '2026-12-01', deliveryFeeAmount: 0 })
    await mount(detail, '/orders/' + order.id)
    for (const label of ['Collect cash', 'Retry receipt']) {
      await click(label)
      const dialog = find(root, target => target.tag === 'dialog')!
      const confirm = find(dialog, target => target.tag === 'button' && text(target) === t(label))!
      ;(confirm.props.onClick as () => void)()
      await settle()
    }
    expect(task).toHaveBeenCalledOnce()
    expect(collect.mock.calls[0]).toEqual(['f', 'shift', 900000, expect.any(String)])
    expect(collect.mock.calls[1]).toEqual(collect.mock.calls[0])
    expect(text(root)).toContain(t('Cash received and fulfillment completed.'))
  })
  it('places a pay-at-pickup order without sending the customer to VNPAY', async () => {
    vi.mocked(api.cartCheckout).mockResolvedValueOnce({ ...order, paymentMethod: 'PAY_AT_PICKUP' })
    await mount(); await click('Check price & availability')
    const method = find(root, target => target.props.id === 'payment-method')!
    ;(method.props.onChange as (event: unknown) => void)({ target: { value: 'cash' } })
    await settle()
    await click('Confirm total & create order')
    expect(vi.mocked(api.cartCheckout).mock.calls[0][4]).toBe('PAY_AT_PICKUP')
    expect(text(root)).toContain(t('Pay at pickup'))
    expect(text(root)).not.toContain(t('Pay with VNPAY'))
  })
  it('invalidates a reviewed quote when any line quantity changes', async () => {
    await mount(); await click('Check price & availability')
    const increase = find(root, target => target.tag === 'button' && target.props['aria-label'] === `${t('Increase quantity')} · Metro Runner · ${t('Size')} 42`)!
    ;(increase.props.onClick as () => void)()
    await settle()
    expect(text(root)).not.toContain(t('Confirm total & create order'))
    expect(text(root)).toContain(t('Check price & availability'))
    expect(readCheckout('owner')).toBeUndefined()
  })
  it('shows line-specific stock failure and sends no partial checkout', async () => {
    vi.mocked(api.cartQuote).mockRejectedValue(new ApiError(409, 'INSUFFICIENT_STOCK', 'internal quantity', B))
    await mount(); await click('Check price & availability')
    expect(text(root)).toContain('Metro Runner · Size 42 · RUN-42')
    expect(text(root)).toContain('Reduce the quantity or remove it')
    const recovery = find(root, target => target.tag === 'a' && target.props.class === 'cart-line-recovery')!
    expect(recovery).toBeDefined()
    expect(String(recovery.props.href)).toContain(`variant=${B}`)
    expect(text(recovery)).toContain(t('Choose your size'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(cart.items).toHaveLength(2)
  })
  it('restores an uncertain checkout after remount and retries without a new quote or key', async () => {
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new TypeError('network')).mockResolvedValue(order)
    await mount(); await click('Check price & availability'); await click('Confirm total & create order')
    const first = vi.mocked(api.cartCheckout).mock.calls[0]
    app.unmount(); await mount()
    expect(text(root)).toContain(t('Your last checkout may already have created an order. Retry the same request to recover it before changing your cart.'))
    expect(find(root, target => target.tag === 'button' && target.props['aria-label'] === `${t('Increase quantity')} · Metro Runner · ${t('Size')} 42`)?.props.disabled).toBe(true)
    await click('Retry saved checkout')
    expect(vi.mocked(api.cartCheckout).mock.calls[1]).toEqual(first)
    expect(api.cartQuote).toHaveBeenCalledOnce()
    expect(text(root)).toContain('SC-ORDER')
  })
  it.each(['en', 'vi-VN'] as const)('offers a new quote after a definite rejection without silently submitting it in %s', async language => {
    setLocale(language)
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(409, 'NO_COMMON_PICKUP_LOCATION', 'conflict'))
    await mount(); await click('Check price & availability'); await click('Confirm total & create order')
    const rejected = readCheckout('owner')!
    expect(rejected.rejected).toBe(true)
    expect(text(root)).toContain(t('No single pickup location can supply this whole cart. Adjust the items or quantities and check again.'))
    await click('Check price & availability')
    expect(api.cartQuote).toHaveBeenCalledTimes(2)
    expect(api.cartCheckout).toHaveBeenCalledOnce()
    expect(readCheckout('owner')).toBeUndefined()
    await click('Confirm total & create order')
    expect(vi.mocked(api.cartCheckout).mock.calls[1][2]).not.toBe(rejected.key)
  })
  it('ignores an old quote response after the cart changes during validation', async () => {
    let resolve!: (result: CartQuote) => void
    vi.mocked(api.cartQuote).mockReturnValue(new Promise(done => { resolve = done }))
    await mount(); await click('Check price & availability')
    cart.items[1].quantity = 3
    await settle(); resolve(quote); await settle()
    expect(text(root)).not.toContain(t('Confirm total & create order'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
  })
  it.each(['success', 'failure'])('ignores a pending pickup quote %s after switching to delivery', async outcome => {
    const pending = deferred<CartQuote>()
    vi.mocked(api.cartQuote).mockReturnValueOnce(pending.promise)
    vi.spyOn(api, 'provinces').mockResolvedValue([])
    await mount()
    await click('Check price & availability')

    const delivery = find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!
    ;(delivery.props.onChange as () => void)()
    await settle()
    if (outcome === 'success') pending.resolve(quote)
    else pending.reject(new ApiError(409, 'INSUFFICIENT_STOCK', 'Pickup is unavailable.', B))
    await settle()

    expect(text(root)).not.toContain(t('Confirm total & create order'))
    expect(text(root)).not.toContain(t('Reduce the quantity or remove it'))
    expect(text(root)).toContain(t('Check price & availability'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
  })
  it('shows a recovery storage error when adding from a product cannot safely clear a rejected checkout', async () => {
    saved.set('shoe-commerce:checkout:owner', JSON.stringify({ accountId: 'owner', key: 'old-key', quoteId: 'quote', items: [{ variantId: A, quantity: 1 }], rejected: true }))
    vi.spyOn(localStorage, 'removeItem').mockImplementation(() => { throw new Error('denied') })
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, id: A, variants: [{ id: A, sku: 'COURT-39', size: '39', color: 'White', amount: 150000, availability: 'AVAILABLE' }], options: [{ color: 'White', sizes: [{ size: '39', variantId: A, sku: 'COURT-39', availability: 'AVAILABLE', amount: 150000, availableAlternativeColors: [] }] }] })
    await mount(productComponent, '/products/' + A)
    await click('White')
    const size = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option'))!
    ;(size.props.onClick as () => void)()
    await settle()
    await click('Add to cart')
    expect(text(root)).toContain(t('Browser storage is unavailable. Enable it before checkout so a retry cannot create another order.'))
    expect(text(root)).not.toContain(t('Added to cart.'))
    expect(cart.items[0].quantity).toBe(1)
  })

  it('applies and removes a code only through authoritative requotes', async () => {
    const applied={...quote,totalAmount:500000,adjustments:[{name:'Member code',layer:'VOUCHER_SELECTED' as const,amount:50000,acquisitionMode:'CODE' as const,maskedCode:'SA••10'}]}
    vi.mocked(api.cartQuote).mockResolvedValueOnce(applied).mockResolvedValueOnce(quote)
    await mount()
    const input=find(root,target=>target.props.id==='voucher-code')!
    ;(input.props.onInput as (event:unknown)=>void)({target:{value:' save-10 '}})
    await settle();expect(api.cartQuote).not.toHaveBeenCalled()
    const form=find(root,target=>target.props.class==='voucher-code-form')!;(form.props.onSubmit as (event:{preventDefault:()=>void})=>void)({preventDefault(){}});await settle()
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({type:'CODE',code:'SAVE-10'})
    expect(text(root)).toContain('SA••10');expect(text(root)).not.toContain('SAVE-10')
    await click('Remove offer')
    expect(vi.mocked(api.cartQuote).mock.calls[1][2]).toEqual({type:'NONE'})
  })

  it('submits one owned saved claim without choosing a best offer', async () => {
    vi.mocked(api.savedVouchers).mockResolvedValue({items:[{claimId:'claim-a',claimStatus:'CLAIMED',claimedAt:'2099-01-01T00:00:00Z',offerAvailability:'AVAILABLE',termsAvailable:true,offer:{familyId:'family-a',acquisitionMode:'CLAIMABLE',name:'Owned offer',customerSummary:'Saved',customerTerms:'Terms',effectType:'ORDER_FIXED',fixedAmount:50000,validFrom:'2099-01-01T00:00:00Z',claimable:true}}],page:0,size:20,hasNext:false})
    await mount()
    const select=find(root,target=>target.props.id==='saved-voucher')!
    ;(select.props.onChange as (event:unknown)=>void)({target:{value:'claim-a'}});await settle()
    expect(api.cartQuote).not.toHaveBeenCalled();await click('Apply saved offer')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({type:'CLAIM',claimId:'claim-a'})
  })

  it('preselects a voucher from a later page by checking ownership before a deliberate apply', async () => {
    vi.mocked(api.savedVouchers).mockResolvedValue({ items: [], page: 0, size: 20, hasNext: true })
    const claim = vi.spyOn(api, 'voucherClaimState').mockResolvedValue({
      familyId: 'family-21', claimed: true, offerAvailability: 'AVAILABLE',
      claim: { claimId: 'claim-21', familyId: 'family-21', claimStatus: 'CLAIMED', claimedAt: '2026-12-09T05:00:00Z' },
    })
    await mount(cartComponent, '/cart?voucher=family-21')

    expect(claim).toHaveBeenCalledWith('family-21')
    expect(find(root, target => target.props.id === 'saved-voucher')?.props.value).toBe('claim-21')
    expect(api.cartQuote).not.toHaveBeenCalled()
    await click('Apply saved offer')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({ type: 'CLAIM', claimId: 'claim-21' })
  })

  it('drops an unowned linked voucher and leaves ordinary cart pricing available', async () => {
    vi.spyOn(api, 'voucherClaimState').mockResolvedValue({
      familyId: 'unowned', claimed: false, offerAvailability: 'UNCLAIMED', claim: null,
    })
    await mount(cartComponent, '/cart?voucher=unowned')
    expect(text(root)).toContain(t('This offer is unavailable. Choose another offer or continue without one.'))
    expect(find(root, target => target.props.id === 'saved-voucher')?.props.value).toBe('')
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({ type: 'NONE' })
  })

  it('stops stale checkout, shows both totals, and requires deliberate review', async () => {
    const applied={...quote,totalAmount:500000,adjustments:[{name:'Saved offer',layer:'VOUCHER_SELECTED' as const,amount:50000,acquisitionMode:'CLAIMABLE' as const,claimId:'claim-a'}]}
    vi.mocked(api.cartQuote).mockResolvedValueOnce(applied).mockResolvedValueOnce(quote)
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(409,'VOUCHER_STALE','internal revision detail'))
    await mount();await click('Check price & availability');await click('Confirm total & create order')
    expect(text(root)).toContain(t('Your selected offer changed.'));expect(text(root)).not.toContain('internal revision detail')
    await click('Get fresh total')
    expect(vi.mocked(api.cartQuote).mock.calls[1][2]).toEqual({type:'NONE'})
    expect(text(root)).toContain('500,000');expect(text(root)).toContain('550,000')
    expect(find(root,target=>target.tag==='button'&&text(target)===t('Confirm total & create order'))?.props.disabled).toBe(true)
    await click('I reviewed the new total')
    expect(find(root,target=>target.tag==='button'&&text(target)===t('Confirm total & create order'))?.props.disabled).toBe(false)
  })
  it('preserves the confirmed quote when applying an invalid voucher code fails', async () => {
    vi.mocked(api.cartQuote).mockResolvedValueOnce(quote).mockRejectedValueOnce(new ApiError(400, 'VOUCHER_NOT_FOUND_OR_UNAVAILABLE', 'internal voucher detail'))
    await mount()
    await click('Check price & availability')
    expect(text(root)).toContain(t('Review confirmed prices'))
    const input = find(root, target => target.props.id === 'voucher-code')!
    ;(input.props.onInput as (event: unknown) => void)({ target: { value: 'BADCODE' } })
    await settle()
    const form = find(root, target => target.props.class === 'voucher-code-form')!
    ;(form.props.onSubmit as (event: { preventDefault: () => void }) => void)({ preventDefault() {} })
    await settle()
    expect(text(root)).toContain(t('Review confirmed prices'))
    expect(find(root, target => target.tag === 'button' && text(target) === t('Confirm total & create order'))?.props.disabled).toBe(false)
    const voucherError = find(root, target => target.props.role === 'alert'
      && text(target).includes(t('This offer is unavailable. Choose another offer or continue without one.')))
    expect(voucherError).toBeDefined()
    expect(text(root)).not.toContain('internal voucher detail')
  })
})

describe('review regressions for active checkout and payment context', () => {
  it('links the saved voucher on the next page to its family-specific cart URL', async () => {
    const voucher = (n: number): SavedVoucher => ({
      claimId: `claim-${n}`, claimStatus: 'CLAIMED', claimedAt: '2026-12-09T05:00:00Z',
      offerAvailability: 'AVAILABLE', termsAvailable: true,
      offer: { familyId: `family-${n}`, acquisitionMode: 'CLAIMABLE', name: `Saved offer ${n}`,
        customerSummary: 'Saved', customerTerms: 'Terms', effectType: 'ORDER_FIXED', fixedAmount: 50000,
        validFrom: '2026-12-09T05:00:00Z', claimable: true },
    })
    vi.mocked(api.savedVouchers)
      .mockResolvedValueOnce({ items: Array.from({ length: 20 }, (_, n) => voucher(n + 1)), page: 0, size: 20, hasNext: true })
      .mockResolvedValueOnce({ items: [voucher(21)], page: 1, size: 20, hasNext: false })
    await mount(clientComponent(VouchersView, vouchersSource), '/account/vouchers')
    await click('Load more vouchers')
    const handoff = find(root, target => target.props.href === '/cart?voucher=family-21')
    expect(handoff && text(handoff)).toBe(t('Use in cart'))
  })

  it.each(['PENDING', 'FAILED'] as const)('ignores a late retry outcome %s after switching payment attempts', async status => {
    const oldOrder = { ...order, id: 'old-order', orderReference: 'SC-OLD', itemCount: 1, currency: 'VND' as const }
    const newOrder = { ...oldOrder, id: 'new-order', orderReference: 'SC-NEW', status: 'PAID' as const }
    const oldAttempt = { id: 'old-attempt', orderId: 'old-order', provider: 'VNPAY' as const,
      merchantTransactionReference: 'old', status: 'FAILED' as const, amount: oldOrder.totalAmount,
      currency: 'VND' as const, createdAt: '2026-12-09T02:00:00Z', expiresAt: '2026-12-09T02:15:00Z' }
    vi.spyOn(api, 'paymentAttempt').mockImplementation(async id => id === 'old-attempt'
      ? oldAttempt : { ...oldAttempt, id: 'new-attempt', orderId: 'new-order', status: 'SUCCEEDED' })
    vi.spyOn(api, 'order').mockImplementation(async id => id === 'old-order' ? oldOrder : newOrder)
    const pending = deferred<Awaited<ReturnType<typeof api.pay>>>()
    const pay = vi.spyOn(api, 'pay').mockReturnValue(pending.promise)
    const assign = vi.fn()
    vi.stubGlobal('window', { location: { assign } })
    const router = await mount(paymentResultComponent, '/payment/result?attemptId=old-attempt')
    await click('Try VNPAY again')
    await router.push('/payment/result?attemptId=new-attempt')
    await settle()

    pending.resolve({ attempt: { ...oldAttempt, status }, paymentUrl: 'https://example.test/old-order', created: false })
    await settle()
    expect(text(root)).toContain('SC-NEW')
    expect(assign).not.toHaveBeenCalled()
    expect(pay).toHaveBeenCalledOnce()
  })

  it.each(['before', 'after'] as const)('rejects checkout when a different tab changed the cart %s the quote', async when => {
    const changeInOtherTab = () => saved.set('shoe-commerce:cart:v2:owner', JSON.stringify({ owner: 'owner', items: [] }))
    await mount()
    if (when === 'before') changeInOtherTab()
    await click('Check price & availability')
    if (when === 'after') changeInOtherTab()
    await click('Confirm total & create order')
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(text(root)).toContain(t('Checkout or cart changed in another tab. Review the current cart before trying again.'))
  })

  it('blocks a new order from stale in-memory items after the persisted cart was removed', async () => {
    await mount()
    saved.delete('shoe-commerce:cart:v2:owner')
    await click('Check price & availability')
    await click('Confirm total & create order')
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(text(root)).toContain(t('Checkout or cart changed in another tab. Review the current cart before trying again.'))
  })
})

describe('promotion campaigns', () => {
  const asOf = '2099-01-01T00:00:00Z'
  const usage = { claimed: 0, revoked: 0, reserved: 0, redeemed: 0, released: 0, paidAppliedOrders: 0, discountGranted: 0 }
  function draft(familyId: string, name: string, acquisitionMode: PromotionRule['acquisitionMode']): PromotionRule {
    return { id: familyId + '-draft', familyId, name, acquisitionMode, revisionNumber: 1, status: 'DRAFT',
      layer: acquisitionMode === 'AUTOMATIC' ? 'ITEM' : 'ORDER_AUTOMATIC',
      effectType: acquisitionMode === 'AUTOMATIC' ? 'ITEM_FIXED' : 'ORDER_FIXED',
      fixedAmount: 10000, priority: 1, validFrom: asOf, publiclyDiscoverable: acquisitionMode === 'CLAIMABLE',
      productIds: acquisitionMode === 'AUTOMATIC' ? [A] : [] }
  }
  function campaign(rule: PromotionRule): PromotionCampaign {
    return { familyId: rule.familyId, state: 'DRAFT', asOf, acquisitionMode: rule.acquisitionMode,
      normalizedCode: null, publiclyDiscoverable: rule.publiclyDiscoverable, currentPublished: null,
      drafts: [rule], revisions: [rule], targetProducts: [], usage }
  }

  it('warns about an unsellable target when publishing a saved draft', async () => {
    const rule = draft('items', 'Item campaign', 'AUTOMATIC')
    vi.spyOn(operationsApi, 'promotionCampaigns').mockResolvedValue({ asOf, items: [campaign(rule)] })
    vi.spyOn(operationsApi, 'promotionProducts').mockResolvedValue([
      { id: A, name: 'Unavailable shoe', category: null, publishedVariantCount: 1, minimumAmount: 100000, sellable: false },
    ])
    await mount(promotionsComponent, '/operations/promotions')
    await click('Publish')
    const dialog = find(root, node => node.tag === 'dialog')!
    expect(text(dialog)).toContain('1 targeted products are not currently sellable.')
  })

  it.each([false, true])('refreshes usage after revocation (switch campaign: %s)', async switchCampaign => {
    const original = { ...campaign(draft('original', 'Original campaign', 'CLAIMABLE')),
      usage: { ...usage, claimed: 1 } }
    const other = { ...campaign(draft('other', 'Other campaign', 'CLAIMABLE')), usage: { ...usage, claimed: 7 } }
    const claim: ManagedVoucherClaim = { claimId: 'claimed-id', familyId: 'original', claimedRevisionId: 'original-draft',
      customerId: 'claim-owner', customerLogin: 'claim-owner@example.test', claimStatus: 'CLAIMED', claimedAt: asOf,
      revokedAt: null, reserved: 0, redeemed: 0, released: 0 }
    const revoked = { ...claim, claimStatus: 'REVOKED' as const, revokedAt: asOf }
    const response = deferred<typeof revoked>()
    let revokedOnServer = false
    vi.spyOn(operationsApi, 'promotionCampaigns').mockResolvedValue({ asOf, items: [original, other] })
    vi.spyOn(operationsApi, 'promotionProducts').mockResolvedValue([])
    const refresh = vi.spyOn(operationsApi, 'promotionCampaign')
      .mockResolvedValue({ ...original, usage: { ...usage, revoked: 1 } })
    const claims = vi.spyOn(operationsApi, 'promotionClaims').mockImplementation(async family => ({
      items: family === 'original' ? [revokedOnServer ? revoked : claim] : [], hasNext: false, page: 0, size: 20,
    }))
    vi.spyOn(operationsApi, 'revokeVoucherClaim').mockReturnValue(response.promise)
    await mount(promotionsComponent, '/operations/promotions')

    const claimCount = () => {
      const usageLedger = find(root, node => node.props.class === 'usage-ledger')!
      const label = find(usageLedger, node => node.tag === 'dt' && text(node) === 'Claims')!
      return text(find(label.parent!, node => node.tag === 'dd')!)
    }
    const selectCampaign = async (name: string) => {
      const button = find(root, node => node.tag === 'button' && text(node).startsWith(name))!
      ;(button.props.onClick as () => void)()
      await settle()
    }

    expect(claimCount()).toBe('1')
    await click('Revoke')
    const dialog = find(root, node => node.props['aria-labelledby'] === 'revoke-dialog-title')!
    const confirm = find(dialog, node => node.tag === 'button' && text(node) === 'Revoke')!
    ;(confirm.props.onClick as () => void)()
    if (switchCampaign) {
      await selectCampaign('Other campaign')
      const publish = find(root, node => node.tag === 'button' && text(node) === 'Publish')!
      expect(publish.props.disabled).toBe(true)
      ;(publish.props.onClick as () => void)()
      await settle()
      expect(find(root, node => node.props['aria-labelledby'] === 'promotion-dialog-title')).toBeUndefined()
    }
    revokedOnServer = true
    response.resolve(revoked)
    await settle()

    expect(refresh).toHaveBeenCalledExactlyOnceWith('original')
    if (switchCampaign) {
      expect(claimCount()).toBe('7')
      expect(find(root, node => node.tag === 'button' && text(node) === 'Publish')?.props.disabled).toBe(false)
      expect(claims.mock.calls.map(([family]) => family)).toEqual(['original', 'other'])
      await selectCampaign('Original campaign')
    } else {
      expect(claims.mock.calls.map(([family]) => family)).toEqual(['original', 'original'])
    }
    expect(claimCount()).toBe('0')
    const claimLedger = find(root, node => node.props.class === 'claim-ledger')!
    expect(text(claimLedger)).toContain('REVOKED')
  })

  it('keeps a late claim result out of the selected campaign ledger', async () => {
    const old = deferred<{ items: ManagedVoucherClaim[]; hasNext: boolean; page: number; size: number }>()
    const claim = (familyId: string): ManagedVoucherClaim => ({ claimId: familyId + '-claim', familyId,
      claimedRevisionId: familyId + '-draft', customerId: familyId + '-customer', customerLogin: familyId + '@example.test',
      claimStatus: 'CLAIMED', claimedAt: asOf, revokedAt: null, reserved: 0, redeemed: 0, released: 0 })
    vi.spyOn(operationsApi, 'promotionCampaigns').mockResolvedValue({ asOf, items: [
      campaign(draft('older', 'Older campaign', 'CLAIMABLE')), campaign(draft('current', 'Current campaign', 'CLAIMABLE')),
    ] })
    vi.spyOn(operationsApi, 'promotionProducts').mockResolvedValue([])
    vi.spyOn(operationsApi, 'promotionClaims').mockImplementation(familyId =>
      familyId === 'older' ? old.promise : Promise.resolve({ items: [claim('current')], hasNext: false, page: 0, size: 20 }))
    await mount(promotionsComponent, '/operations/promotions')
    const nextCampaign = find(root, node => node.tag === 'button' && text(node).startsWith('Current campaign'))!
    ;(nextCampaign.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('current@example.test')
    old.resolve({ items: [claim('older')], hasNext: false, page: 0, size: 20 })
    await settle()
    expect(text(root)).toContain('current@example.test')
    expect(text(root)).not.toContain('older@example.test')
  })
})

describe('POS scan', () => {
  it('preserves the pair and entered tender after typing and submitting a rejected barcode', async () => {
    vi.stubGlobal('Document', class {})
    vi.stubGlobal('ShadowRoot', class {})
    const register = { id: 'register', code: 'R1', locationId: 'shop', locationCode: 'SHOP',
      locationName: 'Shop floor', branchId: 'branch' }
    vi.spyOn(operationsApi, 'posRegisters').mockResolvedValue([register])
    vi.spyOn(operationsApi, 'currentPosShift').mockResolvedValue({ id: 'shift', register, status: 'OPEN',
      openedAt: '2099-01-01T00:00:00Z', expectedCash: 0, currency: 'VND' })
    const barcode = vi.spyOn(operationsApi, 'posBarcode').mockResolvedValueOnce({
      id: A, productName: 'Metro Runner', sku: 'RUN-42', size: '42', color: 'White',
      lifecycleState: 'PUBLISHED', saleState: 'SELLABLE', priceVersionId: 'price', amount: 150000,
      currency: 'VND', onHand: 2, reserved: 0, available: 2, registerId: register.id,
      registerCode: register.code, locationId: register.locationId, locationCode: register.locationCode,
      locationName: register.locationName,
    }).mockRejectedValueOnce(new ApiError(404, 'POS_BARCODE_NOT_FOUND', 'Pair unavailable'))

    await mount(posComponent, '/operations/pos')
    const scan = find(root, node => node.props.id === 'pos-lookup')!
    const form = find(root, node => node.props.class === 'sku-search')!
    async function submitBarcode(value: string) {
      ;(scan.props['onUpdate:modelValue'] as (value: string) => void)(value)
      ;(scan.props.onInput as () => void)()
      ;(form.props.onSubmit as (event: unknown) => void)({ preventDefault() {} })
      await settle()
    }

    await submitBarcode('valid-code')
    await click('Exact amount')
    const saleButton = find(root, node => node.tag === 'button' && text(node) === t('Complete cash sale'))!
    expect(saleButton.props.disabled).toBe(false)
    await submitBarcode('unknown-code')
    expect(barcode).toHaveBeenLastCalledWith('shift', 'unknown-code')
    expect(text(root)).toContain('RUN-42')
    expect(find(root, node => node.props.role === 'alert')).toBeDefined()
    expect(saleButton.props.disabled).toBe(false)
    expect(find(root, node => node.props.id === 'cash-status')?.props['data-status']).toBe('ready')
  })
})

describe('district request ownership', () => {
  const provinces: GeoReference[] = [{ code: 'A', label: 'Province A' }, { code: 'B', label: 'Province B' }]

  it('keeps cart districts from the newest selected province', async () => {
    const oldRequest = deferred<GeoReference[]>(), currentRequest = deferred<GeoReference[]>()
    vi.spyOn(api, 'provinces').mockResolvedValue(provinces)
    vi.spyOn(api, 'districts').mockImplementation(code => code === 'A' ? oldRequest.promise : currentRequest.promise)
    await mount()
    ;(find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
    await settle()
    const province = find(root, target => target.props.id === 'delivery-province')!
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'A' } }); await settle()
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'B' } }); await settle()

    currentRequest.resolve([{ code: 'B-1', label: 'District B' }]); await settle()
    expect(text(root)).toContain('District B')
    oldRequest.resolve([{ code: 'A-1', label: 'District A' }]); await settle()
    expect(text(root)).toContain('District B')
    expect(text(root)).not.toContain('District A')
  })

  it('restores the source district after loading the options for a shipping revision', async () => {
    vi.stubGlobal('Document', class {})
    vi.stubGlobal('ShadowRoot', class {})
    vi.stubGlobal('window', { ...window, scrollTo: vi.fn() })
    const districts = deferred<GeoReference[]>()
    const rule = { id: 'rule-a', familyId: 'family-a', revisionNumber: 1, status: 'PUBLISHED' as const,
      originScope: 'GLOBAL' as const, provinceCode: 'A', districtCode: 'A-1', zoneCode: 'LOCAL_CORE' as const,
      feeAmount: 30000, priority: 1, validFrom: '2099-01-01T00:00:00Z' }
    vi.spyOn(operationsApi, 'shippingRules').mockResolvedValue([rule])
    vi.spyOn(operationsApi, 'shippingLocations').mockResolvedValue([])
    vi.spyOn(api, 'provinces').mockResolvedValue(provinces)
    vi.spyOn(api, 'districts').mockReturnValue(districts.promise)
    const create = vi.spyOn(operationsApi, 'createShippingRule').mockResolvedValue({ ...rule, status: 'DRAFT' })
    await mount(shippingRulesComponent, '/operations/shipping')
    await click('Create new revision')
    const form = find(root, node => node.tag === 'form' && node.props.class === 'report-controls')!
    const submit = () => (form.props.onSubmit as (event: unknown) => void)({ preventDefault() {} })
    submit()
    expect(create).not.toHaveBeenCalled()
    districts.resolve([{ code: 'A-1', label: 'District A' }])
    await settle()
    submit()
    await settle()
    expect(create).toHaveBeenCalledWith(expect.objectContaining({ familyId: 'family-a', revisionNumber: 2,
      provinceCode: 'A', districtCode: 'A-1' }))
  })

  it('keeps Shipping Rules loading and error state owned by the newest province request', async () => {
    const oldRequest = deferred<GeoReference[]>(), currentRequest = deferred<GeoReference[]>()
    vi.spyOn(operationsApi, 'shippingRules').mockResolvedValue([])
    vi.spyOn(api, 'provinces').mockResolvedValue(provinces)
    vi.spyOn(operationsApi, 'shippingLocations').mockResolvedValue([])
    vi.spyOn(api, 'districts').mockImplementation(code => code === 'A' ? oldRequest.promise : currentRequest.promise)
    await mount(shippingRulesComponent, '/operations/shipping')
    const provinceLabel = find(root, target => target.tag === 'label' && text(target).startsWith(t('Province / city')))!
    const districtLabel = find(root, target => target.tag === 'label' && text(target).startsWith(t('Delivery area')))!
    const province = find(provinceLabel, target => target.tag === 'select')!
    const district = find(districtLabel, target => target.tag === 'select')!
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'A' } }); await settle()
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'B' } }); await settle()

    oldRequest.reject(new Error('Old district failure')); await settle()
    expect(district.props.disabled).toBe(true)
    expect(text(root)).not.toContain('Old district failure')
    currentRequest.resolve([{ code: 'B-1', label: 'District B' }]); await settle()
    expect(text(root)).toContain('District B')
    expect(district.props.disabled).toBe(false)
  })
})

describe('product presentation rendering', () => {
  it('renders compact copy only on the card that has published presentation', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([
      {
        id: A, name: 'Court Classic', category: 'Court', collection: 'Court Originals', featured: false,
        newArrival: false, campaignEligible: false, merchandisingRank: 1, heroImage: null, primaryImage: null,
        variantCount: 4, availableVariantCount: 3, fromAmount: 1490000,
        presentation: { summary: { vi: 'Bản Court', en: 'Court evidence' } },
        evidence: null, fitSummary: null,
      },
      {
        id: B, name: 'Court High', category: 'Court', collection: 'Court Originals', featured: false,
        newArrival: false, campaignEligible: false, merchandisingRank: 2, heroImage: null, primaryImage: null,
        variantCount: 4, availableVariantCount: 3, fromAmount: 1690000, presentation: null,
        evidence: null, fitSummary: null,
      },
    ])
    await mount(catalogComponent, '/')

    const summaries: Node[] = []
    const collect = (target: Node) => {
      if (String(target.props.class).includes('product-presentation-summary')) summaries.push(target)
      target.children.forEach(collect)
    }
    collect(root)
    expect(summaries).toHaveLength(1)
    expect(summaries[0].props.class).toContain('compact')
    expect(text(summaries[0])).toBe('Court evidence')
  })

  it('places full PDP presentation after the purchase decision and omits the null state', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct, presentation: { summary: { vi: 'Bằng chứng VI', en: 'Published evidence' } },
    })
    await mount(productComponent, '/products/fit-product')

    const order: Node[] = []
    const collect = (target: Node) => { order.push(target); target.children.forEach(collect) }
    collect(root)
    const decision = find(root, target => String(target.props.class).includes('product-decision'))!
    const purchase = find(root, target => text(target) === t('Choose a size to add'))!
    const summary = find(root, target => String(target.props.class).includes('product-presentation-summary'))!
    expect(text(summary)).toBe('Published evidence')
    expect(order.indexOf(summary)).toBeGreaterThan(order.indexOf(decision))
    expect(order.indexOf(summary)).toBeGreaterThan(order.indexOf(purchase))

    vi.mocked(api.product).mockResolvedValue({ ...fitProduct, presentation: null })
    app.unmount()
    await mount(productComponent, '/products/fit-product')
    expect(find(root, target => String(target.props.class).includes('product-presentation-summary'))).toBeUndefined()
  })
})

describe('fitting product-detail interaction', () => {
  it('returns to the originating discovery context', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?q=white%20running')

    const back = find(root, target => String(target.props.class).includes('back-link'))!
    expect(text(back)).toBe('Back to results')
    expect(decodeURIComponent(String(back.props.href)).replaceAll('+', ' ')).toBe('/?q=white running#catalog-heading')
  })

  it('uses the full catalog as the fallback from a directly opened product', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')

    const back = find(root, target => String(target.props.class).includes('back-link'))!
    expect(text(back)).toBe('All products')
    expect(String(back.props.href)).toBe('/?view=all#catalog-heading')
  })

  it('places concise product and fit evidence in the decision area without repeating selection instructions', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      evidence: { intendedUse: 'ROAD_RUNNING', primarySurface: 'ROAD_TRACK', upperConstruction: 'MESH_TEXTILE', cutProfile: 'LOW_TOP', primarySoleProfile: 'FLEX_GROOVED' },
    })
    await mount(productComponent, '/products/fit-product')

    const decision = find(root, target => String(target.props.class).includes('product-decision-panel'))!
    expect(text(decision)).toContain('Mesh upper for road and track running.')
    expect(text(decision)).toContain('True to size · Regular')
    const media = find(root, target => String(target.props.class).includes('product-detail-figure'))!
    expect(text(media)).toContain('Illustrative product view. Your color and size selection below is what applies to the cart.')
    await click('Chalk')
    expect(text(decision)).toContain('Not sure about size?')
    const addPanel = find(decision, target => String(target.props.class).includes('product-add-panel'))!
    expect(find(addPanel, target => String(target.props.class).includes('selection-required'))).toBeUndefined()
  })

  it.each([
    ['media only', { media: twoMedia, fitGuidance: null }, true, false],
    ['fit only', { media: [], fitGuidance }, false, true],
    ['neither', { media: [], fitGuidance: null }, false, false],
    ['both', { media: twoMedia, fitGuidance }, true, true],
  ])('renders %s without empty evidence sections', async (_label, evidence, hasGallery, hasGuide) => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, ...evidence })
    await mount(productComponent, '/products/fit-product')

    expect(Boolean(find(root, target => String(target.props.class).includes('product-media-picker')))).toBe(hasGallery)
    expect(Boolean(find(root, target => target.tag === 'details' && String(target.props.class).includes('product-fit-evidence')))).toBe(hasGuide)
    expect(text(root)).not.toContain('N/A')
  })

  it.each(['en', 'vi-VN'] as const)('shows price before selection and explains the locked purchase action in %s', async language => {
    setLocale(language)
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      pricing: { state: 'RANGE', minimumAmount: 1111000, maximumAmount: 1333000, currency: 'VND' },
    })
    await mount(productComponent, '/products/fit-product')

    expect(text(root)).toContain(`${formatVnd(1111000)} – ${formatVnd(1333000)}`)
    expect(text(root)).toContain(t('Size and fit guide'))
    expect(find(root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Chalk'))).toBeDefined()
    expect(find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    const locked = find(root, target => target.tag === 'button' && text(target) === t('Choose a size to add'))
    expect(locked).toBeDefined()
    expect(locked!.props.disabled).toBe(true)
  })

  it.each(['en', 'vi-VN'] as const)('uses generic localized gallery navigation in %s', async language => {
    setLocale(language)
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, media: [
      twoMedia[0], { ...twoMedia[1], alt: 'Side profile on foot' },
    ] })
    await mount(productComponent, '/products/fit-product')

    const controls = find(root, target => String(target.props.class).includes('product-media-picker'))!
    expect(controls.props['aria-label']).toBe(t('Product images'))
    const thumbnails = controls.children.filter(target => target.tag === 'button')
    expect(thumbnails.map(button => button.props['aria-label'])).toEqual([
      t('Show image {position} of {total}', { position: 1, total: 2 }),
      t('Show image {position} of {total}', { position: 2, total: 2 }),
    ])
    ;(thumbnails[1].props.onClick as () => void)()
    await settle()
    const mainImage = find(root, target => target.tag === 'img' && String(target.props.width) === '1456')!
    expect(mainImage.props.src).toBe('/products/court-hero.png')
    expect(mainImage.props.alt).toBe('Side profile on foot')
    expect(thumbnails[0].children[0].props.loading).toBe('lazy')
  })

  it('shows an honest placeholder if the selected product image fails', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, media: twoMedia })
    await mount(productComponent, '/products/fit-product')
    const mainImage = find(root, target => target.tag === 'img' && String(target.props.width) === '1456')!

    expect(mainImage.props.onError).toBeTypeOf('function')
    ;(mainImage.props.onError as () => void)()
    await settle()
    expect(mainImage.props.src).toBe('/products/placeholder.svg')
    expect(mainImage.props.alt).toBe(t('No product image available'))
    ;(mainImage.props.onError as () => void)()
    await settle()
    expect(mainImage.props.src).toBe('/products/placeholder.svg')
  })

  it('enables the purchase action only after an explicit size choice', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')

    const size = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('41'))!
    ;(size.props.onClick as () => void)()
    await settle()

    expect(size.props['aria-pressed']).toBe(true)
    const add = find(root, target => target.tag === 'button' && text(target) === t('Add to cart'))
    expect(add).toBeDefined()
    expect(add!.props.disabled).not.toBe(true)
    expect(text(size)).toContain(t('Selected'))
  })

  it('keeps a mobile purchase action visible and sends an unselected shopper to size choices', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    const stickyAction = find(root, target => String(target.props.class).includes('mobile-purchase-action'))!

    expect(text(stickyAction)).toContain(t('Choose a size'))
    ;(stickyAction.props.onClick as () => void)()
    await settle()
    expect(find(root, target => target.props.id === 'variant-heading')!.focus).toHaveBeenCalled()
    await click('Chalk')
    const size = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('41'))!
    ;(size.props.onClick as () => void)()
    await settle()
    expect(text(stickyAction)).toContain(t('Add to cart'))
    ;(stickyAction.props.onClick as () => void)()
    await settle()
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe('chalk-41')
  })

  it('keeps a valid deep-linked variant selected', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=chalk-40')

    const selectedSize = find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)
    expect(selectedSize).toBeDefined()
    expect(text(selectedSize!)).toContain('40')
    expect(find(root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Chalk'))).toBeDefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Add to cart'))?.props.disabled).not.toBe(true)
  })

  it('reapplies a changed variant deep link without refetching the same product', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const router = await mount(productComponent, '/products/fit-product?variant=chalk-40')

    await router.replace('/products/fit-product?variant=ink-40')
    await settle()

    const selectedSize = find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)!
    expect(text(selectedSize)).toContain(t('Requested · Unavailable'))
    expect(find(root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Ink'))).toBeDefined()
    expect(api.product).toHaveBeenCalledOnce()
  })

  it('opens and focuses the fit guide from the size decision', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')

    const control = find(root, target => text(target) === t('View the size and fit guide'))!
    expect(control.tag).toBe('button')
    ;(control.props.onClick as () => void)()
    await settle()

    const guide = find(root, target => target.props.id === 'size-and-fit')! as Node & { open?: boolean }
    const summary = find(guide, target => target.tag === 'summary')!
    expect(guide.open).toBe(true)
    expect(summary.focus).toHaveBeenCalled()
  })

  it('keeps an unavailable deep-linked size explicit without offering purchase', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=ink-40')

    const selectedSize = find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)!
    expect(text(selectedSize)).toContain(t('Requested · Unavailable'))
    expect(text(root)).toContain(t('Available in {color}', { color: t('Chalk') }))
    expect(find(root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
  })

  it('does not turn an invalid deep link into a default selection', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=not-a-variant')

    expect(find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Choose a color first'))?.props.disabled).toBe(true)
  })

  it('preserves the requested size but clears a stale variant when color changes', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=chalk-40')

    await click('Ink')

    const requested = find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)!
    expect(text(requested)).toContain('40')
    expect(text(requested)).toContain(t('Requested · Unavailable'))
    expect(find(root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
    expect(text(root)).toContain(t('Available in {color}', { color: t('Chalk') }))
  })

  it('ignores a late product response from the previous route', async () => {
    let resolveOld!: (value: ProductDetail) => void
    let resolveNew!: (value: ProductDetail) => void
    vi.spyOn(api, 'product')
      .mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
      .mockImplementationOnce(() => new Promise(resolve => { resolveNew = resolve }))
    const router = await mount(productComponent, '/products/old')

    await router.push('/products/new'); await settle()
    resolveNew({ ...fitProduct, id: 'new', name: 'New Shoe' }); await settle()
    resolveOld({ ...fitProduct, id: 'old', name: 'Old Shoe' }); await settle()

    expect(api.product).toHaveBeenNthCalledWith(1, 'old')
    expect(api.product).toHaveBeenNthCalledWith(2, 'new')
    expect(text(root)).toContain('New Shoe')
    expect(text(root)).not.toContain('Old Shoe')
  })

  it('resets gallery selection to the new product first image across route changes', async () => {
    vi.spyOn(api, 'product')
      .mockResolvedValueOnce({ ...fitProduct, id: 'old', media: twoMedia })
      .mockResolvedValueOnce({ ...fitProduct, id: 'new', name: 'New Shoe', media: [
        { url: '/products/new-primary.png', position: 0, alt: 'New Shoe' },
        { url: '/products/new-hero.png', position: 1, alt: 'New Shoe' },
      ] })
    const router = await mount(productComponent, '/products/old')
    const oldPicker = find(root, target => String(target.props.class).includes('product-media-picker'))!
    ;(oldPicker.children.filter(target => target.tag === 'button')[1].props.onClick as () => void)()
    await settle()

    await router.push('/products/new'); await settle()
    const mainImage = find(root, target => target.tag === 'img' && String(target.props.width) === '1456')!
    expect(mainImage.props.src).toBe('/products/new-primary.png')
  })

  async function openFitChooser() {
    const entry = find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))
    expect(entry).toBeDefined()
    ;(entry!.props.onClick as () => void)()
    await settle()
  }
  async function chooseFitMethod(label: string) {
    const button = find(root, target => target.tag === 'button' && text(target).startsWith(t(label)))
    expect(button, label).toBeDefined()
    ;(button!.props.onClick as () => void)()
    await settle()
  }
  async function openPhotoPicker() {
    await openFitChooser()
    await chooseFitMethod('Measure with a photo')
  }
  async function openQuickGuidance(size: string, perception: 'TIGHT' | 'ABOUT_RIGHT' | 'LOOSE') {
    await openFitChooser()
    await chooseFitMethod('I know my usual size')
    const sizeSelect = find(root, target => target.props.id === 'fit-usual-size')!
    ;(sizeSelect.props.onChange as (event: unknown) => void)({ target: { value: size } })
    const feeling = find(root, target => target.tag === 'input' && target.props.value === perception)!
    ;(feeling.props.onChange as () => void)()
    await settle()
    await click('Show my starting point')
  }
  async function chooseImage(type = 'image/png') {
    const upload = find(root, target => target.tag === 'input' && target.props.id === 'fit-photo-input')
    expect(upload).toBeDefined()
    ;(upload!.props.onChange as (event: Event) => void)({ target: { files: [new Blob(['image'], { type }) as File] } } as unknown as Event)
    await settle()
  }

  it.each([
    ['TIGHT', 'tight'],
    ['ABOUT_RIGHT', 'about right'],
    ['LOOSE', 'loose'],
  ] as const)('uses real Product evidence for %s quick guidance without adjusting the size', async (perception, feeling) => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await openQuickGuidance('40', perception)

    expect(text(root)).toContain('Start with EU 40')
    expect(text(root)).toContain(`Your usual EU 40 feels ${feeling}.`)
    expect(text(root)).toContain(t('True to size'))
    expect(text(root)).toContain(t('Regular'))
    expect(text(root)).toContain(t('This is a starting point, not an automatic size adjustment.'))
    expect(text(root)).not.toContain('EU 41')
    expect(find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    expect(cart.items).toHaveLength(0)

    await click('Apply EU {size}'.replace('{size}', '40'))
    expect(text(root)).toContain('Size 40 · Chalk')
    expect(cart.items).toHaveLength(0)
  })

  it.each(['en', 'vi-VN'] as const)('distinguishes the usual size, reference starting point, and applied size in %s', async language => {
    setLocale(language)
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')
    await openQuickGuidance('40', 'ABOUT_RIGHT')

    expect(text(root)).toContain(t('Your usual size'))
    expect(text(root)).toContain(t('Reference starting point'))
    expect(text(root)).not.toContain(t('Selected size'))
    const apply = find(root, target => target.tag === 'button' && text(target) === t('Apply EU {size}', { size: '40' }))!
    ;(apply.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain(t('Selected size'))
    expect(text(root)).toContain('EU 40')
    expect(cart.items).toHaveLength(0)
  })

  it('keeps an unavailable usual size explicit and offers only real available colors', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=ink-40')
    await openQuickGuidance('40', 'ABOUT_RIGHT')

    expect(text(root)).toContain(t('This size is unavailable in the selected color.'))
    expect(text(root)).toContain(t('Available in another color:'))
    expect(text(root)).toContain(t('Chalk'))
    expect(text(root)).not.toContain(t('White'))
    expect(find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true && text(target).includes('40'))).toBeDefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
  })

  it('moves focus into the progressive flow and returns it to the entry control on close', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    const entry = find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!
    ;(entry.props.onClick as () => void)()
    await settle()
    expect(find(root, target => target.props.id === 'fit-panel-heading')!.focus).toHaveBeenCalled()

    await chooseFitMethod('I know my usual size')
    expect(find(root, target => target.props.id === 'fit-step-heading')!.focus).toHaveBeenCalled()
    await click('Close')
    expect(find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!.focus).toHaveBeenCalled()
  })

  it('supports drop validation and photo preview without submitting automatically', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const analyze = vi.spyOn(api, 'fitAnalysis')
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    const zone = find(root, target => target.props.class === 'fit-drop-zone')!
    const drop = zone.props.onDrop as (event: unknown) => void
    drop({ preventDefault() {}, dataTransfer: { files: [{ type: 'image/png', size: 6 * 1024 * 1024 }] } })
    await settle()
    expect(text(root)).toContain(t('Only PNG or JPEG images up to 5 MB are accepted.'))
    drop({ preventDefault() {}, dataTransfer: { files: [new Blob(['image'], { type: 'image/png' })] } })
    await settle()
    expect(text(root)).toContain(t('Use this photo'))
    expect(analyze).not.toHaveBeenCalled()
  })

  it('keeps fit, selected color, and cart decisions explicit through a successful recommendation', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    let resolveAnalysis!: (analysis: FitAnalysis) => void
    vi.spyOn(api, 'fitAnalysis').mockImplementation(() => new Promise(resolve => { resolveAnalysis = resolve }))
    await mount(productComponent, '/products/fit-product?variant=ink-40')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    expect(text(root)).toContain(t('Analyzing measurement…'))
    resolveAnalysis(fitSuccess)
    await settle()

    expect(vi.mocked(api.fitAnalysis).mock.calls[0].slice(0, 3)).toEqual(['fit-product', expect.anything(), 'Ink'])
    expect(text(root)).toContain('EU 40')
    expect(text(root)).toContain(t('Good photo quality'))
    expect(text(root)).toContain(t('Choose EU {size} instead', { size: '41' }))
    expect(text(root)).toContain(t('Recommended size is unavailable in the selected color.'))
    expect(cart.items).toHaveLength(0)

    const chooseChalk = find(root, target => target.tag === 'button' && text(target) === t('Choose {color}', { color: t('Chalk') }))
    expect(chooseChalk).toBeDefined()
    ;(chooseChalk!.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('Size 40 · Chalk')
    expect(text(root)).not.toContain(t('Recommended size is unavailable in the selected color.'))

    const selectRecommended = find(root, target => target.tag === 'button' && text(target) === t('Select EU {size}', { size: '40' }))
    ;(selectRecommended!.props.onClick as () => void)()
    await settle()
    expect(cart.items).toHaveLength(0)
    await click('Add to cart')
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe('chalk-40')

    const manualSize = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('41'))
    expect(manualSize).toBeDefined()
    ;(manualSize!.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('Size 41 · Chalk')
    expect(cart.items).toHaveLength(1)

    await click('Ink')
    await (find(root, target => target.tag === 'button' && text(target) === t('Select EU {size}', { size: '40' }))!.props.onClick as () => void)()
    await settle()
    const selectionPanel = find(root, target => target.props.class === 'selection-panel')!
    expect(find(selectionPanel, target => String(target.props.class).includes('fit-selection-notice'))).toBeDefined()
    expect(find(selectionPanel, target => target.props.class === 'option-recovery')).toBeDefined()
  })

  it('does not show a photo result after the customer closes the pending analysis', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const request = deferred<FitAnalysis>()
    vi.spyOn(api, 'fitAnalysis').mockReturnValue(request.promise)
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    await click('Close')

    request.resolve(fitSuccess)
    await settle()
    expect(text(root)).toContain(t('Find my size'))
    expect(text(root)).not.toContain(t('Your suggested size'))
    expect(find(root, target => target.props.id === 'fit-step-heading')).toBeUndefined()
  })

  it('keeps photo quality in collapsed details and the sizing caveat visible', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue({ ...fitSuccess, analysisConfidence: 'MEDIUM' })
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')

    const details = find(root, target => target.tag === 'details' && target.props.class === 'fit-photo-details')!
    expect(details.props.open).toBeUndefined()
    expect(text(details)).toContain(t('About this estimate'))
    expect(text(details)).toContain(t('Usable photo quality'))
    expect(text(root)).toContain(t('Photo-based estimate. Fit may vary.'))
    expect(text(root)).not.toContain('%')
  })

  it('does not select a Fit Assistant result until the customer accepts it', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue(fitSuccess)
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')

    expect(find(root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Choose a size to add'))?.props.disabled).toBe(true)

    const accept = find(root, target => target.tag === 'button' && text(target).startsWith('Select EU'))!
    ;(accept.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('Size 40 · Chalk')
    expect(find(root, target => target.tag === 'button' && text(target) === t('Add to cart'))?.props.disabled).not.toBe(true)
  })

  it('rejects an invalid image locally', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis')
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage('image/gif')
    expect(text(root)).toContain(t('Only PNG or JPEG images up to 5 MB are accepted.'))
    expect(api.fitAnalysis).not.toHaveBeenCalled()
  })

  it.each([
    'REFERENCE_NOT_FOUND', 'REFERENCE_CLIPPED', 'EXCESSIVE_PERSPECTIVE', 'IMAGE_TOO_BLURRY',
    'FOOT_NOT_FOUND', 'FOOT_PARTIAL', 'IMPLAUSIBLE_MEASUREMENT', 'ANALYSIS_INSUFFICIENT',
  ])('keeps RETAKE %s non-selectable with retry and quick-guidance recovery', async retakeReason => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue({ status: 'RETAKE', retakeReason, availableColors: [] })
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    expect(text(root)).toContain(t('Try a clearer photo'))
    expect(text(root)).toContain(t('Retake photo'))
    expect(text(root)).toContain(t('Use my usual size instead'))
    expect(text(root)).not.toContain('Select EU')
    await click('Use my usual size instead')
    expect(text(root)).toContain(t('What EU size do you usually wear?'))
  })

  it('explains out-of-range measurements honestly without asking to retake a clearer photo', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue({ status: 'RETAKE', retakeReason: 'FIT_PROFILE_OUT_OF_RANGE', availableColors: [] })
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    expect(text(root)).toContain(t('Measurement outside this model profile'))
    expect(text(root)).not.toContain(t('Try a clearer photo'))
    expect(text(root)).toContain(t('Use my usual size instead'))
    expect(text(root)).toContain(t('Retake photo'))
    expect(text(root)).not.toContain('Select EU')
  })

  it('does not offer a generic fitting flow for a product without a complete profile', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, fitSupported: false })
    await mount(productComponent, '/products/fit-product')
    expect(text(root)).toContain(t('This shoe model does not have a supported fit profile yet.'))
    expect(find(root, target => target.tag === 'button' && text(target) === t('Find my size'))).toBeUndefined()
  })
})

describe('global storefront customer experience fixes', () => {
  it('renders productName instead of raw SKU in CommerceItems when provided', async () => {
    const namedOrder = {
      ...order,
      id: 'named-order',
      orderReference: 'SC-NAMED1',
      locationName: 'Sales floor',
      locationCode: 'FLOOR',
      itemCount: 1,
      currency: 'VND',
      deliveryFeeAmount: 0,
      merchandiseAmount: 1290000,
      merchandiseDiscountAmount: 0,
      shippingDiscountAmount: 0,
      adjustments: [],
      fulfillmentType: 'PICKUP',
      pickupStatus: 'PENDING_PAYMENT',
      cancellationEligible: false,
      createdAt: '2026-10-01T00:00:00Z',
      items: [{
        id: 'line-1', reservationId: 'res-1', priceVersionId: 'p1', variantId: A,
        sku: 'DEMO-LR-41', size: '41', color: 'Grey / White', locationId: 'location',
        quantity: 1, unitPriceAmount: 1290000, totalAmount: 1290000, productName: 'Lite Runner',
      }],
    } as unknown as Order
    vi.spyOn(api, 'order').mockResolvedValue(namedOrder)
    await mount(orderComponent, '/orders/named-order')
    expect(text(root)).toContain('Lite Runner')
    expect(text(root)).not.toContain('DEMO-LR-41')
  })

  it('allows cancelling an unpaid PENDING_PAYMENT order directly via api.cancelOrder', async () => {
    const unpaidOrder = {
      ...order,
      id: 'unpaid-1',
      orderReference: 'SC-UNPAID1',
      locationName: 'Sales floor',
      locationCode: 'FLOOR',
      itemCount: 1,
      currency: 'VND',
      deliveryFeeAmount: 0,
      merchandiseAmount: 1290000,
      merchandiseDiscountAmount: 0,
      shippingDiscountAmount: 0,
      adjustments: [],
      fulfillmentType: 'PICKUP',
      status: 'PENDING_PAYMENT',
      pickupStatus: 'PENDING_PAYMENT',
      cancellationEligible: false,
      createdAt: '2026-10-01T00:00:00Z',
    } as unknown as Order
    const cancelledOrder = { ...unpaidOrder, status: 'CANCELLED', pickupStatus: 'CANCELLED' } as unknown as Order
    vi.spyOn(api, 'order').mockResolvedValueOnce(unpaidOrder).mockResolvedValueOnce(cancelledOrder)
    const cancelSpy = vi.spyOn(api, 'cancelOrder').mockResolvedValue(cancelledOrder)

    await mount(orderComponent, '/orders/unpaid-1')
    expect(find(root, target => target.tag === 'button' && text(target) === t('Cancel unpaid order'))).toBeDefined()
    await click('Cancel unpaid order')
    expect(text(root)).toContain(t('Cancel unpaid order {reference}?', { reference: 'SC-UNPAID1' }))
    await click('Yes, cancel order')
    expect(cancelSpy).toHaveBeenCalledWith('unpaid-1')
    expect(text(root)).toContain(t('Order cancelled'))
  })

  it.each(['CANCEL', 'RETRY_VOID'] as const)('resumes a saved refund confirmation with its %s command key', async action => {
    const paid = {
      ...order, id: 'refund-order', locationName: 'Sales floor', itemCount: 1, currency: 'VND',
      fulfillmentType: 'PICKUP', status: 'PAID', pickupStatus: 'READY_FOR_PICKUP',
      cancellationEligible: true, createdAt: '2026-10-01T00:00:00Z',
    } as Order
    const processing = { ...paid, status: 'CANCELLED', pickupStatus: 'CANCELLATION_PROCESSING',
      cancellationEligible: false, financialVoidStatus: 'PROCESSING' } as Order
    const first = action === 'CANCEL' ? paid : { ...processing, financialVoidStatus: 'FAILED_RETRYABLE' } as Order
    vi.spyOn(api, 'order').mockResolvedValueOnce(first).mockResolvedValueOnce(processing).mockResolvedValueOnce(processing)
      .mockResolvedValue({ ...processing, financialVoidStatus: 'SUCCEEDED' })
    const cancel = vi.spyOn(api, 'cancelConfirmed')
    const retry = vi.spyOn(api, 'retryVoid')
    const failure = new ApiError(503, 'CONCURRENCY_RETRY_REQUIRED', 'Contended')
    cancel.mockRejectedValueOnce(failure)
      .mockResolvedValueOnce({ financialVoid: { status: 'PROCESSING' } } as Awaited<ReturnType<typeof api.cancelConfirmed>>)
      .mockResolvedValue({ financialVoid: { status: 'SUCCEEDED' } } as Awaited<ReturnType<typeof api.cancelConfirmed>>)
    retry.mockRejectedValueOnce(failure)
      .mockResolvedValueOnce({ status: 'PROCESSING' } as Awaited<ReturnType<typeof api.retryVoid>>)
      .mockResolvedValue({ status: 'SUCCEEDED' } as Awaited<ReturnType<typeof api.retryVoid>>)
    await mount(orderComponent, '/orders/refund-order')

    if (action === 'CANCEL') {
      await click('Cancel before pickup')
      await click('Yes, cancel order')
    } else {
      await click('Retry VNPAY refund')
      await click('Refresh status')
    }
    await click('Resume refund confirmation')
    await click('Resume refund confirmation')

    const command = action === 'CANCEL' ? cancel : retry
    expect(command).toHaveBeenCalledTimes(3)
    expect(command.mock.calls[1]).toEqual(command.mock.calls[0])
    expect(command.mock.calls[2]).toEqual(command.mock.calls[0])
    expect(action === 'CANCEL' ? retry : cancel).not.toHaveBeenCalled()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Resume refund confirmation'))).toBeUndefined()
  })

  it('preserves guest delivery area across sign-in and consumes the draft once restored', async () => {
    const sessionStore = new Map<string, string>()
    vi.stubGlobal('sessionStorage', {
      getItem: (key: string) => sessionStore.get(key) ?? null,
      setItem: (key: string, value: string) => sessionStore.set(key, value),
      removeItem: (key: string) => sessionStore.delete(key),
    })
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP.HCM' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'Quận 1' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: '26740', label: 'Phường Bến Nghé' }])

    session.account = undefined
    cart.owner = null
    await mount(cartComponent, '/cart')
    await click('Estimate delivery before signing in')
    ;(find(root, target => target.props.id === 'delivery-province')!.props.onChange as (event: unknown) => void)({ target: { value: '79' } })
    await settle()
    ;(find(root, target => target.props.id === 'delivery-district')!.props.onChange as (event: unknown) => void)({ target: { value: '760' } })
    await settle()
    ;(find(root, target => target.props.id === 'delivery-ward')!.props.onChange as (event: unknown) => void)({ target: { value: '26740' } })
    await settle()
    await click('Sign in to see your current total')
    expect(sessionStore.get('shoe-commerce:guest-delivery-area')).toContain('"wardCode":"26740"')
    app.unmount()

    session.account = { accountId: 'owner', login: 'customer', roles: [], permissions: ['ORDER_PLACE'] }
    cart.owner = 'owner'
    await mount(cartComponent, '/cart')
    expect((find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.checked)).toBe(true)
    expect(find(root, target => target.props.id === 'delivery-province')!.props.value).toBe('79')
    expect(find(root, target => target.props.id === 'delivery-district')!.props.value).toBe('760')
    expect(find(root, target => target.props.id === 'delivery-ward')!.props.value).toBe('26740')
    expect(sessionStore.has('shoe-commerce:guest-delivery-area')).toBe(false)
    expect(sessionStore.get('shoe-commerce:delivery-draft:owner')).toContain('"wardCode":"26740"')
    app.unmount()

    await mount(cartComponent, '/cart')
    expect((find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.checked)).toBe(true)
    ;(find(root, target => target.tag === 'input' && target.props.value === 'PICKUP')!.props.onChange as () => void)()
    await settle()
    expect(sessionStore.has('shoe-commerce:delivery-draft:owner')).toBe(false)
    app.unmount()

    await mount(cartComponent, '/cart')
    expect((find(root, target => target.tag === 'input' && target.props.value === 'PICKUP')!.props.checked)).toBe(true)
  })

  it('resolves compound color swatches and renders posed lookbook preview on ProductView', async () => {
    const compoundProduct: ProductDetail = {
      ...fitProduct,
      options: [
        { color: 'White / Black', sizes: fitProduct.options[0].sizes },
        { color: 'Brown Leather', sizes: fitProduct.options[0].sizes },
      ],
    }
    vi.spyOn(api, 'product').mockResolvedValue(compoundProduct)
    await mount(productComponent, '/products/fit-product')

    const swatches = findAll(root, target => String(target.props.class).includes('color-swatch'))
    expect(swatches).toHaveLength(2)
    expect(String((swatches[0].props.style as Record<string, string>).background)).toContain('linear-gradient')
    expect((swatches[1].props.style as Record<string, string>).backgroundColor).toBe('#6c4932')

    const swatchBoard = find(root, target => String(target.props.class).includes('lookbook-swatch-board'))
    expect(swatchBoard).toBeDefined()
    expect(findAll(swatchBoard!, target => String(target.props.class).includes('lookbook-swatch-chip')).length).toBeGreaterThanOrEqual(3)
    expect(find(root, target => target.tag === 'img' && String(target.props.src).includes('/products/outfit-'))).toBeUndefined()
  })

  it('displays EU size range on catalog cards and recognized EU size in search context', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: '44',
      results: [{
        id: 'uh-1', name: 'Urban Hiker', category: 'Trail', collection: 'Trail Series',
        featured: false, newArrival: true, campaignEligible: true, merchandisingRank: 11,
        heroImage: '/products/urban-hiker.png', primaryImage: '/products/urban-hiker.png',
        variantCount: 5, availableVariantCount: 5, fromAmount: 1890000,
        presentation: null, evidence: null, fitSummary: null,
        availableSizes: ['40', '41', '42', '43', '44'],
      }],
      suggestions: [],
      interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false, sizes: ['44'] },
    })

    await mount(catalogComponent, '/?q=44')
    expect(text(root)).toContain('EU 40–44')
    expect(text(root)).toContain('Matched: EU 44')
  })

  it('shows the minimum 12-character password hint on RegisterView', async () => {
    await mount(registerComponent, '/register')
    expect(text(root)).toContain('At least 12 characters.')
  })

  it('renders active promotion badge and discounted price on CatalogView and ProductView', async () => {
    const promo = {
      name: 'Court Weekend', effectType: 'ITEM_PERCENT',
      percentageValue: 10, fixedAmount: null, discountedFromAmount: 1341000,
    }
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([{
      id: 'cc-1', name: 'Court Classic', category: 'Court', collection: 'Court Originals',
      featured: true, newArrival: false, campaignEligible: true, merchandisingRank: 1,
      heroImage: '/products/court-classic.png', primaryImage: '/products/court-classic.png',
      variantCount: 4, availableVariantCount: 3, fromAmount: 1490000,
      presentation: null, evidence: null, fitSummary: null,
      availableSizes: ['39', '40', '41'], activePromotion: promo,
    }])
    await mount(catalogComponent, '/')
    expect(text(root)).toContain('-10%')
    expect(text(root)).toContain('1,341,000')
    expect(text(root)).toContain('1,490,000')
    app.unmount()

    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      pricing: { state: 'SINGLE', minimumAmount: 1490000, maximumAmount: 1490000, currency: 'VND' },
      activePromotion: promo,
    })
    await mount(productComponent, '/products/fit-product')
    expect(text(root)).toContain('1,341,000')
    expect(text(root)).toContain('1,490,000')
    expect(text(root)).toContain('Court Weekend')
  })

  it('renders live free shipping progress bar only when relevant and unlocks when threshold is met in CartView', async () => {
    vi.spyOn(api, 'shippingBenefits').mockResolvedValue({ freeShippingThreshold: 1500000, promotionName: 'Free shipping over 1.5M' })
    cart.items = [{
      productId: 'cc-1', productName: 'Court Classic', variantId: A, sku: 'DEMO-CC-40',
      size: '40', color: 'White / Black', image: null, amount: 1200000, currency: 'VND', quantity: 1,
    }]
    await mount(cartComponent, '/cart')
    expect(text(root)).not.toContain('Add 300,000\u00a0₫ more for free delivery')

    const deliveryRadio = find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!
    ;(deliveryRadio.props.onChange as () => void)()
    await settle()
    expect(text(root)).toContain('Add 300,000\u00a0₫ more for free delivery')
    expect(text(root)).toContain('Browse available offers')
    app.unmount()

    session.account = undefined
    cart.owner = null
    cart.items = [{
      productId: 'cc-1', productName: 'Court Classic', variantId: A, sku: 'DEMO-CC-40',
      size: '40', color: 'White / Black', image: null, amount: 1600000, currency: 'VND', quantity: 1,
    }]
    await mount(cartComponent, '/cart')
    expect(text(root)).toContain('Eligible for free delivery!')
  })

  it('shows discounted preview prices on mobile purchase bar, cart preview, and discounted catalog sort without mutating base quote comparison', async () => {
    const promo = {
      name: 'Court Weekend', effectType: 'ITEM_PERCENT',
      percentageValue: 10, fixedAmount: null, discountedFromAmount: 1341000,
    }
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      id: 'cc-1',
      name: 'Court Classic',
      pricing: { state: 'SINGLE', minimumAmount: 1490000, maximumAmount: 1490000, currency: 'VND' },
      variants: [
        { id: 'cc-40', sku: 'DEMO-CC-40', size: '40', color: 'Chalk', availability: 'AVAILABLE', amount: 1490000 },
      ],
      options: [{ color: 'Chalk', sizes: [{ size: '40', variantId: 'cc-40', sku: 'DEMO-CC-40', availability: 'AVAILABLE', amount: 1490000, availableAlternativeColors: [] }] }],
      activePromotion: promo,
    })
    cart.items = []
    await mount(productComponent, '/products/fit-product?variant=cc-40')
    const sticky = find(root, target => target.props.class === 'mobile-purchase-bar')!
    expect(text(sticky)).toContain('1,341,000')
    expect(text(sticky)).toContain('1,490,000')

    await click('Add to cart')
    expect(cart.items[0].amount).toBe(1490000)
    expect(cart.items[0].previewDiscountedAmount).toBe(1341000)
    app.unmount()

    await mount(cartComponent, '/cart')
    expect(text(root)).toContain('1,341,000')
    expect(text(root)).toContain('1,490,000')
    app.unmount()

    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([
      {
        id: 'expensive-base-discounted', name: 'Discounted Shoe', category: 'Court', collection: null,
        featured: false, newArrival: false, campaignEligible: false, merchandisingRank: 1,
        heroImage: null, primaryImage: null, variantCount: 1, availableVariantCount: 1, fromAmount: 1490000,
        presentation: null, evidence: null, fitSummary: null, activePromotion: promo,
      },
      {
        id: 'cheaper-base', name: 'Regular Shoe', category: 'Everyday', collection: null,
        featured: false, newArrival: false, campaignEligible: false, merchandisingRank: 2,
        heroImage: null, primaryImage: null, variantCount: 1, availableVariantCount: 1, fromAmount: 1390000,
        presentation: null, evidence: null, fitSummary: null, activePromotion: null,
      },
    ])
    await mount(catalogComponent, '/?view=all')
    const sortSelect = find(root, target => target.props.id === 'catalog-sort')!
    ;(sortSelect.props.onChange as (event: unknown) => void)({ target: { value: 'price-asc' } })
    await settle()
    const cardTitles = findAll(root, target => target.tag === 'h3').map(node => text(node))
    expect(cardTitles.indexOf('Discounted Shoe')).toBeLessThan(cardTitles.indexOf('Regular Shoe'))
  })

  it('loads pickup branches only for a selection and ignores late responses after a size change', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const branch = { branchId: 'a', name: 'Central', available: true, opensAt: '09:00', closesAt: '21:00', openNow: true, preparationMinutes: { min: 30, max: 60 } }
    let finish!: (rows: typeof branch[]) => void
    const check = vi.spyOn(api, 'pickupBranches')
      .mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce([branch, { ...branch, branchId: 'b', name: 'West', available: false, preparationMinutes: null }])
    const router = await mount(productComponent, '/products/fit-product')
    expect(check).not.toHaveBeenCalled()
    await router.push('/products/fit-product?variant=chalk-40')
    await settle()
    expect(text(root)).toContain(t('Checking branches…'))
    await router.push('/products/fit-product?variant=chalk-41')
    await settle()
    expect(check.mock.calls[0][2].aborted).toBe(true)
    expect(text(root)).toContain(t('Could not check branch availability.'))
    await click('Try again')
    expect(check).toHaveBeenLastCalledWith(fitProduct.id, 'chalk-41', expect.any(AbortSignal))
    finish([{ ...branch, name: 'Old branch' }])
    await settle()
    const stock = text(find(root, target => target.props.class === 'branch-stock')!)
    expect(stock).toContain('Central')
    expect(stock).toContain('09:00–21:00')
    expect(stock).toContain('30–60')
    expect(stock).toContain(t('Sold out'))
    expect(stock).not.toContain('Old branch')
  })

  it('allows clicking an unavailable size on ProductView to reveal alternative colors while keeping add disabled', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=chalk-40')
    await click('Ink')
    await click('Chalk')
    // Switch back to Ink where size 40 is unavailable without deep-linking 40.
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    app.unmount()
    await mount(productComponent, '/products/fit-product')
    await click('Ink')
    const size40 = find(root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('40'))!
    expect(size40.props.disabled).toBeUndefined()
    expect(size40.props['aria-disabled']).toBe('true')
    ;(size40.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain(t('Available in {color}', { color: t('Chalk') }))
    expect(find(root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
  })

  it('displays pending payment reservation deadline on OrderStatusView', async () => {
    const timedOrder = {
      ...order,
      id: 'timed-order',
      orderReference: 'SC-TIMED1',
      locationName: 'Sales floor',
      locationCode: 'FLOOR',
      itemCount: 1,
      currency: 'VND',
      deliveryFeeAmount: 0,
      merchandiseAmount: 550000,
      merchandiseDiscountAmount: 0,
      shippingDiscountAmount: 0,
      adjustments: [],
      fulfillmentType: 'PICKUP',
      status: 'PENDING_PAYMENT',
      pickupStatus: 'PENDING_PAYMENT',
      cancellationEligible: false,
      createdAt: '2026-10-01T00:00:00Z',
      reservationExpiresAt: '2026-10-01T00:15:00Z',
    } as unknown as Order
    vi.spyOn(api, 'order').mockResolvedValue(timedOrder)
    await mount(orderComponent, '/orders/timed-order')
    expect(text(root)).toContain('Your items are held until')
  })

  it('preserves signed-in delivery mode and area across offer hops, shows min spend in saved vouchers, and clarifies guest freeship before offers', async () => {
    const store = new Map<string, string>()
    vi.stubGlobal('sessionStorage', {
      getItem: (key: string) => store.get(key) ?? null,
      setItem: (key: string, value: string) => store.set(key, value),
      removeItem: (key: string) => store.delete(key),
    })
    try {
      setLocale('en')
      vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP.HCM' }])
      vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'Quận 1' }])
      vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'w1', label: 'Bến Nghé' }])
      vi.spyOn(api, 'shippingBenefits').mockResolvedValue({ freeShippingThreshold: 1500000, promotionName: 'Free Ship 1.5M' })
      vi.spyOn(api, 'shippingEstimate').mockResolvedValue({
        currency: 'VND', calculatedAt: '2026-12-10T01:00:00Z',
        merchandiseAmount: 1600000, shippingFeeAmount: 80000, estimatedTotalAmount: 1680000,
      })

      session.account = undefined
      cart.owner = null
      cart.items = [{
        productId: 'cc-1', productName: 'Court Classic', variantId: A, sku: 'DEMO-CC-40',
        size: '40', color: 'White / Black', image: null, amount: 1600000, currency: 'VND', quantity: 1,
      }]
      await mount(cartComponent, '/cart')
      await click('Estimate delivery before signing in')
      const select = (id: string, value: string) => {
        const el = find(root, target => target.props.id === id)!
        ;(el.props.onChange as (event: unknown) => void)({ target: { value } })
      }
      select('delivery-province', '79'); await settle()
      select('delivery-district', '760'); await settle()
      select('delivery-ward', 'w1'); await settle()
      await click('Calculate estimate')
      expect(text(root)).toContain('Eligible for free delivery after sign-in — estimate above is before offers.')
      app.unmount()
      store.clear()

      session.account = { accountId: 'cust-1', login: 'customer', roles: ['CUSTOMER'], permissions: ['CATALOG_BROWSE', 'ORDER_PLACE'] }
      cart.owner = 'cust-1'
      vi.spyOn(api, 'savedVouchers').mockResolvedValue({
        items: [{
          claimId: 'claim-180', claimStatus: 'CLAIMED', claimedAt: '2026-12-01T00:00:00Z',
          offerAvailability: 'AVAILABLE', termsAvailable: true,
          offer: {
            familyId: 'fam-180', acquisitionMode: 'CLAIMABLE', name: 'Deal 180K',
            customerSummary: 'Save 180K', customerTerms: 'Min 1.6M',
            effectType: 'ORDER_FIXED', fixedAmount: 180000, minimumSpendAmount: 1600000,
            validFrom: '2026-12-01T00:00:00Z', claimable: true,
          },
        }],
        page: 0, size: 20, hasNext: false,
      })
      vi.spyOn(api, 'voucherClaimState').mockResolvedValue({
        familyId: 'fam-180', claimed: true, offerAvailability: 'AVAILABLE',
        claim: { claimId: 'claim-180', familyId: 'fam-180', claimStatus: 'CLAIMED', claimedAt: '2026-12-01T00:00:00Z' },
      })
      await mount(cartComponent, '/cart')
      ;(find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
      await settle()
      select('delivery-province', '79'); await settle()
      select('delivery-district', '760'); await settle()
      select('delivery-ward', 'w1'); await settle()
      app.unmount()

      await mount(cartComponent, '/cart?voucher=fam-180')
      expect(find(root, target => target.props.id === 'delivery-province')?.props.value).toBe('79')
      expect(find(root, target => target.props.id === 'delivery-district')?.props.value).toBe('760')
      expect(find(root, target => target.props.id === 'delivery-ward')?.props.value).toBe('w1')
      expect(text(root)).toContain('Deal 180K')
      expect(text(root)).toContain('Min.')
      expect(text(root)).toContain('1,600,000')
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('sends preselected linked voucher on primary quote click, clears selectedClaim on Remove offer, and labels guest shipping subtotal before offers', async () => {
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP.HCM' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'Quận 1' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'w1', label: 'Bến Nghé' }])
    vi.spyOn(api, 'shippingEstimate').mockResolvedValue({
      currency: 'VND', calculatedAt: '2026-12-10T01:00:00Z',
      merchandiseAmount: 1600000, shippingFeeAmount: 80000, estimatedTotalAmount: 1680000,
    })

    session.account = undefined
    cart.owner = null
    await mount(cartComponent, '/cart')
    await click('Estimate delivery before signing in')
    ;(find(root, target => target.props.id === 'delivery-province')!.props.onChange as (e: unknown) => void)({ target: { value: '79' } }); await settle()
    ;(find(root, target => target.props.id === 'delivery-district')!.props.onChange as (e: unknown) => void)({ target: { value: '760' } }); await settle()
    ;(find(root, target => target.props.id === 'delivery-ward')!.props.onChange as (e: unknown) => void)({ target: { value: 'w1' } }); await settle()
    await click('Calculate estimate')
    expect(text(root)).toContain(t('Merchandise subtotal (before offers)'))
    app.unmount()

    session.account = { accountId: 'owner', login: 'customer', roles: [], permissions: ['ORDER_PLACE'] }
    cart.owner = 'owner'
    vi.spyOn(api, 'voucherClaimState').mockResolvedValue({
      familyId: 'family-21', claimed: true, offerAvailability: 'AVAILABLE',
      claim: { claimId: 'claim-21', familyId: 'family-21', claimStatus: 'CLAIMED', claimedAt: '2026-12-09T05:00:00Z' },
    })
    const appliedQuote: CartQuote = {
      ...quote,
      totalAmount: 500000,
      adjustments: [{ name: 'Saved Deal 50K', layer: 'VOUCHER_SELECTED', amount: 50000, acquisitionMode: 'CLAIMABLE', claimId: 'claim-21' }],
    }
    vi.mocked(api.cartQuote).mockReset().mockResolvedValueOnce(appliedQuote).mockResolvedValueOnce(quote)

    await mount(cartComponent, '/cart?voucher=family-21')
    expect(find(root, target => target.props.id === 'saved-voucher')?.props.value).toBe('claim-21')
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({ type: 'CLAIM', claimId: 'claim-21' })

    await click('Remove offer')
    expect(vi.mocked(api.cartQuote).mock.calls[1][2]).toEqual({ type: 'NONE' })
    expect(find(root, target => target.props.id === 'saved-voucher')?.props.value).toBe('')
  })

  it('shows pickup details on paid PaymentResultView, Free shipping label in OrderPriceBreakdown, and support info on review', async () => {
    const pickupOrder = {
      ...order,
      id: 'ord-pickup',
      orderReference: 'SC-PK1',
      status: 'PAID' as const,
      pickupStatus: 'PAID_WAITING_PREPARATION' as const,
      fulfillmentType: 'PICKUP' as const,
      locationId: '14a4e131-1b19-3221-8962-0b024bb85bdd',
      locationName: 'Sales floor',
      locationCode: 'FLOOR',
      merchandiseAmount: 550000,
      merchandiseDiscountAmount: 0,
      shippingDiscountAmount: 30000,
      deliveryFeeAmount: 0,
      totalAmount: 550000,
      adjustments: [{ name: 'Freeship Demo', layer: 'SHIPPING' as const, amount: 30000, acquisitionMode: 'AUTOMATIC' as const }],
      paidAt: '2026-12-10T03:00:00Z',
    } as unknown as Order
    const succeededAttempt = {
      id: 'att-paid', orderId: 'ord-pickup', provider: 'VNPAY' as const,
      merchantTransactionReference: 'ref-1', status: 'SUCCEEDED' as const,
      amount: 550000, currency: 'VND' as const, createdAt: '2026-12-10T02:55:00Z',
      expiresAt: '2026-12-10T03:10:00Z', resolvedAt: '2026-12-10T03:00:00Z',
    }
    vi.spyOn(api, 'paymentAttempt')
      .mockResolvedValueOnce(succeededAttempt)
      .mockResolvedValueOnce({ ...succeededAttempt, id: 'att-ready' })
      .mockResolvedValueOnce({ ...succeededAttempt, id: 'att-picked' })
      .mockResolvedValueOnce({ ...succeededAttempt, id: 'att-review', status: 'REVIEW_REQUIRED' })
    vi.spyOn(api, 'order')
      .mockResolvedValueOnce(pickupOrder)
      .mockResolvedValueOnce({ ...pickupOrder, pickupStatus: 'READY_FOR_PICKUP' })
      .mockResolvedValueOnce({ ...pickupOrder, pickupStatus: 'PICKED_UP' })
      .mockResolvedValueOnce(pickupOrder)

    await mount(paymentResultComponent, '/payment/result?attemptId=att-paid')
    expect(text(root)).toContain('12 Simulation Street, Zone A, Demo City')
    expect(text(root)).toContain(`${t('Free shipping')} · Freeship Demo`)
    expect(text(root)).toContain(t('We will start preparing your order now. Wait until the order status shows Ready for pickup before heading to the store.'))
    const trackLink = find(root, target => target.tag === 'a' && text(target) === t('Track order'))!
    expect(String(trackLink.props.class)).toContain('primary-button')
    app.unmount()

    await mount(paymentResultComponent, '/payment/result?attemptId=att-ready')
    expect(text(root)).toContain(t('Collect it at {location} and bring your order reference.', { location: `${t('Sales floor')} (FLOOR)` }))
    expect(text(root)).not.toContain(t('We will start preparing your order now. Wait until the order status shows Ready for pickup before heading to the store.'))
    expect(text(root)).toContain('12 Simulation Street, Zone A, Demo City')
    app.unmount()

    await mount(paymentResultComponent, '/payment/result?attemptId=att-picked')
    expect(text(root)).toContain(t('The store recorded physical handover. Cancellation is no longer available.'))
    expect(text(root)).not.toContain(t('We will start preparing your order now. Wait until the order status shows Ready for pickup before heading to the store.'))
    expect(text(root)).not.toContain('12 Simulation Street, Zone A, Demo City')
    app.unmount()

    await mount(paymentResultComponent, '/payment/result?attemptId=att-review')
    expect(text(root)).toContain('1900 636 820')
    expect(text(root)).toContain('support@shoecommerce.vn')
  })

  it('displays minimum spend and expiry date on saved vouchers and measured foot dimensions on FitAssistant', async () => {
    vi.mocked(api.savedVouchers).mockResolvedValue({
      items: [{
        claimId: 'claim-meta', claimStatus: 'CLAIMED', claimedAt: '2026-12-09T05:00:00Z',
        offerAvailability: 'AVAILABLE', termsAvailable: true,
        offer: {
          familyId: 'fam-meta', acquisitionMode: 'CLAIMABLE', name: 'Meta Offer',
          customerSummary: 'Save 100K', customerTerms: 'Terms',
          effectType: 'ORDER_FIXED', fixedAmount: 100000, minimumSpendAmount: 1500000,
          validFrom: '2026-12-01T00:00:00Z', validTo: '2099-12-31T23:59:00Z', claimable: true,
        },
      }],
      page: 0, size: 20, hasNext: false,
    })
    await mount(clientComponent(VouchersView, vouchersSource), '/account/vouchers')
    expect(text(root)).toContain(t('Minimum spend'))
    expect(text(root)).toContain('1,500,000')
    expect(text(root)).toContain(t('Ends'))
    app.unmount()

    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue(fitSuccess)
    await mount(productComponent, '/products/fit-product')
    ;(find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!.props.onClick as () => void)()
    await settle()
    ;(find(root, target => target.tag === 'button' && text(target).startsWith(t('Measure with a photo')))!.props.onClick as () => void)()
    await settle()
    ;(find(root, target => target.tag === 'input' && target.props.id === 'fit-photo-input')!.props.onChange as (event: Event) => void)({ target: { files: [new Blob(['image'], { type: 'image/png' }) as File] } } as unknown as Event)
    await settle()
    await click('Use this photo')
    expect(text(root)).toContain(t('Foot length'))
    expect(text(root)).toContain('250.6 mm')
    expect(text(root)).toContain(t('Foot width'))
    expect(text(root)).toContain('97.8 mm')
  })

  it('uses human-readable EN and VI offer availability labels, keeps voucher error reactive across locale switch, and clears delivery draft after checkout', async () => {
    const store = new Map<string, string>()
    store.set('shoe-commerce:guest-delivery-area', JSON.stringify({ provinceCode: '79', districtCode: '760', wardCode: 'w1' }))
    vi.stubGlobal('sessionStorage', {
      getItem: (key: string) => store.get(key) ?? null,
      setItem: (key: string, value: string) => store.set(key, value),
      removeItem: (key: string) => store.delete(key),
    })
    try {
      vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP.HCM' }])
      vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'Quận 1' }, { code: 'VN79', label: 'TP.HCM' }])
      vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'w1', label: 'Bến Nghé' }])
      vi.spyOn(api, 'voucherClaimState').mockResolvedValue({
        familyId: 'unowned', claimed: false, offerAvailability: 'UNCLAIMED', claim: null,
      })
      vi.mocked(api.savedVouchers).mockResolvedValue({
        items: [{
          claimId: 'claim-exp', claimStatus: 'CLAIMED', claimedAt: '2026-12-09T05:00:00Z',
          offerAvailability: 'EXPIRED', termsAvailable: true,
          offer: {
            familyId: 'fam-exp', acquisitionMode: 'CLAIMABLE', name: 'Expired Deal',
            customerSummary: 'Expired', customerTerms: 'Terms',
            effectType: 'ORDER_FIXED', fixedAmount: 50000, validFrom: '2026-12-01T00:00:00Z', claimable: true,
          },
        }],
        page: 0, size: 20, hasNext: false,
      })
      vi.mocked(api.cartQuote).mockResolvedValue({
        ...quote,
        fulfillmentType: 'DELIVERY',
        shippingFeeAmount: 80000,
        totalAmount: 630000,
      })

      setLocale('en')
      await mount(cartComponent, '/cart?voucher=unowned')
      expect(api.wards).toHaveBeenCalledWith('79', '760')
      expect(find(root, target => target.props.id === 'delivery-district')?.props.value).toBe('760')
      expect(store.get('shoe-commerce:delivery-draft:owner')).toContain('"wardCode":"w1"')
      await click('Choose a ward using the new address format')
      await settle()
      expect(api.wards).toHaveBeenLastCalledWith('79', 'VN79')
      expect(find(root, target => target.props.id === 'delivery-district')).toBeUndefined()
      const newWard = find(root, target => target.props.id === 'delivery-ward')!
      expect(newWard.props.value).toBe('')
      ;(newWard.props.onChange as (event: unknown) => void)({ target: { value: 'w1' } })
      await settle()
      let expiredOption = find(root, target => target.tag === 'option' && text(target).includes('Expired Deal'))!
      expect(text(expiredOption)).toContain('Expired')
      expect(text(expiredOption)).not.toContain('EXPIRED')
      expect(text(root)).toContain('This offer is unavailable. Choose another offer or continue without one.')

      setLocale('vi-VN')
      await settle()
      expiredOption = find(root, target => target.tag === 'option' && text(target).includes('Expired Deal'))!
      expect(text(expiredOption)).toContain('Đã hết hạn')
      expect(text(expiredOption)).not.toContain('Hết hàng')
      expect(text(root)).toContain('Ưu đãi này không khả dụng. Hãy chọn ưu đãi khác hoặc tiếp tục không dùng ưu đãi.')

      setLocale('en')
      await settle()
      await click('Check price & availability')
      for (const [id, value] of [['receiver-name', 'Nguyen Van A'], ['receiver-phone', '0900000000'], ['delivery-address-line', '12 Nguyen Hue']] as const) {
        ;(find(root, target => target.props.id === id)!.props.onInput as (event: unknown) => void)({ target: { value } })
      }
      await settle()
      await click('Confirm total & create order')
      await settle()
      expect(store.get('shoe-commerce:delivery-draft:owner')).toBeUndefined()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('requires inline confirmation before removing a cart line and supports 1-click undo even when empty', async () => {
    setLocale('vi-VN')
    cart.items = [{
      productId: 'p1', productName: 'Court Classic', variantId: A, sku: 'CC-40', size: '40',
      color: 'White', image: null, amount: 1290000, currency: 'VND', quantity: 2,
    }]
    await mount(cartComponent, '/cart')

    const removeBtn = find(root, target => target.tag === 'button' && String(target.props.class).includes('cart-remove-button'))!
    expect(removeBtn).toBeDefined()
    ;(removeBtn.props.onClick as () => void)()
    await settle()

    // Inline confirmation appears without removing the item yet
    expect(cart.items).toHaveLength(1)
    expect(text(root)).toContain(t('Remove this item?'))
    expect(text(root)).toContain(t('Confirm remove'))

    // Cancel keeps the item intact
    await click(t('Cancel'))
    expect(cart.items).toHaveLength(1)
    expect(text(root)).not.toContain(t('Remove this item?'))

    // Confirm removes the last item and surfaces Undo above the empty-cart view
    const removeBtnAgain = find(root, target => target.tag === 'button' && String(target.props.class).includes('cart-remove-button'))!
    ;(removeBtnAgain.props.onClick as () => void)()
    await settle()
    await click(t('Confirm remove'))
    expect(cart.items).toHaveLength(0)
    expect(text(root)).toContain(t('Your cart is empty.'))
    expect(text(root)).toContain(t('Undo'))

    // Undo restores the item and its exact quantity
    await click(t('Undo'))
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe(A)
    expect(cart.items[0].quantity).toBe(2)
    expect(text(root)).not.toContain(t('Undo'))
  })
})
