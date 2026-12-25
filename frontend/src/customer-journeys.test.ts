import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { compile, createRenderer, nextTick, ssrContextKey, type App, type Component, type ComponentOptions } from 'vue'
import { parse } from 'vue/compiler-sfc'
import { createMemoryHistory, createRouter } from 'vue-router'
import CatalogView from './views/CatalogView.vue'
import catalogSource from './views/CatalogView.vue?raw'
import ProductView from './views/ProductView.vue'
import productSource from './views/ProductView.vue?raw'
import CartView from './views/CartView.vue'
import cartSource from './views/CartView.vue?raw'
import OffersView from './views/OffersView.vue'
import offersSource from './views/OffersView.vue?raw'
import ProductComparison from './components/ProductComparison.vue'
import comparisonSource from './components/ProductComparison.vue?raw'
import StorefrontHomepage from './components/StorefrontHomepage.vue'
import storefrontHomepageSource from './components/StorefrontHomepage.vue?raw'
import StorefrontSectionPreview from './components/StorefrontSectionPreview.vue'
import storefrontSectionPreviewSource from './components/StorefrontSectionPreview.vue?raw'
import StorefrontIntentLinks from './components/StorefrontIntentLinks.vue'
import storefrontIntentLinksSource from './components/StorefrontIntentLinks.vue?raw'
import ProductPresentationSummary from './components/ProductPresentationSummary.vue'
import productPresentationSummarySource from './components/ProductPresentationSummary.vue?raw'
import FitAssistant from './components/FitAssistant.vue'
import fitAssistantSource from './components/FitAssistant.vue?raw'
import CommerceItems from './components/CommerceItems.vue'
import commerceItemsSource from './components/CommerceItems.vue?raw'
import DemoPickupDetails from './components/DemoPickupDetails.vue'
import demoPickupSource from './components/DemoPickupDetails.vue?raw'
import OrderPriceBreakdown from './components/OrderPriceBreakdown.vue'
import orderPricesSource from './components/OrderPriceBreakdown.vue?raw'
import { api, type CartQuote, type ProductDetail, type ProductSummary, type PublicOffer } from './api'
import { cart } from './cart'
import { clearComparison, comparisonIds } from './comparison'
import { setLocale, t } from './i18n'
import { session } from './session'

type Node = { tag: string; text: string; props: Record<string, unknown>; children: Node[]; parent: Node | null; focus: () => void; addEventListener: () => void; options: Node[]; style: Record<string, string> }
const node = (tag: string, text = ''): Node => ({ tag, text, props: {}, children: [], parent: null, focus: vi.fn(), addEventListener: vi.fn(), options: [], style: {} })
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

function clientComponent(component: Component, source: string): ComponentOptions {
  const options = component as ComponentOptions
  const setup = options.setup!
  return { ...options, render: compile(parse(source).descriptor.template!.content), setup(props, context) {
    return { ...setup(props, context) as Record<string, unknown> }
  } }
}

const presentationSummary = clientComponent(ProductPresentationSummary, productPresentationSummarySource)
const intentLinks = clientComponent(StorefrontIntentLinks, storefrontIntentLinksSource)
const sectionPreview = clientComponent(StorefrontSectionPreview, storefrontSectionPreviewSource)
const homepageComponent = clientComponent(StorefrontHomepage, storefrontHomepageSource)
homepageComponent.components = { StorefrontSectionPreview: sectionPreview }
const catalogComponent = clientComponent(CatalogView, catalogSource)
catalogComponent.components = { StorefrontHomepage: homepageComponent, StorefrontIntentLinks: intentLinks, ProductPresentationSummary: presentationSummary }
const productComponent = clientComponent(ProductView, productSource)
productComponent.components = { FitAssistant: clientComponent(FitAssistant, fitAssistantSource), ProductPresentationSummary: presentationSummary }
const cartComponent = clientComponent(CartView, cartSource)
cartComponent.components = {
  CommerceItems: clientComponent(CommerceItems, commerceItemsSource),
  DemoPickupDetails: clientComponent(DemoPickupDetails, demoPickupSource),
  OrderPriceBreakdown: clientComponent(OrderPriceBreakdown, orderPricesSource),
}
const offersComponent = clientComponent(OffersView, offersSource)
const comparisonComponent = clientComponent(ProductComparison, comparisonSource)

function text(target: Node): string { return target.tag === '#comment' ? '' : target.text + target.children.map(text).join('') }
function find(target: Node, predicate: (target: Node) => boolean): Node | undefined {
  if (predicate(target)) return target
  for (const child of target.children) { const result = find(child, predicate); if (result) return result }
}
function findAll(target: Node, predicate: (target: Node) => boolean): Node[] {
  return [...(predicate(target) ? [target] : []), ...target.children.flatMap(child => findAll(child, predicate))]
}
async function settle() { for (let i = 0; i < 8; i++) { await Promise.resolve(); await nextTick() } }

