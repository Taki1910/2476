import { afterEach, beforeEach, expect, vi } from 'vitest'
import { compile, createRenderer, nextTick, ssrContextKey, type App, type Component, type ComponentOptions } from 'vue'
import { parse } from 'vue/compiler-sfc'
import { createMemoryHistory, createRouter } from 'vue-router'
import CartView from '../views/CartView.vue'
import OrderStatusView from '../views/OrderStatusView.vue'
import PaymentResultView from '../views/PaymentResultView.vue'
import paymentResultSource from '../views/PaymentResultView.vue?raw'
import orderStatusSource from '../views/OrderStatusView.vue?raw'
import AppShell from '../App.vue'
import appShellSource from '../App.vue?raw'
import cartSource from '../views/CartView.vue?raw'
import CommerceItems from '../components/CommerceItems.vue'
import itemsSource from '../components/CommerceItems.vue?raw'
import DemoPickupDetails from '../components/DemoPickupDetails.vue'
import demoPickupSource from '../components/DemoPickupDetails.vue?raw'
import OrderPriceBreakdown from '../components/OrderPriceBreakdown.vue'
import ReturnRequestsPanel from '../components/ReturnRequestsPanel.vue'
import returnsPanelSource from '../components/ReturnRequestsPanel.vue?raw'
import { returnApi } from '../return-api'
import orderPricesSource from '../components/OrderPriceBreakdown.vue?raw'
import ProductView from '../views/ProductView.vue'
import productSource from '../views/ProductView.vue?raw'
import CatalogView from '../views/CatalogView.vue'
import catalogSource from '../views/CatalogView.vue?raw'
import RegisterView from '../views/RegisterView.vue'
import registerSource from '../views/RegisterView.vue?raw'
import PromotionsView from '../views/PromotionsView.vue'
import promotionsSource from '../views/PromotionsView.vue?raw'
import PosView from '../views/PosView.vue'
import posSource from '../views/PosView.vue?raw'
import ShippingRulesView from '../views/ShippingRulesView.vue'
import shippingRulesSource from '../views/ShippingRulesView.vue?raw'
import ReportsView from '../views/ReportsView.vue'
import reportsSource from '../views/ReportsView.vue?raw'
import InventoryTransfersView from '../views/InventoryTransfersView.vue'
import inventoryTransfersSource from '../views/InventoryTransfersView.vue?raw'
import FitAssistant from '../components/FitAssistant.vue'
import fitAssistantSource from '../components/FitAssistant.vue?raw'
import ProductPresentationSummary from '../components/ProductPresentationSummary.vue'
import productPresentationSummarySource from '../components/ProductPresentationSummary.vue?raw'
import StorefrontIntentLinks from '../components/StorefrontIntentLinks.vue'
import storefrontIntentLinksSource from '../components/StorefrontIntentLinks.vue?raw'
import { api, type CartQuote, type FitAnalysis, type Order, type ProductDetail } from '../api'
import { cart } from '../cart'
import { session } from '../session'
import { setLocale, t } from '../i18n'

