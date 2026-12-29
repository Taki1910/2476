import { describe, expect, it, vi } from 'vitest'
import VouchersView from './views/VouchersView.vue'
import vouchersSource from './views/VouchersView.vue?raw'
import { api, ApiError, type CartQuote, type Order, type ProductDetail } from './api'
import { cart } from './cart'
import { session } from './session'
import { setLocale, t } from './i18n'
import {
  A, cartComponent, catalogComponent, click, clientComponent, env, find, findAll,
  fitProduct, fitSuccess, installCartFlowHooks, mount, node, order, orderComponent,
  paymentResultComponent, productComponent, quote, registerComponent, settle, text,
} from './test-helpers/cart-flow-harness'

installCartFlowHooks()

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
    expect(text(env.root)).toContain('Lite Runner')
    expect(text(env.root)).not.toContain('DEMO-LR-41')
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
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Cancel unpaid order'))).toBeDefined()
    await click('Cancel unpaid order')
    expect(text(env.root)).toContain(t('Cancel unpaid order {reference}?', { reference: 'SC-UNPAID1' }))
    await click('Yes, cancel order')
    expect(cancelSpy).toHaveBeenCalledWith('unpaid-1')
    expect(text(env.root)).toContain(t('Order cancelled'))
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
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Resume refund confirmation'))).toBeUndefined()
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
    ;(find(env.root, target => target.props.id === 'delivery-province')!.props.onChange as (event: unknown) => void)({ target: { value: '79' } })
    await settle()
    ;(find(env.root, target => target.props.id === 'delivery-district')!.props.onChange as (event: unknown) => void)({ target: { value: '760' } })
    await settle()
    ;(find(env.root, target => target.props.id === 'delivery-ward')!.props.onChange as (event: unknown) => void)({ target: { value: '26740' } })
    await settle()
    await click('Sign in to see your current total')
    expect(sessionStore.get('shoe-commerce:guest-delivery-area')).toContain('"wardCode":"26740"')
    env.app.unmount()

    session.account = { accountId: 'owner', login: 'customer', roles: [], permissions: ['ORDER_PLACE'] }
    cart.owner = 'owner'
    await mount(cartComponent, '/cart')
    expect((find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.checked)).toBe(true)
    expect(find(env.root, target => target.props.id === 'delivery-province')!.props.value).toBe('79')
    expect(find(env.root, target => target.props.id === 'delivery-district')!.props.value).toBe('760')
    expect(find(env.root, target => target.props.id === 'delivery-ward')!.props.value).toBe('26740')
    expect(sessionStore.has('shoe-commerce:guest-delivery-area')).toBe(false)
    expect(sessionStore.get('shoe-commerce:delivery-draft:owner')).toContain('"wardCode":"26740"')
    env.app.unmount()

    await mount(cartComponent, '/cart')
    expect((find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.checked)).toBe(true)
    ;(find(env.root, target => target.tag === 'input' && target.props.value === 'PICKUP')!.props.onChange as () => void)()
    await settle()
    expect(sessionStore.has('shoe-commerce:delivery-draft:owner')).toBe(false)
    env.app.unmount()

    await mount(cartComponent, '/cart')
    expect((find(env.root, target => target.tag === 'input' && target.props.value === 'PICKUP')!.props.checked)).toBe(true)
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

    const swatches = findAll(env.root, target => String(target.props.class).includes('color-swatch'))
    expect(swatches).toHaveLength(2)
    expect(String((swatches[0].props.style as Record<string, string>).background)).toContain('linear-gradient')
    expect((swatches[1].props.style as Record<string, string>).backgroundColor).toBe('#6c4932')

    const swatchBoard = find(env.root, target => String(target.props.class).includes('lookbook-swatch-board'))
    expect(swatchBoard).toBeDefined()
    expect(findAll(swatchBoard!, target => String(target.props.class).includes('lookbook-swatch-chip')).length).toBeGreaterThanOrEqual(3)
    expect(find(env.root, target => target.tag === 'img' && String(target.props.src).includes('/products/outfit-'))).toBeUndefined()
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
    expect(text(env.root)).toContain('EU 40–44')
    expect(text(env.root)).toContain('Matched: EU 44')
  })

  it('shows the minimum 12-character password hint on RegisterView', async () => {
    await mount(registerComponent, '/register')
    expect(text(env.root)).toContain('At least 12 characters.')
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
    expect(text(env.root)).toContain('-10%')
    expect(text(env.root)).toContain('1,341,000')
    expect(text(env.root)).toContain('1,490,000')
    env.app.unmount()

    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      pricing: { state: 'SINGLE', minimumAmount: 1490000, maximumAmount: 1490000, currency: 'VND' },
      activePromotion: promo,
    })
    await mount(productComponent, '/products/fit-product')
    expect(text(env.root)).toContain('1,341,000')
    expect(text(env.root)).toContain('1,490,000')
    expect(text(env.root)).toContain('Court Weekend')
  })

  it('renders live free shipping progress bar only when relevant and unlocks when threshold is met in CartView', async () => {
    vi.spyOn(api, 'shippingBenefits').mockResolvedValue({ freeShippingThreshold: 1500000, promotionName: 'Free shipping over 1.5M' })
    cart.items = [{
      productId: 'cc-1', productName: 'Court Classic', variantId: A, sku: 'DEMO-CC-40',
      size: '40', color: 'White / Black', image: null, amount: 1200000, currency: 'VND', quantity: 1,
    }]
    await mount(cartComponent, '/cart')
    expect(text(env.root)).not.toContain('Add 300,000\u00a0₫ more for free delivery')

    const deliveryRadio = find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!
    ;(deliveryRadio.props.onChange as () => void)()
    await settle()
    expect(text(env.root)).toContain('Add 300,000\u00a0₫ more for free delivery')
    expect(text(env.root)).toContain('Browse available offers')
    env.app.unmount()

    session.account = undefined
    cart.owner = null
    cart.items = [{
      productId: 'cc-1', productName: 'Court Classic', variantId: A, sku: 'DEMO-CC-40',
      size: '40', color: 'White / Black', image: null, amount: 1600000, currency: 'VND', quantity: 1,
    }]
    await mount(cartComponent, '/cart')
    expect(text(env.root)).toContain('Eligible for free delivery!')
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
    const sticky = find(env.root, target => target.props.class === 'mobile-purchase-bar')!
    expect(text(sticky)).toContain('1,341,000')
    expect(text(sticky)).toContain('1,490,000')

    await click('Add to cart')
    expect(cart.items[0].amount).toBe(1490000)
    expect(cart.items[0].previewDiscountedAmount).toBe(1341000)
    env.app.unmount()

    await mount(cartComponent, '/cart')
    expect(text(env.root)).toContain('1,341,000')
    expect(text(env.root)).toContain('1,490,000')
    env.app.unmount()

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
    const sortSelect = find(env.root, target => target.props.id === 'catalog-sort')!
    ;(sortSelect.props.onChange as (event: unknown) => void)({ target: { value: 'price-asc' } })
    await settle()
    const cardTitles = findAll(env.root, target => target.tag === 'h3').map(node => text(node))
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
    expect(text(env.root)).toContain(t('Checking branches…'))
    await router.push('/products/fit-product?variant=chalk-41')
    await settle()
    expect(check.mock.calls[0][2].aborted).toBe(true)
    expect(text(env.root)).toContain(t('Could not check branch availability.'))
    await click('Try again')
    expect(check).toHaveBeenLastCalledWith(fitProduct.id, 'chalk-41', expect.any(AbortSignal))
    finish([{ ...branch, name: 'Old branch' }])
    await settle()
    const stock = text(find(env.root, target => target.props.class === 'branch-stock')!)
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
    env.app.unmount()
    await mount(productComponent, '/products/fit-product')
    await click('Ink')
    const size40 = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('40'))!
    expect(size40.props.disabled).toBeUndefined()
    expect(size40.props['aria-disabled']).toBe('true')
    ;(size40.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).toContain(t('Available in {color}', { color: t('Chalk') }))
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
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
    expect(text(env.root)).toContain('Your items are held until')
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
        const el = find(env.root, target => target.props.id === id)!
        ;(el.props.onChange as (event: unknown) => void)({ target: { value } })
      }
      select('delivery-province', '79'); await settle()
      select('delivery-district', '760'); await settle()
      select('delivery-ward', 'w1'); await settle()
      await click('Calculate estimate')
      expect(text(env.root)).toContain('Eligible for free delivery after sign-in — estimate above is before offers.')
      env.app.unmount()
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
      ;(find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
      await settle()
      select('delivery-province', '79'); await settle()
      select('delivery-district', '760'); await settle()
      select('delivery-ward', 'w1'); await settle()
      env.app.unmount()

      await mount(cartComponent, '/cart?voucher=fam-180')
      expect(find(env.root, target => target.props.id === 'delivery-province')?.props.value).toBe('79')
      expect(find(env.root, target => target.props.id === 'delivery-district')?.props.value).toBe('760')
      expect(find(env.root, target => target.props.id === 'delivery-ward')?.props.value).toBe('w1')
      expect(text(env.root)).toContain('Deal 180K')
      expect(text(env.root)).toContain('Min.')
      expect(text(env.root)).toContain('1,600,000')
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
    ;(find(env.root, target => target.props.id === 'delivery-province')!.props.onChange as (e: unknown) => void)({ target: { value: '79' } }); await settle()
    ;(find(env.root, target => target.props.id === 'delivery-district')!.props.onChange as (e: unknown) => void)({ target: { value: '760' } }); await settle()
    ;(find(env.root, target => target.props.id === 'delivery-ward')!.props.onChange as (e: unknown) => void)({ target: { value: 'w1' } }); await settle()
    await click('Calculate estimate')
    expect(text(env.root)).toContain(t('Merchandise subtotal (before offers)'))
    env.app.unmount()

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
    expect(find(env.root, target => target.props.id === 'saved-voucher')?.props.value).toBe('claim-21')
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({ type: 'CLAIM', claimId: 'claim-21' })

    await click('Remove offer')
    expect(vi.mocked(api.cartQuote).mock.calls[1][2]).toEqual({ type: 'NONE' })
    expect(find(env.root, target => target.props.id === 'saved-voucher')?.props.value).toBe('')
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
    expect(text(env.root)).toContain('12 Simulation Street, Zone A, Demo City')
    expect(text(env.root)).toContain(`${t('Free shipping')} · Freeship Demo`)
    expect(text(env.root)).toContain(t('We will start preparing your order now. Wait until the order status shows Ready for pickup before heading to the store.'))
    const trackLink = find(env.root, target => target.tag === 'a' && text(target) === t('Track order'))!
    expect(String(trackLink.props.class)).toContain('primary-button')
    env.app.unmount()

    await mount(paymentResultComponent, '/payment/result?attemptId=att-ready')
    expect(text(env.root)).toContain(t('Collect it at {location} and bring your order reference.', { location: `${t('Sales floor')} (FLOOR)` }))
    expect(text(env.root)).not.toContain(t('We will start preparing your order now. Wait until the order status shows Ready for pickup before heading to the store.'))
    expect(text(env.root)).toContain('12 Simulation Street, Zone A, Demo City')
    env.app.unmount()

    await mount(paymentResultComponent, '/payment/result?attemptId=att-picked')
    expect(text(env.root)).toContain(t('The store recorded physical handover. Cancellation is no longer available.'))
    expect(text(env.root)).not.toContain(t('We will start preparing your order now. Wait until the order status shows Ready for pickup before heading to the store.'))
    expect(text(env.root)).not.toContain('12 Simulation Street, Zone A, Demo City')
    env.app.unmount()

    await mount(paymentResultComponent, '/payment/result?attemptId=att-review')
    expect(text(env.root)).toContain('1900 636 820')
    expect(text(env.root)).toContain('support@shoecommerce.vn')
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
    expect(text(env.root)).toContain(t('Minimum spend'))
    expect(text(env.root)).toContain('1,500,000')
    expect(text(env.root)).toContain(t('Ends'))
    env.app.unmount()

    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue(fitSuccess)
    await mount(productComponent, '/products/fit-product')
    ;(find(env.root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!.props.onClick as () => void)()
    await settle()
    ;(find(env.root, target => target.tag === 'button' && text(target).startsWith(t('Measure with a photo')))!.props.onClick as () => void)()
    await settle()
    ;(find(env.root, target => target.tag === 'input' && target.props.id === 'fit-photo-input')!.props.onChange as (event: Event) => void)({ target: { files: [new Blob(['image'], { type: 'image/png' }) as File] } } as unknown as Event)
    await settle()
    await click('Use this photo')
    expect(text(env.root)).toContain(t('Foot length'))
    expect(text(env.root)).toContain('250.6 mm')
    expect(text(env.root)).toContain(t('Foot width'))
    expect(text(env.root)).toContain('97.8 mm')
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
      expect(find(env.root, target => target.props.id === 'delivery-district')?.props.value).toBe('760')
      expect(store.get('shoe-commerce:delivery-draft:owner')).toContain('"wardCode":"w1"')
      await click('Choose a ward using the new address format')
      await settle()
      expect(api.wards).toHaveBeenLastCalledWith('79', 'VN79')
      expect(find(env.root, target => target.props.id === 'delivery-district')).toBeUndefined()
      const newWard = find(env.root, target => target.props.id === 'delivery-ward')!
      expect(newWard.props.value).toBe('')
      ;(newWard.props.onChange as (event: unknown) => void)({ target: { value: 'w1' } })
      await settle()
      let expiredOption = find(env.root, target => target.tag === 'option' && text(target).includes('Expired Deal'))!
      expect(text(expiredOption)).toContain('Expired')
      expect(text(expiredOption)).not.toContain('EXPIRED')
      expect(text(env.root)).toContain('This offer is unavailable. Choose another offer or continue without one.')

      setLocale('vi-VN')
      await settle()
      expiredOption = find(env.root, target => target.tag === 'option' && text(target).includes('Expired Deal'))!
      expect(text(expiredOption)).toContain('Đã hết hạn')
      expect(text(expiredOption)).not.toContain('Hết hàng')
      expect(text(env.root)).toContain('Ưu đãi này không khả dụng. Hãy chọn ưu đãi khác hoặc tiếp tục không dùng ưu đãi.')

      setLocale('en')
      await settle()
      await click('Check price & availability')
      for (const [id, value] of [['receiver-name', 'Nguyen Van A'], ['receiver-phone', '0900000000'], ['delivery-address-line', '12 Nguyen Hue']] as const) {
        ;(find(env.root, target => target.props.id === id)!.props.onInput as (event: unknown) => void)({ target: { value } })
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

    const removeBtn = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('cart-remove-button'))!
    expect(removeBtn).toBeDefined()
    ;(removeBtn.props.onClick as () => void)()
    await settle()

    // Inline confirmation appears without removing the item yet
    expect(cart.items).toHaveLength(1)
    expect(text(env.root)).toContain(t('Remove this item?'))
    expect(text(env.root)).toContain(t('Confirm remove'))

    // Cancel keeps the item intact
    await click(t('Cancel'))
    expect(cart.items).toHaveLength(1)
    expect(text(env.root)).not.toContain(t('Remove this item?'))

    // Confirm removes the last item and surfaces Undo above the empty-cart view
    const removeBtnAgain = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('cart-remove-button'))!
    ;(removeBtnAgain.props.onClick as () => void)()
    await settle()
    await click(t('Confirm remove'))
    expect(cart.items).toHaveLength(0)
    expect(text(env.root)).toContain(t('Your cart is empty.'))
    expect(text(env.root)).toContain(t('Undo'))

    // Undo restores the item and its exact quantity
    await click(t('Undo'))
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe(A)
    expect(cart.items[0].quantity).toBe(2)
    expect(text(env.root)).not.toContain(t('Undo'))
  })
})