const shoeSummary = (id: string, name: string, fromAmount: number, category = 'Court', collection = 'Court Originals'): ProductSummary => ({
  id, name, category, collection, featured: false, newArrival: false, campaignEligible: true,
  merchandisingRank: 1, heroImage: null, primaryImage: null, variantCount: 4, availableVariantCount: 3,
  fromAmount, presentation: null, evidence: null, fitSummary: null,
})

const courtHighDetail: ProductDetail = {
  id: 'court-high', name: 'Court High', category: 'Court', collection: 'Court Originals',
  featured: true, newArrival: false, campaignEligible: true, merchandisingRank: 1,
  heroImage: '/products/court-high.png', primaryImage: '/products/court-high.png', fitSupported: true,
  pricing: { state: 'SINGLE', minimumAmount: 1690000, maximumAmount: 1690000, currency: 'VND' },
  media: [{ url: '/products/court-high.png', position: 0, alt: 'Court High' }],
  presentation: null, evidence: null, fitSummary: { fitTendency: 'TRUE_TO_SIZE', widthProfile: 'REGULAR' },
  fitGuidance: null,
  variants: [
    { id: '11111111-1111-1111-1111-111111111140', sku: 'CH-40', size: '40', color: 'Chalk', availability: 'AVAILABLE', amount: 1690000 },
    { id: '11111111-1111-1111-1111-111111111141', sku: 'CH-41', size: '41', color: 'Chalk', availability: 'AVAILABLE', amount: 1690000 },
  ],
  options: [
    {
      color: 'Chalk',
      sizes: [
        { size: '40', variantId: '11111111-1111-1111-1111-111111111140', sku: 'CH-40', availability: 'AVAILABLE', amount: 1690000, availableAlternativeColors: [] },
        { size: '41', variantId: '11111111-1111-1111-1111-111111111141', sku: 'CH-41', availability: 'AVAILABLE', amount: 1690000, availableAlternativeColors: [] },
      ],
    },
  ],
}

let root: Node
let app: App<Node> | undefined

async function mount(component: Component, path = '/') {
  root = node('root')
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: catalogComponent },
      { path: '/products/:id', component: productComponent },
      { path: '/cart', component: cartComponent },
      { path: '/promotions', component: offersComponent },
      { path: '/promotions/:familyId', component: { template: '<div />' } },
      { path: '/login', component: { template: '<div />' } },
      { path: '/orders', component: { template: '<div />' } },
      { path: '/orders/:id', component: { template: '<div />' } },
      { path: '/account/vouchers', component: { template: '<div />' } },
    ],
  })
  await router.push(path)
  app = renderer.createApp(component).use(router).provide(ssrContextKey, {})
  app.mount(root)
  await settle()
  return router
}

beforeEach(() => {
  vi.stubGlobal('localStorage', { getItem: vi.fn(() => null), setItem: vi.fn(), removeItem: vi.fn() })
  vi.stubGlobal('window', { setInterval: vi.fn(), clearInterval: vi.fn() })
  cart.items = []
  cart.owner = null
  cart.storageError = false
  session.account = undefined
  clearComparison()
  setLocale('en')
})