// Vue's own renderer is sufficient for interaction tests; no DOM dependency or
// simulated API server. Real browser/SQL acceptance is a separate main-agent pass.
export type Node = { tag: string; text: string; props: Record<string, unknown>; children: Node[]; parent: Node | null; focus: () => void; options: Node[]; addEventListener: () => void; getRootNode: () => null; showModal: () => void; close: () => void }
export const node = (tag: string, text = ''): Node => ({ tag, text, props: {}, children: [], parent: null, focus: vi.fn(), options: [], addEventListener: vi.fn(), getRootNode: () => null, showModal: vi.fn(), close: vi.fn() })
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
export function clientComponent(component: Component, source: string): ComponentOptions {
  const options = component as ComponentOptions
  const setup = options.setup!
  return { ...options, render: compile(parse(source).descriptor.template!.content), setup(props, context) {
    return { ...setup(props, context) as Record<string, unknown> }
  } }
}
export const cartComponent = clientComponent(CartView, cartSource)
cartComponent.components = {
  CommerceItems: clientComponent(CommerceItems, itemsSource),
  DemoPickupDetails: clientComponent(DemoPickupDetails, demoPickupSource),
  OrderPriceBreakdown: clientComponent(OrderPriceBreakdown, orderPricesSource),
}
export const orderComponent = clientComponent(OrderStatusView, orderStatusSource)
orderComponent.components = { ...cartComponent.components, ReturnRequestsPanel: clientComponent(ReturnRequestsPanel, returnsPanelSource) }
export const paymentResultComponent = clientComponent(PaymentResultView, paymentResultSource)
paymentResultComponent.components = cartComponent.components
export const shellComponent = clientComponent(AppShell, appShellSource)
shellComponent.components = { ProductComparison: { render: () => null } }
export const productComponent = clientComponent(ProductView, productSource)
export const productPresentationSummaryComponent = clientComponent(ProductPresentationSummary, productPresentationSummarySource)
productComponent.components = { FitAssistant: clientComponent(FitAssistant, fitAssistantSource), ProductPresentationSummary: productPresentationSummaryComponent }
export const catalogComponent = clientComponent(CatalogView, catalogSource)
export const registerComponent = clientComponent(RegisterView, registerSource)
export const storefrontIntentLinksComponent = clientComponent(StorefrontIntentLinks, storefrontIntentLinksSource)
catalogComponent.components = { StorefrontHomepage: { render: () => null }, StorefrontIntentLinks: storefrontIntentLinksComponent, ProductPresentationSummary: productPresentationSummaryComponent }
export const promotionsComponent = clientComponent(PromotionsView, promotionsSource)
export const posComponent = clientComponent(PosView, posSource)
export const shippingRulesComponent = clientComponent(ShippingRulesView, shippingRulesSource)
export const inventoryTransfersComponent = clientComponent(InventoryTransfersView, inventoryTransfersSource)
// The Node-only template compiler needs runtime syntax; erase TS non-null assertions only.
export const reportsComponent = clientComponent(ReportsView, reportsSource.replace(/(?<=[\w)])!(?=[.)\]])/g, ''))
export function text(target: Node): string { return target.tag === '#comment' ? '' : target.text + target.children.map(text).join('') }
export function find(target: Node, predicate: (target: Node) => boolean): Node | undefined {
  if (predicate(target)) return target
  for (const child of target.children) { const result = find(child, predicate); if (result) return result }
}
export function findAll(target: Node, predicate: (target: Node) => boolean): Node[] {
  return [...(predicate(target) ? [target] : []), ...target.children.flatMap(child => findAll(child, predicate))]
}
export async function settle() { for (let i = 0; i < 8; i++) { await Promise.resolve(); await nextTick() } }
export function deferred<T>() {
  let resolve!: (value: T) => void, reject!: (reason: unknown) => void
  const promise = new Promise<T>((done, fail) => { resolve = done; reject = fail })
  return { promise, resolve, reject }
}