afterEach(() => {
  app?.unmount()
  app = undefined
  clearComparison()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('multi-persona storefront customer journeys', () => {
  it('supports campaign/ad banner shoppers without duplicating heroes when CMS homepage is published', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([shoeSummary('ch', 'Court High', 1690000)])
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'Court Originals',
      results: [shoeSummary('ch', 'Court High', 1690000)],
      suggestions: [],
      interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false },
    })

    const router = await mount(catalogComponent, '/')
    expect(find(root, target => String(target.props.class).includes('store-campaigns'))).toBeDefined()
    expect(root.children.findIndex(node => node.props.class === 'store-search-bar')).toBeLessThan(
      root.children.findIndex(node => String(node.props.class).includes('store-campaigns')),
    )
    expect(text(root)).toContain('Explore collection')
    setLocale('vi-VN'); await settle()
    expect(text(root)).toContain('Xem bộ sưu tập')
    setLocale('en'); await settle()
    const campaignCard = find(root, target => target.tag === 'a' && String(target.props.class).includes('campaign-card') && text(target).includes('Court High'))!
    expect(String(campaignCard.props.href)).toContain('q=Court+Originals')

    await router.push('/?q=Court%20Originals&view=all#catalog-heading')
    await settle()
    expect(api.discovery).toHaveBeenCalledWith('Court Originals')
    expect(find(root, target => String(target.props.class).includes('store-campaigns'))).toBeUndefined()
    const cardLink = find(root, target => String(target.props.class) === 'product-card')!
    expect(decodeURIComponent(String(cardLink.props.href)).replaceAll('+', ' ')).toBe('/products/ch?q=Court Originals')

    app?.unmount()
    vi.mocked(api.storefrontHomepage).mockResolvedValue({
      publishedRevisionId: 'rev-1',
      publishedAt: '2026-10-01T00:00:00Z',
      sections: [{
        sectionId: 'hero-1',
        type: 'HERO_BANNER',
        position: 0,
        copy: { titleVi: 'Hero VI', titleEn: 'Hero EN', supportingTextVi: 'Sub', supportingTextEn: 'Sub' },
        cta: { label: { vi: 'Xem', en: 'View' }, kind: 'PRODUCT_DETAIL', targetPublicId: 'court-high', searchTerm: null },
        media: { key: 'PACE_KNIT', url: '/products/pace-knit.png' },
        products: [],
        promotion: null,
      }],
    })
    await mount(catalogComponent, '/')
    expect(find(root, target => String(target.props.class).includes('store-campaigns'))).toBeUndefined()
    expect(text(root)).toContain('Hero EN')
  })

  it('lets a guest price-comparison shopper filter, sort by price, and compare up to 3 shoes', async () => {
    const shoes = [
      shoeSummary('after-dark', 'After Dark', 1890000, 'Everyday', 'After Hours'),
      shoeSummary('daily-canvas', 'Daily Canvas', 1290000, 'Everyday', 'Daily Essentials'),
      shoeSummary('trail-form', 'Trail Form', 2150000, 'Trail', 'Trail Series'),
      shoeSummary('metro-runner', 'Metro Runner', 1490000, 'Running', 'Metro Motion'),
    ]
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue(shoes)
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'running',
      results: [shoes[3]],
      suggestions: [],
      interpreted: { colors: [], categories: ['RUNNING'], maximumPrice: null, skuLookup: false },
    })

    const router = await mount(catalogComponent, '/')
    const sort = find(root, target => target.props.id === 'catalog-sort')!
    ;(sort.props.onChange as (event: unknown) => void)({ target: { value: 'price-asc' } })
    await settle()
    expect(findAll(root, target => target.props.class === 'product-card').map(card => find(card, n => n.tag === 'h3')!).map(text))
      .toEqual(['Daily Canvas', 'Metro Runner', 'After Dark', 'Trail Form'])

    ;(sort.props.onChange as (event: unknown) => void)({ target: { value: 'price-desc' } })
    await settle()
    expect(findAll(root, target => target.props.class === 'product-card').map(card => find(card, n => n.tag === 'h3')!).map(text))
      .toEqual(['Trail Form', 'After Dark', 'Metro Runner', 'Daily Canvas'])

    const runningChip = find(root, target => String(target.props.class).includes('quick-chip') && text(target) === t('Running'))!
    await (runningChip.props.onClick as () => Promise<void>)()
    await settle()
    expect(router.currentRoute.value.query.q).toBe('running')
    expect(api.discovery).toHaveBeenCalledWith('running')

    await router.replace('/')
    await settle()
    const compareButtons = findAll(root, target => String(target.props.class).includes('comparison-product-button'))
    for (const btn of compareButtons.slice(0, 3)) {
      ;(btn.props.onClick as () => void)()
    }
    await settle()
    expect(comparisonIds.value).toHaveLength(3)
    ;(compareButtons[3].props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain(t('You can compare up to three products.'))

    app?.unmount()
    vi.spyOn(api, 'product').mockImplementation(async id => ({ ...courtHighDetail, id, name: `Shoe ${id}` }))
    await mount(comparisonComponent, '/')
    const opener = find(root, target => String(target.props.class).includes('comparison-toggle'))!
    ;(opener.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('1,690,000')
  })

  it('supports an impulse PDP shopper with pre-selected color, 3-col sizes, and instant Buy now', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(courtHighDetail)
    const router = await mount(productComponent, '/products/court-high')
    const push = vi.spyOn(router, 'push')

    expect(find(root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Chalk'))).toBeDefined()
    expect(find(root, target => String(target.props.class).includes('variant-grid'))).toBeDefined()

    const buyNow = find(root, target => target.tag === 'button' && text(target) === t('Buy now'))!
    expect(String(buyNow.props.class)).toContain('secondary-button')
    expect(buyNow.props.disabled).toBe(true)

    const size41 = find(root, target => String(target.props.class).includes('variant-option') && text(target).includes('41'))!
    ;(size41.props.onClick as () => void)()
    await settle()
    expect(buyNow.props.disabled).toBe(false)

    ;(buyNow.props.onClick as () => void)()
    await settle()
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe('11111111-1111-1111-1111-111111111141')
    expect(push).toHaveBeenCalledWith('/cart')
  })

  it('guides an offer hunter and checkout shopper through Vietnamese delivery order & free pickup badge', async () => {
    const offer: PublicOffer = {
      familyId: 'fam-1', acquisitionMode: 'CLAIMABLE', name: 'Member 150K', customerSummary: 'Save 150,000 VND',
      customerTerms: 'Applies to orders above 1M VND', effectType: 'ORDER_FIXED', fixedAmount: 150000,
      validFrom: '2026-10-01T00:00:00Z', claimable: true,
    }
    vi.spyOn(api, 'publicOffers').mockResolvedValue({ items: [offer], page: 0, size: 20, hasNext: false })
    await mount(offersComponent, '/promotions')
    expect(text(root)).toContain('Member 150K')
    const offerLink = find(root, target => String(target.props.class).includes('offer-row'))!
    expect(offerLink.props.href).toBe('/promotions/fam-1')
    app?.unmount()

    setLocale('vi-VN')
    session.account = { accountId: 'buyer-1', login: 'minh.anh', roles: [], permissions: ['ORDER_PLACE'] }
    cart.owner = 'buyer-1'
    cart.items = [
      { productId: 'court-high', productName: 'Court High', variantId: '11111111-1111-1111-1111-111111111141', sku: 'CH-41', size: '41', color: 'Chalk', image: null, amount: 1690000, currency: 'VND', quantity: 1 },
      { productId: 'metro-runner', productName: 'Metro Runner', variantId: '22222222-2222-2222-2222-222222222242', sku: 'MR-42', size: '42', color: 'Black', image: null, amount: 1490000, currency: 'VND', quantity: 2 },
    ]
    const quote: CartQuote = {
      id: 'q-1', quotedAt: '2099-01-01T00:00:00Z', expiresAt: '2099-01-01T00:15:00Z', currency: 'VND',
      fulfillmentType: 'PICKUP', merchandiseAmount: 4670000, merchandiseDiscountAmount: 0, shippingFeeAmount: 0, shippingDiscountAmount: 0, totalAmount: 4670000, adjustments: [],
      items: [
        { variantId: '11111111-1111-1111-1111-111111111141', productName: 'Court High', sku: 'CH-41', size: '41', color: 'Chalk', priceVersionId: 'p1', quantity: 1, unitPriceAmount: 1690000, totalAmount: 1690000 },
        { variantId: '22222222-2222-2222-2222-222222222242', productName: 'Metro Runner', sku: 'MR-42', size: '42', color: 'Black', priceVersionId: 'p2', quantity: 2, unitPriceAmount: 1490000, totalAmount: 2980000 },
      ],
      pickupLocations: [{ id: 'loc-1', code: 'FLOOR', name: 'Sales floor' }],
    }
    vi.spyOn(api, 'savedVouchers').mockResolvedValue({ items: [], page: 0, size: 20, hasNext: false })
    vi.spyOn(api, 'cartQuote').mockResolvedValue(quote)
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP. Hồ Chí Minh' }])

    await mount(cartComponent, '/cart')
    const subtotals = findAll(root, target => String(target.props.class).includes('cart-line-subtotal')).map(text)
    expect(subtotals).toEqual(['1.690.000\u00a0₫', '2.980.000\u00a0₫'])
    expect(text(root)).toContain('Miễn phí · 0 ₫')

    const deliveryRadio = find(root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!
    ;(deliveryRadio.props.onChange as () => void)()
    await settle()

    const idsInOrder = findAll(root, target => ['receiver-name', 'receiver-phone', 'delivery-province', 'delivery-district', 'delivery-ward', 'delivery-address-line', 'delivery-note'].includes(String(target.props.id)))
      .map(target => target.props.id)
    expect(idsInOrder).toEqual([
      'delivery-province', 'delivery-ward', 'receiver-name', 'receiver-phone', 'delivery-address-line', 'delivery-note',
    ])

    const pickupRadio = find(root, target => target.tag === 'input' && target.props.value === 'PICKUP')!
    ;(pickupRadio.props.onChange as () => void)()
    await settle()
    const checkBtn = find(root, target => target.tag === 'button' && text(target) === t('Check price & availability'))!
    ;(checkBtn.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('Tạo đơn giữ hàng ngay. Hoàn tất thanh toán VNPAY ở bước kế tiếp.')
  })

  it('guides a shopper through wear-feel notes, instant lookbook presets, wide-foot sizing, and AI outfit styling check', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({
      ...courtHighDetail,
      evidence: {
        intendedUse: 'CASUAL_DAILY',
        primarySurface: 'SMOOTH_HARD_SURFACE',
        upperConstruction: 'SYNTHETIC_LEATHER',
        cutProfile: 'HIGH_TOP',
        primarySoleProfile: 'CUPSOLE',
      },
      fitGuidance: {
        sizeSystem: 'EU',
        fitTendency: 'TRUE_TO_SIZE',
        widthProfile: 'REGULAR',
        fitAssistantSupported: true,
        ranges: [],
      },
    })
    vi.spyOn(api, 'stylingAvailability').mockResolvedValue({ available: true })
    let finishStyling!: () => void
    const stylingMock = vi.spyOn(api, 'stylingCheck').mockImplementation(() => new Promise(resolve => {
      finishStyling = () => resolve({
        status: 'ANALYZED',
        outfitObserved: 'Quần tây xám đậm và áo sơ mi trắng',
        compatibilityLevel: 'MEDIUM',
        reasons: ['Cổ cao hơi kén ống quần tây slim.'],
        stylingAdvice: 'Cân nhắc phiên bản cổ thấp để ống quần rủ tự nhiên hơn.',
        alternatives: [{ id: 'court-classic', name: 'Court Classic', category: 'Court', fromAmount: 1490000, image: '/products/court-classic.png' }],
      })
    }))

    await mount(productComponent, '/products/court-high')
    expect(text(root)).toContain(t('High-cut collar frames the ankle cleanly.'))
    expect(text(root)).toContain(t('Outfit & lookbook'))

    const smartTab = find(root, target => target.tag === 'button' && text(target) === t('Smart / Chinos'))!
    ;(smartTab.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain(t('Works with care'))

    const fitEntry = find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!
    ;(fitEntry.props.onClick as () => void)()
    await settle()

    const usualMethod = find(root, target => target.tag === 'button' && text(target).startsWith(t('I know my usual size')))!
    ;(usualMethod.props.onClick as () => void)()
    await settle()
    const sizeSelect = find(root, target => target.props.id === 'fit-usual-size')!
    ;(sizeSelect.props.onChange as (event: unknown) => void)({ target: { value: '40' } })
    const tightRadio = find(root, target => target.tag === 'input' && target.props.name === 'fit-perception' && target.props.value === 'TIGHT')!
    ;(tightRadio.props.onChange as () => void)()
    const wideRadio = find(root, target => target.tag === 'input' && target.props.name === 'fit-shape' && target.props.value === 'WIDE_HIGH')!
    ;(wideRadio.props.onChange as () => void)()
    await settle()
    const showStart = find(root, target => target.tag === 'button' && text(target) === t('Show my starting point'))!
    ;(showStart.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('EU 41')

    const goStyling = find(root, target => target.tag === 'button' && text(target) === t('Check outfit with photo (AI)')
      && !String(target.props.class).includes('lookbook-photo-entry'))!
    ;(goStyling.props.onClick as () => void)()
    await settle()
    const outfitInput = find(root, target => target.tag === 'input' && target.props.id === 'styling-photo-input')!
    const fakePhoto = new File(['png-bytes'], 'outfit.png', { type: 'image/png' })
    const bitmap = { width: 100, height: 120, close: vi.fn() }
    vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue(bitmap))
    vi.stubGlobal('document', { createElement: () => ({ getContext: () => ({ drawImage: vi.fn() }),
      toBlob: (done: (blob: Blob) => void) => done(new Blob(['encoded'], { type: 'image/jpeg' })) }) })
    ;(outfitInput.props.onChange as (event: unknown) => void)({ target: { files: [fakePhoto], value: '' } })
    await settle()
    expect(stylingMock).not.toHaveBeenCalled()
    expect(text(root)).toContain('third-party AI provider')
    const submit = find(root, target => target.tag === 'button' && text(target) === t('Send photo for AI analysis'))!
    const pending = (submit.props.onClick as () => Promise<void>)()
    await settle()
    const waitingCard = find(root, target => target.props.class === 'styling-wait-card')!
    expect(text(waitingCard)).toContain('Jeans')
    expect(text(waitingCard)).toContain(t('Pause slideshow'))
    expect(find(waitingCard, target => target.tag === 'img')?.props.src).toBe('/products/outfit-denim-posed.jpg')
    const chinos = find(waitingCard, target => target.tag === 'button' && text(target) === 'Chinos')!
    ;(chinos.props.onClick as () => void)()
    await settle()
    expect(chinos.props['aria-pressed']).toBe(true)
    expect(find(waitingCard, target => target.tag === 'img')?.props.src).toBe('/products/outfit-chinos-posed.jpg')
    expect(text(waitingCard)).toContain('Pair a light blue shirt with beige chinos and cream sneakers.')
    expect(text(waitingCard)).toContain(t('Play slideshow'))
    const play = find(waitingCard, target => target.tag === 'button' && text(target) === t('Play slideshow'))!
    ;(play.props.onClick as () => void)()
    await settle()
    expect(text(waitingCard)).toContain(t('Pause slideshow'))
    finishStyling()
    await pending
    await settle()

    expect(stylingMock).toHaveBeenCalledWith('court-high', expect.objectContaining({ name: 'outfit.jpg', type: 'image/jpeg' }), 'en', expect.any(AbortSignal))
    expect(bitmap.close).toHaveBeenCalledOnce()
    expect(text(root)).toContain(t('Your outfit result is ready'))
    expect(text(waitingCard)).toContain(t('Play slideshow'))
    expect(text(root)).not.toContain('Quần tây xám đậm và áo sơ mi trắng')
    expect(chinos.props['aria-pressed']).toBe(true)
    const reveal = find(root, target => target.tag === 'button' && text(target) === t('See your outfit result'))!
    ;(reveal.props.onClick as () => void)()
    await settle()
    expect(text(root)).toContain('Quần tây xám đậm và áo sơ mi trắng')
    expect(text(root)).toContain('Court Classic')
  })

  it('opens outfit styling beside the lookbook for a product without size guidance', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...courtHighDetail, name: 'Daily Canvas', fitSupported: false, fitGuidance: null })
    const availability = vi.spyOn(api, 'stylingAvailability').mockResolvedValue({ available: true })
    const upload = vi.spyOn(api, 'stylingCheck')
    await mount(productComponent, '/products/court-high')
    expect(availability).toHaveBeenCalledOnce()
    const entry = find(root, target => target.tag === 'button' && target.props.class === 'text-button lookbook-photo-entry')!
    expect(text(entry)).toBe(t('Check outfit with photo (AI)'))
    expect(entry.props['aria-expanded']).toBe(false)
    ;(entry.props.onClick as () => void)()
    await settle()
    expect(entry.props['aria-expanded']).toBe(true)
    expect(find(root, target => target.props.id === 'styling-photo-input')).toBeDefined()
    expect(find(root, target => target.props.id === 'fit-usual-size')).toBeUndefined()
    const chooseSize = find(root, target => target.tag === 'button' && text(target) === t('Choose a size')
      && String(target.props.class).includes('fit-method-switch'))!
    ;(chooseSize.props.onClick as () => void)()
    await settle()
    expect(entry.props['aria-expanded']).toBe(false)
    expect(find(root, target => target.props.id === 'styling-photo-input')).toBeUndefined()
    expect(upload).not.toHaveBeenCalled()
  })

  it.each(['close during processing', 'encoding failure', 'switch to usual size', 'provider timeout'])('handles outfit photo analysis on %s', async scenario => {
    vi.spyOn(api, 'product').mockResolvedValue(courtHighDetail)
    vi.spyOn(api, 'stylingAvailability').mockResolvedValue({ available: true })
    const stylingMock = vi.spyOn(api, 'stylingCheck')
    let finishRequest!: (result: Awaited<ReturnType<typeof api.stylingCheck>>) => void
    stylingMock.mockImplementation(() => new Promise(resolve => { finishRequest = resolve }))
    await mount(productComponent, '/products/court-high')
    const open = find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!
    ;(open.props.onClick as () => void)()
    await settle()
    const styling = find(root, target => target.tag === 'button' && text(target).startsWith(t('Check outfit with photo (AI)')))!
    ;(styling.props.onClick as () => void)()
    await settle()

    const input = find(root, target => target.props.id === 'styling-photo-input')!
    const select = input.props.onChange as (event: unknown) => void
    select({ target: { files: [new File([new Uint8Array(2 * 1024 * 1024 + 1)], 'large.png', { type: 'image/png' })], value: '' } })
    await settle()
    expect(find(root, target => target.tag === 'button' && text(target) === t('Send photo for AI analysis'))?.props.disabled).toBe(true)

    select({ target: { files: [new File(['original'], 'outfit.png', { type: 'image/png' })], value: '' } })
    await settle()
    let finishEncoding!: (blob: Blob | null) => void
    vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue({ width: 100, height: 120, close: vi.fn() }))
    vi.stubGlobal('document', { createElement: () => ({ getContext: () => ({ drawImage: vi.fn() }),
      toBlob: (done: (blob: Blob | null) => void) => { finishEncoding = done } }) })
    const submit = find(root, target => target.tag === 'button' && text(target) === t('Send photo for AI analysis'))!
    const pending = (submit.props.onClick as () => Promise<void>)()
    await settle()
    if (scenario === 'switch to usual size' || scenario === 'provider timeout') {
      finishEncoding(new Blob(['encoded'], { type: 'image/jpeg' }))
      await settle()
      const signal = stylingMock.mock.calls[0]?.[3]
      expect(signal?.aborted).toBe(false)

      if (scenario === 'provider timeout') {
        finishRequest({ status: 'UNAVAILABLE', unavailableReason: 'TIMEOUT', reasons: [], alternatives: [] })
        await pending
        await settle()
        expect(text(root)).toContain(t('The outfit check did not finish.'))
        expect(find(root, target => target.props.class === 'styling-wait-card')).toBeDefined()
        const retry = find(root, target => target.tag === 'button' && text(target) === t('Try another outfit photo'))!
        ;(retry.props.onClick as () => void)()
        await settle()
        expect(find(root, target => target.props.id === 'styling-photo-input')).toBeDefined()
        return
      }

      const useUsualSize = find(root, target => target.tag === 'button' && text(target) === t('Use my usual size instead'))!
      ;(useUsualSize.props.onClick as () => void)()
      expect(signal?.aborted).toBe(true)
      finishRequest({ status: 'UNAVAILABLE', unavailableReason: 'TIMEOUT', reasons: [], alternatives: [] })
      await pending
      await settle()
      expect(find(root, target => target.tag === 'select' && target.props.id === 'fit-usual-size')).toBeDefined()
      return
    }
    if (scenario === 'close during processing') {
      const close = find(root, target => target.tag === 'button' && text(target) === t('Close'))!
      ;(close.props.onClick as () => void)()
      await settle()
      finishEncoding(new Blob(['encoded'], { type: 'image/jpeg' }))
    } else finishEncoding(null)

    await pending
    expect(stylingMock).not.toHaveBeenCalled()
  })

  it.each(['disabled', 'unreachable'])('keeps usual sizing and A4 guidance when outfit styling is %s', async status => {
    vi.spyOn(api, 'product').mockResolvedValue(courtHighDetail)
    const availability = vi.spyOn(api, 'stylingAvailability')
    if (status === 'disabled') availability.mockResolvedValue({ available: false })
    else availability.mockRejectedValue(new Error('Temporarily unavailable'))
    const upload = vi.spyOn(api, 'stylingCheck')
    await mount(productComponent, '/products/court-high')
    expect(availability).toHaveBeenCalledOnce()
    const open = find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!
    ;(open.props.onClick as () => void)()
    await settle()
    expect(availability).toHaveBeenCalledOnce()
    expect(text(root)).toContain(t('I know my usual size'))
    expect(text(root)).toContain(t('Measure with a photo'))
    expect(text(root)).not.toContain(t('Check outfit with photo (AI)'))
    expect(upload).not.toHaveBeenCalled()
  })

  it('triggers occasion discovery shortcuts cleanly on the catalog page', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([shoeSummary('ch', 'Court High', 1690000)])
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'running under 2 million',
      results: [shoeSummary('mr', 'Metro Runner', 1490000, 'Running', 'Metro Motion')],
      suggestions: [],
      interpreted: { colors: [], categories: ['RUNNING'], maximumPrice: 2000000, skuLookup: false },
    })

    const router = await mount(catalogComponent, '/')
    const shortcut = find(root, target => String(target.props.class).includes('occasion-chip') && text(target) === t('Running under 2M'))!
    await (shortcut.props.onClick as () => Promise<void>)()
    await settle()

    expect(router.currentRoute.value.query.q).toBe('running under 2 million')
    expect(api.discovery).toHaveBeenCalledWith('running under 2 million')
  })

  it('uses Vietnamese query strings for discovery chips in vi-VN, carries interpreted size to PDP, and scrolls to selection on Fit apply', async () => {
    setLocale('vi-VN')
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([shoeSummary('ch', 'Court High', 1690000)])
    vi.spyOn(api, 'discovery')
      .mockResolvedValueOnce({
        query: 'chạy bộ dưới 2 triệu',
        results: [shoeSummary('mr', 'Metro Runner', 1490000, 'Running', 'Metro Motion')],
        suggestions: [],
        interpreted: { colors: [], categories: ['RUNNING'], maximumPrice: 2000000, skuLookup: false },
      })
      .mockResolvedValueOnce({
        query: '41',
        results: [shoeSummary('court-high', 'Court High', 1690000)],
        suggestions: [],
        interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false, sizes: ['41'] },
      })
    vi.spyOn(api, 'product').mockResolvedValue(courtHighDetail)
    vi.spyOn(api, 'stylingAvailability').mockResolvedValue({ available: false })

    const router = await mount(catalogComponent, '/')
    const shortcut = find(root, target => String(target.props.class).includes('occasion-chip') && text(target) === t('Running under 2M'))!
    await (shortcut.props.onClick as () => Promise<void>)()
    await settle()
    expect(router.currentRoute.value.query.q).toBe('chạy bộ dưới 2 triệu')
    expect(api.discovery).toHaveBeenCalledWith('chạy bộ dưới 2 triệu')

    await router.push('/?q=41')
    await settle()
    const cardLink = find(root, target => target.props.class === 'product-card')!
    expect(String(cardLink.props.href)).toBe('/products/court-high?q=41&size=41')
    app?.unmount()

    setLocale('en')
    await mount(productComponent, '/products/court-high?q=41&size=41')
    const heading = find(root, target => target.props.id === 'variant-heading')!
    const scrollIntoView = vi.fn()
    ;(heading as unknown as { scrollIntoView: () => void }).scrollIntoView = scrollIntoView
    expect(text(root)).toContain('Size 41 · Chalk')

    const openFit = find(root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!
    ;(openFit.props.onClick as () => void)()
    await settle()
    ;(find(root, target => target.tag === 'button' && text(target).includes(t('I know my usual size')))!.props.onClick as () => void)()
    await settle()
    ;(find(root, target => target.props.id === 'fit-usual-size')!.props.onChange as (e: unknown) => void)({ target: { value: '40' } })
    ;(find(root, target => target.tag === 'input' && target.props.name === 'fit-perception' && target.props.value === 'ABOUT_RIGHT')!.props.onChange as () => void)()
    await settle()
    ;(find(root, target => target.tag === 'button' && text(target) === t('Show my starting point'))!.props.onClick as () => void)()
    await settle()
    ;(find(root, target => target.tag === 'button' && text(target) === t('Apply EU {size}', { size: '40' }))!.props.onClick as () => void)()
    await settle()

    expect(text(root)).toContain('Size 40 · Chalk')
    expect(scrollIntoView).toHaveBeenCalled()
    expect(heading.focus).toHaveBeenCalled()
  })

  it('distinguishes CODE vs CLAIMABLE offer labels on OffersView', async () => {
    vi.spyOn(api, 'publicOffers').mockResolvedValue({
      items: [
        {
          familyId: 'fam-code', acquisitionMode: 'CODE', name: 'VIP Code', customerSummary: 'Enter code',
          customerTerms: 'Terms', effectType: 'ORDER_FIXED', fixedAmount: 100000, validFrom: '2026-01-01T00:00:00Z',
          claimable: false, code: 'VIP100',
        },
        {
          familyId: 'fam-claim', acquisitionMode: 'CLAIMABLE', name: 'Saveable Deal', customerSummary: 'Save offer',
          customerTerms: 'Terms', effectType: 'ORDER_PERCENT', percentageValue: 10, validFrom: '2026-01-01T00:00:00Z',
          claimable: true,
        },
      ],
      page: 0, size: 20, hasNext: false,
    })

    await mount(offersComponent, '/promotions')
    expect(text(root)).toContain(t('Use code in cart'))
    expect(text(root)).toContain(t('Save to use later'))
  })

  it('carries interpreted single EU size when selecting a product from search autocomplete', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([shoeSummary('court-high', 'Court High', 1690000)])
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'size 41',
      results: [shoeSummary('court-high', 'Court High', 1690000)],
      suggestions: [],
      interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false, sizes: ['41'] },
    })
    vi.spyOn(api, 'product').mockResolvedValue(courtHighDetail)
    vi.spyOn(api, 'stylingAvailability').mockResolvedValue({ available: false })

    const router = await mount(catalogComponent, '/')
    vi.useFakeTimers()
    try {
      const searchInput = find(root, target => target.props.id === 'product-search')!
      ;(searchInput.props.onInput as (event: unknown) => void)({ target: { value: 'size 41' } })
      await vi.advanceTimersByTimeAsync(250)
      await settle()

      const suggestion = find(root, target => target.tag === 'li' && target.props.role === 'option')!
      ;(suggestion.props.onClick as () => void)()
      await vi.advanceTimersByTimeAsync(0)
      await settle()

      expect(router.currentRoute.value.path).toBe('/products/court-high')
      expect(router.currentRoute.value.query).toEqual({ q: 'size 41', size: '41' })
    } finally {
      vi.useRealTimers()
    }
  })

  it('hides mobile purchase bar when selection-panel intersects, drops unmatched ?size=, and preserves smooth scroll with preventScroll focus', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({
      query: 'size 47',
      results: [],
      suggestions: [shoeSummary('court-high', 'Court High', 1690000)],
      interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false, sizes: ['47'] },
    })
    vi.spyOn(api, 'product').mockResolvedValue(courtHighDetail)
    vi.spyOn(api, 'stylingAvailability').mockResolvedValue({ available: false })

    await mount(catalogComponent, '/?q=size%2047')
    const suggestionCard = find(root, target => target.props.class === 'product-card')!
    expect(String(suggestionCard.props.href)).toBe('/products/court-high?q=size+47')
    app?.unmount()

    let observerCallback: ((entries: Array<{ isIntersecting: boolean }>) => void) | undefined
    vi.stubGlobal('IntersectionObserver', class {
      constructor(cb: (entries: Array<{ isIntersecting: boolean }>) => void) { observerCallback = cb }
      observe() {}
      disconnect() {}
    })

    await mount(productComponent, '/products/court-high?size=99')
    expect(text(root)).not.toContain(t('Size unavailable'))
    expect(text(root)).toContain(t('Choose a size to add'))

    observerCallback?.([{ isIntersecting: true }])
    await settle()
    expect(find(root, target => target.props.class === 'mobile-purchase-bar')?.props.hidden).toBe(true)

    observerCallback?.([{ isIntersecting: false }])
    await settle()
    expect(find(root, target => target.props.class === 'mobile-purchase-bar')?.props.hidden).toBeUndefined()

    const heading = find(root, target => target.props.id === 'variant-heading')!
    const scrollIntoView = vi.fn()
    ;(heading as unknown as { scrollIntoView: () => void }).scrollIntoView = scrollIntoView
    const stickyAction = find(root, target => String(target.props.class).includes('mobile-purchase-action'))!
    ;(stickyAction.props.onClick as () => void)()
    await settle()
    expect(scrollIntoView).toHaveBeenCalled()
    expect(heading.focus).toHaveBeenCalledWith({ preventScroll: true })
  })
})