export const A = 'aaaaaaaa-0000-0000-0000-000000000001'
export const B = 'bbbbbbbb-0000-0000-0000-000000000002'
export const quote: CartQuote = {
  id: 'quote', quotedAt: '2099-01-01T00:00:00Z', expiresAt: '2099-01-01T00:15:00Z', currency: 'VND',
  fulfillmentType: 'PICKUP', merchandiseAmount: 550000, merchandiseDiscountAmount:0,shippingFeeAmount: 0,shippingDiscountAmount:0, totalAmount: 550000,adjustments:[],
  items: [
    { variantId: A, productName: 'Court Classic', sku: 'COURT-39', size: '39', color: 'White', priceVersionId: 'p1', quantity: 1, unitPriceAmount: 150000, totalAmount: 150000 },
    { variantId: B, productName: 'Metro Runner', sku: 'RUN-42', size: '42', color: 'Black', priceVersionId: 'p2', quantity: 2, unitPriceAmount: 200000, totalAmount: 400000 },
  ],
  pickupLocations: [{ id: 'location', code: 'FLOOR', name: 'Sales floor' }],
}
export const order = { id: 'one-order', orderReference: 'SC-ORDER', status: 'PENDING_PAYMENT', totalAmount: quote.totalAmount, quantity: 3, items: quote.items } as unknown as Order
export const fitProduct = {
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
export const twoMedia = [
  { url: '/products/court-primary.png', position: 0, alt: 'Court Classic' },
  { url: '/products/court-hero.png', position: 1, alt: 'Court Classic' },
]
export const fitGuidance = fitProduct.fitGuidance
export const fitSuccess: FitAnalysis = {
  status: 'SUCCESS', footLengthMm: 250.6, footWidthMm: 97.8, recommendedSize: '40', alternativeSize: '41',
  analysisConfidence: 'HIGH', explanation: 'FIT_TENDENCY_TRUE', recommendedAvailable: true,
  selectedColorAvailable: false, availableColors: ['Chalk'],
}
export const env: { root: Node; app: App<Node>; saved: Map<string, string> } = {
  root: node('root'),
  app: undefined as unknown as App<Node>,
  saved: new Map(),
}
export async function mount(component: Component = cartComponent, path = '/cart') {
  if (component === cartComponent && cart.owner && !env.saved.has(`shoe-commerce:cart:v2:${cart.owner}`)) {
    env.saved.set(`shoe-commerce:cart:v2:${cart.owner}`, JSON.stringify({ owner: cart.owner, items: cart.items }))
  }
  env.root = node('root')
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/orders/:id', component: orderComponent },
    { path: '/operations/refunds', name: 'refund-operations', component: { render: () => null } },
    { path: '/products/:id', component: CartView },
    { path: '/:pathMatch(.*)*', component: CartView },
  ] })
  await router.push(path)
  env.app = renderer.createApp(component).use(router).provide(ssrContextKey, {})
  env.app.mount(env.root)
  await settle()
  return router
}
export async function click(label: string) {
  const button = find(env.root, target => target.tag === 'button' && text(target) === t(label))
  expect(button, label).toBeDefined()
  expect(button!.props.disabled).not.toBe(true)
  ;(button!.props.onClick as () => void)()
  await settle()
}
export function installCartFlowHooks() {
  beforeEach(() => {
    env.saved = new Map()
    vi.stubGlobal('localStorage', { getItem: (key: string) => env.saved.get(key) ?? null, setItem: (key: string, value: string) => env.saved.set(key, value), removeItem: (key: string) => env.saved.delete(key) })
    const sessionSaved = new Map<string, string>()
    vi.stubGlobal('sessionStorage', { getItem: (key: string) => sessionSaved.get(key) ?? null,
      setItem: (key: string, value: string) => sessionSaved.set(key, value), removeItem: (key: string) => sessionSaved.delete(key) })
    const heldLocks = new Set<string>()
    vi.stubGlobal('navigator', { locks: { async request<T>(name: string, optionsOrCallback: LockOptions | ((lock: Lock | null) => Promise<T>), maybeCallback?: (lock: Lock | null) => Promise<T>) {
      const options = typeof optionsOrCallback === 'function' ? undefined : optionsOrCallback
      const work = typeof optionsOrCallback === 'function' ? optionsOrCallback : maybeCallback!
      if (options?.ifAvailable && heldLocks.has(name)) return work(null)
      heldLocks.add(name)
      try { return await work({ name, mode: options?.mode ?? 'exclusive' }) }
      finally { heldLocks.delete(name) }
    } } })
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
  afterEach(() => { env.app?.unmount(); vi.useRealTimers(); vi.restoreAllMocks(); vi.unstubAllGlobals() })
}
