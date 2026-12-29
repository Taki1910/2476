import { operationsApi } from './operations-api'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import VouchersView from './views/VouchersView.vue'
import vouchersSource from './views/VouchersView.vue?raw'
import PickupDetailView from './views/PickupDetailView.vue'
import pickupDetailSource from './views/PickupDetailView.vue?raw'
import { api, ApiError, type CartQuote, type GeoReference, type ProductSummary, type SavedVoucher } from './api'
import { activateCart, addToCart, cart, setCartQuantity } from './cart'
import { readCheckout } from './checkout'
import { formatVnd } from './format'
import { session } from './session'
import { setLocale, t } from './i18n'
import {
  A, B, cartComponent, catalogComponent, click, clientComponent, deferred, env,
  find, findAll, fitProduct, installCartFlowHooks, mount, node, order,
  paymentResultComponent, productComponent, quote, registerComponent, settle,
  shippingRulesComponent, text,
} from './test-helpers/cart-flow-harness'

installCartFlowHooks()

describe('cart view interaction', () => {
  it.each(['en', 'vi-VN'] as const)('keeps the guest cart review-only before sign-in in %s', async language => {
    setLocale(language)
    session.account = undefined
    cart.owner = null
    const pendingStateWrite = vi.fn()
    vi.stubGlobal('sessionStorage', { getItem: vi.fn(), setItem: pendingStateWrite, removeItem: vi.fn() })

    const router = await mount()
    const rendered = text(env.root)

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
    expect(find(env.root, target => target.props.type === 'radio')).toBeUndefined()
    expect(find(env.root, target => target.props.id === 'saved-voucher')).toBeUndefined()
    expect(find(env.root, target => target.props.id === 'voucher-code')).toBeUndefined()
    expect(api.cartQuote).not.toHaveBeenCalled()
    expect(api.savedVouchers).not.toHaveBeenCalled()

    const signIn = find(env.root, target => target.tag === 'button' && text(target) === t('Sign in to see your current total'))!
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

    expect(text(env.root).split(t('How should we fulfill this order?'))).toHaveLength(2)
    expect(find(env.root, target => target.props.id === 'pickup-location')).toBeDefined()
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
    expect(text(env.root)).toContain(t('12 Simulation Street, Zone A, Demo City'))
    const select = find(env.root, target => target.props.id === 'pickup-location')!
    const change = select.props.onChange as (event: unknown) => void
    change({ target: { value: stock } })
    await settle()
    expect(text(env.root)).toContain(t('24 Simulation Street, Zone B, Demo City'))
    expect(text(env.root)).toContain(t('Use Gate B and show your order reference at the visitor desk.'))
    change({ target: { value: 'other-location' } })
    await settle()
    expect(text(env.root)).not.toContain(t('Demo pickup address'))
  })
  it.each([true, false])('selects wards directly while preserving the request format (guest %s)', async guest => {
    if (guest) { session.account = undefined; cart.owner = null }
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'TP.HCM' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'Quận 1' }, { code: 'VN79', label: 'TP.HCM' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'w1', label: 'Sài Gòn' }])
    const estimate = vi.spyOn(api, 'shippingEstimate').mockReturnValue(new Promise(() => {}))
    await mount()
    if (guest) await click('Estimate delivery before signing in')
    else (find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
    await settle()
    for (const [field, value] of [['delivery-province', '79'], ['delivery-ward', 'w1']]) {
      expect(find(env.root, target => target.props.id === 'delivery-district')).toBeUndefined()
      const select = find(env.root, target => target.props.id === field)!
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
      const select = find(env.root, target => target.props.id === `delivery-${field}`)!
      ;(select.props.onChange as (event: unknown) => void)({ target: { value } })
      await settle()
    }
    expect(find(env.root, target => target.props.id === 'receiver-name')).toBeUndefined()
    await click('Calculate estimate')
    expect(estimate.mock.calls[0][1]).toEqual({ destinationProvinceCode: '79', destinationDistrictCode: '760', destinationWardCode: 'DEMO-760-01' })
    pending.resolve({ currency: 'VND', calculatedAt: '2026-12-01T02:00:00Z', merchandiseAmount: 550000, shippingFeeAmount: 80000, estimatedTotalAmount: 630000, deliveryDays: { min: 3, max: 5 } })
    await settle()
    expect(text(env.root)).toContain(t('Estimated total before offers'))
    expect(text(env.root)).toContain(formatVnd(630000))
    expect(text(env.root)).toContain(t('Estimated delivery in {min}–{max} days', { min: 3, max: 5 }))
    expect(api.cartQuote).not.toHaveBeenCalled()
    expect(api.cartCheckout).not.toHaveBeenCalled()
    cart.items[1].quantity = 3
    await settle()
    expect(text(env.root)).not.toContain(t('Estimated total before offers'))
  })
  it('quotes delivery using area alone and requires recipient details before checkout', async () => {
    vi.spyOn(api, 'provinces').mockResolvedValue([{ code: '79', label: 'Ho Chi Minh City' }])
    vi.spyOn(api, 'districts').mockResolvedValue([{ code: '760', label: 'District 1' }])
    vi.spyOn(api, 'wards').mockResolvedValue([{ code: 'DEMO-760-01', label: 'Ben Nghe Ward' }])
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(400, 'DELIVERY_ADDRESS_INVALID', 'private detail', undefined, undefined, { addressLine: 'INVALID' }))
    await mount()
    ;(find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
    await settle()
    ;(find(env.root, target => target.props.id === 'delivery-province')!.props.onChange as (event: unknown) => void)({ target: { value: '79' } })
    await settle()
    ;(find(env.root, target => target.props.id === 'delivery-district')!.props.onChange as (event: unknown) => void)({ target: { value: '760' } })
    await settle()
    await click('Check price & availability')
    expect(api.cartQuote).not.toHaveBeenCalled()
    expect(text(env.root)).toContain(t('Choose a valid ward.'))
    ;(find(env.root, target => target.props.id === 'delivery-ward')!.props.onChange as (event: unknown) => void)({ target: { value: 'DEMO-760-01' } })
    await settle()
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.calls[0][1]).toEqual({
      type: 'DELIVERY', destinationProvinceCode: '79', destinationDistrictCode: '760', destinationWardCode: 'DEMO-760-01',
    })
    const confirm = find(env.root, node => node.tag === 'button' && text(node) === t('Confirm total & create order'))!
    expect(confirm.props.disabled).toBe(true)
    expect(text(env.root)).toContain(t('Complete recipient details to place your order.'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
    for (const [id, value] of [['receiver-name', 'Nguyen Van A'], ['receiver-phone', '0900000000'], ['delivery-address-line', '12 Nguyen Hue']] as const) {
      ;(find(env.root, target => target.props.id === id)!.props.onInput as (event: unknown) => void)({ target: { value } })
    }
    await settle()
    expect(api.cartQuote).toHaveBeenCalledOnce()
    await click('Confirm total & create order')
    expect(find(env.root, target => target.props.id === 'delivery-address-line')?.props['aria-invalid']).toBe('true')
    expect(text(env.root)).toContain(t('Enter a valid street and house address.'))
    expect(text(env.root)).not.toContain('private detail')
    expect(text(env.root)).toContain(t('Retry saved checkout'))
    ;(find(env.root, target => target.props.id === 'delivery-ward')!.props.onChange as (event: unknown) => void)({ target: { value: 'DEMO-760-02' } })
    await settle()
    expect(text(env.root)).not.toContain(t('Retry saved checkout'))
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.lastCall?.[1]).toMatchObject({ destinationWardCode: 'DEMO-760-02' })
  })
  it('renders stacked item, order, and delivery savings with the authoritative total', async () => {
    const promoted={...quote,fulfillmentType:'DELIVERY' as const,merchandiseAmount:550000,merchandiseDiscountAmount:70000,shippingFeeAmount:80000,shippingDiscountAmount:80000,totalAmount:480000,adjustments:[
      {name:'Item offer',layer:'ITEM',amount:50000},{name:'Order offer',layer:'ORDER_AUTOMATIC',amount:20000},{name:'Delivery offer',layer:'SHIPPING',amount:80000},
    ]} as CartQuote
    vi.mocked(api.cartQuote).mockResolvedValue(promoted)
    await mount();await click('Check price & availability')
    expect(text(env.root)).toContain('Item offer');expect(text(env.root)).toContain('Order offer');expect(text(env.root)).toContain('Delivery offer')
    expect(text(env.root)).toContain(t('Estimated merchandise subtotal')); expect(text(env.root)).toContain('450,000')
    expect(text(env.root)).toContain('550,000');expect(text(env.root)).toContain('50,000');expect(text(env.root)).toContain('20,000');expect(text(env.root)).toContain('80,000');expect(text(env.root)).toContain('480,000')
  })
  it('does not invent a shipping saving for pickup', async () => {
    await mount();await click('Check price & availability')
    expect(text(env.root)).not.toContain(t('Shipping offer'));expect(text(env.root)).not.toContain(t('Free shipping'))
  })
  it('requires a fresh quote after an offer-change conflict', async () => {
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(409,'PROMOTION_QUOTE_STALE','offer changed'))
    await mount();await click('Check price & availability');await click('Confirm total & create order')
    expect(text(env.root)).toContain(t('Automatic offers changed. Request a fresh quote before checkout.'))
    expect(api.cartCheckout).toHaveBeenCalledOnce()
  })
  it('clears a submitted search immediately and ignores the old delayed response', async () => {
    let resolveOld!: (value: Awaited<ReturnType<typeof api.discovery>>) => void
    vi.spyOn(api, 'discovery').mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
      .mockResolvedValue({ query: 'runner', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    vi.spyOn(api, 'products').mockResolvedValue([{ id: A, name: 'Full catalog shoe', fromAmount: 1, availableVariantCount: 1, presentation: null }] as never)
    const router = await mount(catalogComponent, '/?q=court')
    const input = find(env.root, target => target.props.id === 'product-search')!
    await (input.props.onInput as (event: unknown) => Promise<void>)({ target: { value: '   ' } })
    await settle()
    expect(router.currentRoute.value.query.q).toBeUndefined()
    expect(api.products).toHaveBeenLastCalledWith()
    expect(text(env.root)).toContain('Full catalog shoe')
    resolveOld({ query: 'court', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(env.root)).toContain('Full catalog shoe')
    ;(input.props.onInput as (event: unknown) => Promise<void>)({ target: { value: 'runner' } })
    await router.replace({ path: '/', query: { q: 'runner' } })
    await settle()
    expect(router.currentRoute.value.query.q).toBe('runner')
    expect(api.discovery).toHaveBeenLastCalledWith('runner')
    expect(text(env.root)).toContain('Results for “runner”')
  })
  it('debounces draft autocomplete, limits visible options, and keeps submitted results separate', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const products = Array.from({ length: 8 }, (_, index) => ({ id: `${A}-${index}`, name: `Runner ${index}`, availableVariantCount: 1 })) as ProductSummary[]
    vi.spyOn(api, 'discovery').mockResolvedValue({ query: 'runner', results: products, suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(env.root, target => target.props.id === 'product-search')!
    for (const value of ['r', 'run', 'runner']) (input.props.onInput as Function)({ target: { value } })
    await settle()
    expect(api.discovery).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(api.discovery).toHaveBeenCalledTimes(1)
    expect(api.discovery).toHaveBeenCalledWith('runner')
    expect(findAll(env.root, target => target.props.role === 'option')).toHaveLength(6)
    expect(text(env.root)).not.toContain('Results for “runner”')
    vi.useRealTimers()
  })
  it('ignores stale autocomplete success and error after clear, and keeps keyboard focus on input', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const old = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    vi.spyOn(api, 'discovery').mockReturnValueOnce(old.promise).mockResolvedValue({ query: 'court', results: [{ id: A, name: 'Court shoe', availableVariantCount: 1, presentation: null, evidence: null, fitSummary: null }] as ProductSummary[], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250)
    ;(input.props.onInput as Function)({ target: { value: 'court' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    old.reject(new Error('old failure')); await settle()
    expect(text(env.root)).toContain('Court shoe')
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
    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(env.root)).toContain(t('Searching products…'))
    ;(input.props.onKeydown as Function)({ key: 'Escape', preventDefault() {} }); await settle()
    expect(input.props['aria-expanded']).toBe(false)
    old.resolve({ query: 'runner', results: [{ id: A, name: 'Old runner', availableVariantCount: 1 }] as ProductSummary[], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(env.root)).not.toContain('Old runner')
    ;(input.props.onInput as Function)({ target: { value: 'co' } })
    ;(input.props.onInput as Function)({ target: { value: '' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(api.discovery).toHaveBeenCalledTimes(1)
    ;(input.props.onInput as Function)({ target: { value: 'court' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    await router.replace('/?q=court'); await settle()
    expect(input.props['aria-expanded']).toBe(false)
    ;(input.props.onInput as Function)({ target: { value: 'trail' } })
    env.app.unmount()
    await vi.runOnlyPendingTimersAsync()
    expect(api.discovery).toHaveBeenCalledTimes(3)
  })
  it('shows empty and error recovery without changing submitted results, including Vietnamese copy', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValueOnce({ query: 'zz', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }).mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ query: 'zz', results: [], suggestions: [{ id: A, name: 'Nearby shoe', availableVariantCount: 1 }] as ProductSummary[], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'zz' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(env.root)).toContain(t('No suggestions yet. Press Enter to search.'))
    ;(input.props.onInput as Function)({ target: { value: 'zzz' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(env.root)).toContain(t('Suggestions unavailable. Keep typing or search.'))
    setLocale('vi-VN'); await settle()
    expect(text(env.root)).toContain('Chưa tải được gợi ý')
    const retry = find(env.root, target => target.tag === 'button' && text(target) === t('Try again'))!
    ;(retry.props.onClick as Function)()
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(env.root)).toContain('Nearby shoe')
    expect(text(env.root)).toContain('Sản phẩm tương tự')
    expect(text(env.root)).not.toContain('Results for “zzz”')
  })
  it('keeps free Enter submission and Tab editing while ArrowUp selects the last option', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({ query: 'runner', results: [{ id: A, name: 'First shoe', presentation: null, evidence: null, fitSummary: null }, { id: B, name: 'Last shoe', presentation: null, evidence: null, fitSummary: null }] as ProductSummary[], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    const prevent = vi.fn()
    ;(input.props.onKeydown as Function)({ key: 'Enter', preventDefault: prevent })
    ;(input.props.onKeydown as Function)({ key: 'Tab', preventDefault: prevent })
    expect(prevent).not.toHaveBeenCalled()
    const form = find(env.root, target => target.tag === 'form' && target.props.role === 'search')!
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
    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'runner' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    ;(input.props.onInput as Function)({ target: { value: 'court' } })
    await vi.advanceTimersByTimeAsync(250); await settle()
    old.reject(new Error('stale')); await settle()
    expect(text(env.root)).toContain(t('Searching products…'))
    expect(text(env.root)).not.toContain(t('Suggestions unavailable. Keep typing or search.'))
    current.resolve({ query: 'court', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(env.root)).toContain(t('No suggestions yet. Press Enter to search.'))
  })
  it('does not flash an empty autocomplete message while debouncing a keystroke', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    const pending = deferred<Awaited<ReturnType<typeof api.discovery>>>()
    vi.spyOn(api, 'discovery').mockReturnValueOnce(pending.promise)
    await mount(catalogComponent, '/')
    vi.useFakeTimers()
    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as Function)({ target: { value: 'run' } }); await settle()
    expect(text(env.root)).not.toContain(t('No suggestions yet. Press Enter to search.'))
    await vi.advanceTimersByTimeAsync(250); await settle()
    expect(text(env.root)).toContain(t('Searching products…'))
    pending.resolve({ query: 'run', results: [], suggestions: [], interpreted: { colors: [], categories: [], maximumPrice: null, skuLookup: false } }); await settle()
    expect(text(env.root)).toContain(t('No suggestions yet. Press Enter to search.'))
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

    expect(text(env.root)).toContain('Results for “purple trail”')
    expect(text(env.root)).toContain('No exact matches')
    expect(text(env.root)).toContain('You might like')
    expect(text(env.root)).toContain('Available trail shoe')
    expect(api.discovery).toHaveBeenCalledWith('purple trail')
  })
  it('sends selected supported intent filters through the existing q route and discovery API', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([])
    vi.spyOn(api, 'discovery').mockResolvedValue({ query: 'running black under 1500000', results: [], suggestions: [], interpreted: { colors: ['BLACK'], categories: ['RUNNING'], maximumPrice: 1500000, skuLookup: false } })
    const router = await mount(catalogComponent, '/')
    const form = find(env.root, target => target.tag === 'form' && target.props.class === 'storefront-intent-filters')!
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

    expect(text(env.root)).toContain('Results for “second”')
    expect(text(env.root)).not.toContain('Results for “first”')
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

    expect(text(env.root)).toContain('Results for “white running under 2 million”')
    expect(text(env.root)).toContain(`Matched: White · Running · Up to ${formatVnd(2000000)}`)
    const productLink = find(env.root, target => String(target.props.class).includes('product-card'))!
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

    const recovery = find(env.root, target => String(target.props.class).includes('discovery-recovery'))!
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
    expect(findAll(env.root, target => target.props.class === 'product-card')).toHaveLength(6)
    expect(text(env.root)).toContain(t('View all products'))
    expect(text(env.root)).toContain(t('Road running'))

    const input = find(env.root, target => target.props.id === 'product-search')!
    ;(input.props.onInput as (event: unknown) => void)({ target: { value: 'not submitted' } })
    await router.push('/?view=all')
    await settle()
    expect(findAll(env.root, target => target.props.class === 'product-card')).toHaveLength(8)
    expect(text(env.root)).not.toContain(t('View all products'))
    expect(find(env.root, target => target.props.id === 'product-search')!.props.value).toBe('')
    expect(find(env.root, target => target.props.id === 'catalog-heading')!.focus).not.toHaveBeenCalled()
    expect(api.products).toHaveBeenCalledOnce()

    ;(find(env.root, target => target.props.id === 'product-search')!.props.onInput as (event: unknown) => void)({ target: { value: 'another draft' } })
    router.back()
    await vi.waitFor(() => expect(router.currentRoute.value.query.view).toBeUndefined())
    await settle()
    expect(find(env.root, target => target.props.id === 'product-search')!.props.value).toBe('')
    expect(findAll(env.root, target => target.props.class === 'product-card')).toHaveLength(6)
    expect(api.products).toHaveBeenCalledOnce()
  })
  it('guards rapid add activation and announces the current quantity', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, variants: [{ ...fitProduct.variants[1], id: A }], options: [{ color: 'Chalk', sizes: [{ ...fitProduct.options[0].sizes[1], variantId: A }] }] })
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')
    const size = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option'))!
    ;(size.props.onClick as () => void)()
    await settle()
    const add = find(env.root, target => target.tag === 'button' && text(target) === t('Add to cart'))!
    ;(add.props.onClick as () => void)()
    ;(add.props.onClick as () => void)()
    await settle()
    expect(cart.items[0].quantity).toBe(1)
    expect(text(env.root)).toContain('Added Court Classic · In cart: 1')
    setLocale('vi-VN'); await settle()
    expect(text(env.root)).toContain('Đã thêm Court Classic · Trong giỏ: 1')
    expect(add.props.disabled).toBe(true)
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(JSON.parse(env.saved.get('shoe-commerce:cart:v2:owner')!).items[0].quantity).toBe(1)
  })
  it('buys now once and opens the cart only after the add succeeds', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const router = await mount(productComponent, '/products/fit-product')
    await click('Chalk')
    const size = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option'))!
    ;(size.props.onClick as () => void)()
    await settle()

    const push = vi.spyOn(router, 'push')
    const buy = find(env.root, target => target.tag === 'button' && text(target) === t('Buy now'))!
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
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Buy now'))?.props.disabled).toBe(true)

    await click('Chalk')
    const size = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('40'))!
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
    expect(text(env.root)).toContain(t('{name} · Size {size} is now {amount}. Review the updated total before continuing.', { name: 'Metro Runner', size: '42', amount: language === 'en' ? '200,000\u00a0₫' : '200.000\u00a0₫' }))
    expect(text(env.root)).toContain(language === 'en' ? '550,000\u00a0₫' : '550.000\u00a0₫')
    await click('Confirm total & create order')
    expect(api.cartCheckout).toHaveBeenCalledOnce()
    expect(vi.mocked(api.cartCheckout).mock.calls[0].slice(0, 2)).toEqual(['quote', [{ variantId: A, quantity: 1 }, { variantId: B, quantity: 2 }]])
    expect(text(env.root)).toContain('SC-ORDER')
    expect(text(env.root)).toContain('Metro Runner')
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
      const dialog = find(env.root, target => target.tag === 'dialog')!
      const confirm = find(dialog, target => target.tag === 'button' && text(target) === t(label))!
      ;(confirm.props.onClick as () => void)()
      await settle()
    }
    expect(task).toHaveBeenCalledOnce()
    expect(collect.mock.calls[0]).toEqual(['f', 'shift', 900000, expect.any(String)])
    expect(collect.mock.calls[1]).toEqual(collect.mock.calls[0])
    expect(text(env.root)).toContain(t('Cash received and fulfillment completed.'))
  })
  it('places a pay-at-pickup order without sending the customer to VNPAY', async () => {
    vi.mocked(api.cartCheckout).mockResolvedValueOnce({ ...order, paymentMethod: 'PAY_AT_PICKUP' })
    await mount(); await click('Check price & availability')
    const method = find(env.root, target => target.props.id === 'payment-method')!
    ;(method.props.onChange as (event: unknown) => void)({ target: { value: 'cash' } })
    await settle()
    await click('Confirm total & create order')
    expect(vi.mocked(api.cartCheckout).mock.calls[0][4]).toBe('PAY_AT_PICKUP')
    expect(text(env.root)).toContain(t('Pay at pickup'))
    expect(text(env.root)).not.toContain(t('Pay with VNPAY'))
  })
  it('invalidates a reviewed quote when any line quantity changes', async () => {
    await mount(); await click('Check price & availability')
    const increase = find(env.root, target => target.tag === 'button' && target.props['aria-label'] === `${t('Increase quantity')} · Metro Runner · ${t('Size')} 42`)!
    ;(increase.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).not.toContain(t('Confirm total & create order'))
    expect(text(env.root)).toContain(t('Check price & availability'))
    expect(readCheckout('owner')).toBeUndefined()
  })
  it('shows line-specific stock failure and sends no partial checkout', async () => {
    vi.mocked(api.cartQuote).mockRejectedValue(new ApiError(409, 'INSUFFICIENT_STOCK', 'internal quantity', B))
    await mount(); await click('Check price & availability')
    expect(text(env.root)).toContain('Metro Runner · Size 42 · RUN-42')
    expect(text(env.root)).toContain('Reduce the quantity or remove it')
    const recovery = find(env.root, target => target.tag === 'a' && target.props.class === 'cart-line-recovery')!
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
    env.app.unmount(); await mount()
    expect(text(env.root)).toContain(t('Your last checkout may already have created an order. Retry the same request to recover it before changing your cart.'))
    expect(find(env.root, target => target.tag === 'button' && target.props['aria-label'] === `${t('Increase quantity')} · Metro Runner · ${t('Size')} 42`)?.props.disabled).toBe(true)
    await click('Retry saved checkout')
    expect(vi.mocked(api.cartCheckout).mock.calls[1]).toEqual(first)
    expect(api.cartQuote).toHaveBeenCalledOnce()
    expect(text(env.root)).toContain('SC-ORDER')
  })
  it.each(['en', 'vi-VN'] as const)('offers a new quote after a definite rejection without silently submitting it in %s', async language => {
    setLocale(language)
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(409, 'NO_COMMON_PICKUP_LOCATION', 'conflict'))
    await mount(); await click('Check price & availability'); await click('Confirm total & create order')
    const rejected = readCheckout('owner')!
    expect(rejected.rejected).toBe(true)
    expect(text(env.root)).toContain(t('No single pickup location can supply this whole cart. Adjust the items or quantities and check again.'))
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
    expect(text(env.root)).not.toContain(t('Confirm total & create order'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
  })
  it.each(['success', 'failure'])('ignores a pending pickup quote %s after switching to delivery', async outcome => {
    const pending = deferred<CartQuote>()
    vi.mocked(api.cartQuote).mockReturnValueOnce(pending.promise)
    vi.spyOn(api, 'provinces').mockResolvedValue([])
    await mount()
    await click('Check price & availability')

    const delivery = find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!
    ;(delivery.props.onChange as () => void)()
    await settle()
    if (outcome === 'success') pending.resolve(quote)
    else pending.reject(new ApiError(409, 'INSUFFICIENT_STOCK', 'Pickup is unavailable.', B))
    await settle()

    expect(text(env.root)).not.toContain(t('Confirm total & create order'))
    expect(text(env.root)).not.toContain(t('Reduce the quantity or remove it'))
    expect(text(env.root)).toContain(t('Check price & availability'))
    expect(api.cartCheckout).not.toHaveBeenCalled()
  })
  it('shows a recovery storage error when adding from a product cannot safely clear a rejected checkout', async () => {
    env.saved.set('shoe-commerce:checkout:owner', JSON.stringify({ accountId: 'owner', key: 'old-key', quoteId: 'quote', items: [{ variantId: A, quantity: 1 }], rejected: true }))
    vi.spyOn(localStorage, 'removeItem').mockImplementation(() => { throw new Error('denied') })
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, id: A, variants: [{ id: A, sku: 'COURT-39', size: '39', color: 'White', amount: 150000, availability: 'AVAILABLE' }], options: [{ color: 'White', sizes: [{ size: '39', variantId: A, sku: 'COURT-39', availability: 'AVAILABLE', amount: 150000, availableAlternativeColors: [] }] }] })
    await mount(productComponent, '/products/' + A)
    await click('White')
    const size = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option'))!
    ;(size.props.onClick as () => void)()
    await settle()
    await click('Add to cart')
    expect(text(env.root)).toContain(t('Browser storage is unavailable. Enable it before checkout so a retry cannot create another order.'))
    expect(text(env.root)).not.toContain(t('Added to cart.'))
    expect(cart.items[0].quantity).toBe(1)
  })

  it('applies and removes a code only through authoritative requotes', async () => {
    const applied={...quote,totalAmount:500000,adjustments:[{name:'Member code',layer:'VOUCHER_SELECTED' as const,amount:50000,acquisitionMode:'CODE' as const,maskedCode:'SA••10'}]}
    vi.mocked(api.cartQuote).mockResolvedValueOnce(applied).mockResolvedValueOnce(quote)
    await mount()
    const input=find(env.root,target=>target.props.id==='voucher-code')!
    ;(input.props.onInput as (event:unknown)=>void)({target:{value:' save-10 '}})
    await settle();expect(api.cartQuote).not.toHaveBeenCalled()
    const form=find(env.root,target=>target.props.class==='voucher-code-form')!;(form.props.onSubmit as (event:{preventDefault:()=>void})=>void)({preventDefault(){}});await settle()
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({type:'CODE',code:'SAVE-10'})
    expect(text(env.root)).toContain('SA••10');expect(text(env.root)).not.toContain('SAVE-10')
    await click('Remove offer')
    expect(vi.mocked(api.cartQuote).mock.calls[1][2]).toEqual({type:'NONE'})
  })

  it('submits one owned saved claim without choosing a best offer', async () => {
    vi.mocked(api.savedVouchers).mockResolvedValue({items:[{claimId:'claim-a',claimStatus:'CLAIMED',claimedAt:'2099-01-01T00:00:00Z',offerAvailability:'AVAILABLE',termsAvailable:true,offer:{familyId:'family-a',acquisitionMode:'CLAIMABLE',name:'Owned offer',customerSummary:'Saved',customerTerms:'Terms',effectType:'ORDER_FIXED',fixedAmount:50000,validFrom:'2099-01-01T00:00:00Z',claimable:true}}],page:0,size:20,hasNext:false})
    await mount()
    const select=find(env.root,target=>target.props.id==='saved-voucher')!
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
    expect(find(env.root, target => target.props.id === 'saved-voucher')?.props.value).toBe('claim-21')
    expect(api.cartQuote).not.toHaveBeenCalled()
    await click('Apply saved offer')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({ type: 'CLAIM', claimId: 'claim-21' })
  })

  it('drops an unowned linked voucher and leaves ordinary cart pricing available', async () => {
    vi.spyOn(api, 'voucherClaimState').mockResolvedValue({
      familyId: 'unowned', claimed: false, offerAvailability: 'UNCLAIMED', claim: null,
    })
    await mount(cartComponent, '/cart?voucher=unowned')
    expect(text(env.root)).toContain(t('This offer is unavailable. Choose another offer or continue without one.'))
    expect(find(env.root, target => target.props.id === 'saved-voucher')?.props.value).toBe('')
    await click('Check price & availability')
    expect(vi.mocked(api.cartQuote).mock.calls[0][2]).toEqual({ type: 'NONE' })
  })

  it('stops stale checkout, shows both totals, and requires deliberate review', async () => {
    const applied={...quote,totalAmount:500000,adjustments:[{name:'Saved offer',layer:'VOUCHER_SELECTED' as const,amount:50000,acquisitionMode:'CLAIMABLE' as const,claimId:'claim-a'}]}
    vi.mocked(api.cartQuote).mockResolvedValueOnce(applied).mockResolvedValueOnce(quote)
    vi.mocked(api.cartCheckout).mockRejectedValueOnce(new ApiError(409,'VOUCHER_STALE','internal revision detail'))
    await mount();await click('Check price & availability');await click('Confirm total & create order')
    expect(text(env.root)).toContain(t('Your selected offer changed.'));expect(text(env.root)).not.toContain('internal revision detail')
    await click('Get fresh total')
    expect(vi.mocked(api.cartQuote).mock.calls[1][2]).toEqual({type:'NONE'})
    expect(text(env.root)).toContain('500,000');expect(text(env.root)).toContain('550,000')
    expect(find(env.root,target=>target.tag==='button'&&text(target)===t('Confirm total & create order'))?.props.disabled).toBe(true)
    await click('I reviewed the new total')
    expect(find(env.root,target=>target.tag==='button'&&text(target)===t('Confirm total & create order'))?.props.disabled).toBe(false)
  })
  it('preserves the confirmed quote when applying an invalid voucher code fails', async () => {
    vi.mocked(api.cartQuote).mockResolvedValueOnce(quote).mockRejectedValueOnce(new ApiError(400, 'VOUCHER_NOT_FOUND_OR_UNAVAILABLE', 'internal voucher detail'))
    await mount()
    await click('Check price & availability')
    expect(text(env.root)).toContain(t('Review confirmed prices'))
    const input = find(env.root, target => target.props.id === 'voucher-code')!
    ;(input.props.onInput as (event: unknown) => void)({ target: { value: 'BADCODE' } })
    await settle()
    const form = find(env.root, target => target.props.class === 'voucher-code-form')!
    ;(form.props.onSubmit as (event: { preventDefault: () => void }) => void)({ preventDefault() {} })
    await settle()
    expect(text(env.root)).toContain(t('Review confirmed prices'))
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Confirm total & create order'))?.props.disabled).toBe(false)
    const voucherError = find(env.root, target => target.props.role === 'alert'
      && text(target).includes(t('This offer is unavailable. Choose another offer or continue without one.')))
    expect(voucherError).toBeDefined()
    expect(text(env.root)).not.toContain('internal voucher detail')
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
      const input = find(env.root, target => target.props.id === id)!
      ;(input as unknown as { value: string }).value = value
      ;(input.addEventListener as ReturnType<typeof vi.fn>).mock.calls.find(([event]) => event === 'input')?.[1]({ target: input })
    }
    const form = find(env.root, target => target.tag === 'form')!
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
    env.saved.set('shoe-commerce:cart:v2:new', JSON.stringify({ owner: 'new', items: [{ ...guestLine, quantity: 9 }] }))
    vi.spyOn(api, 'register').mockResolvedValue({ accountId: 'new', login: 'new.customer' })
    vi.spyOn(api, 'login').mockResolvedValue({ accountId: 'new', login: 'new.customer', roles: [], permissions: ['ORDER_PLACE'] })
    await register()
    expect(api.register).toHaveBeenCalledWith('new.customer', 'long-password-123')
    expect(api.login).toHaveBeenCalledWith('new.customer', 'long-password-123')
    expect(session.account?.accountId).toBe('new')
    expect(cart.owner).toBe('new')
    expect(cart.items.map(({ variantId, quantity }) => ({ variantId, quantity }))).toEqual([{ variantId: A, quantity: 10 }, { variantId: B, quantity: 3 }])
    expect(env.saved.has('shoe-commerce:cart:v2:guest')).toBe(false)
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
    env.app.unmount()
    await register()
    expect(cart.owner).toBeNull()
    expect(cart.items.map(item => item.quantity)).toEqual([2, 3])
    expect(env.saved.has('shoe-commerce:cart:v2:guest')).toBe(true)
  })
})

describe('district request ownership', () => {
  const provinces: GeoReference[] = [{ code: 'A', label: 'Province A' }, { code: 'B', label: 'Province B' }]

  it('keeps cart districts from the newest selected province', async () => {
    const oldRequest = deferred<GeoReference[]>(), currentRequest = deferred<GeoReference[]>()
    vi.spyOn(api, 'provinces').mockResolvedValue(provinces)
    vi.spyOn(api, 'districts').mockImplementation(code => code === 'A' ? oldRequest.promise : currentRequest.promise)
    await mount()
    ;(find(env.root, target => target.tag === 'input' && target.props.value === 'DELIVERY')!.props.onChange as () => void)()
    await settle()
    const province = find(env.root, target => target.props.id === 'delivery-province')!
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'A' } }); await settle()
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'B' } }); await settle()

    currentRequest.resolve([{ code: 'B-1', label: 'District B' }]); await settle()
    expect(text(env.root)).toContain('District B')
    oldRequest.resolve([{ code: 'A-1', label: 'District A' }]); await settle()
    expect(text(env.root)).toContain('District B')
    expect(text(env.root)).not.toContain('District A')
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
    const form = find(env.root, node => node.tag === 'form' && node.props.class === 'report-controls')!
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
    const provinceLabel = find(env.root, target => target.tag === 'label' && text(target).startsWith(t('Province / city')))!
    const districtLabel = find(env.root, target => target.tag === 'label' && text(target).startsWith(t('Delivery area')))!
    const province = find(provinceLabel, target => target.tag === 'select')!
    const district = find(districtLabel, target => target.tag === 'select')!
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'A' } }); await settle()
    ;(province.props.onChange as (event: unknown) => void)({ target: { value: 'B' } }); await settle()

    oldRequest.reject(new Error('Old district failure')); await settle()
    expect(district.props.disabled).toBe(true)
    expect(text(env.root)).not.toContain('Old district failure')
    currentRequest.resolve([{ code: 'B-1', label: 'District B' }]); await settle()
    expect(text(env.root)).toContain('District B')
    expect(district.props.disabled).toBe(false)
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
    const handoff = find(env.root, target => target.props.href === '/cart?voucher=family-21')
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
    expect(text(env.root)).toContain('SC-NEW')
    expect(assign).not.toHaveBeenCalled()
    expect(pay).toHaveBeenCalledOnce()
  })

  it.each(['before', 'after'] as const)('rejects checkout when a different tab changed the cart %s the quote', async when => {
    const changeInOtherTab = () => env.saved.set('shoe-commerce:cart:v2:owner', JSON.stringify({ owner: 'owner', items: [] }))
    await mount()
    if (when === 'before') changeInOtherTab()
    await click('Check price & availability')
    if (when === 'after') changeInOtherTab()
    await click('Confirm total & create order')
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(text(env.root)).toContain(t('Checkout or cart changed in another tab. Review the current cart before trying again.'))
  })

  it('blocks a new order from stale in-memory items after the persisted cart was removed', async () => {
    await mount()
    env.saved.delete('shoe-commerce:cart:v2:owner')
    await click('Check price & availability')
    await click('Confirm total & create order')
    expect(api.cartCheckout).not.toHaveBeenCalled()
    expect(text(env.root)).toContain(t('Checkout or cart changed in another tab. Review the current cart before trying again.'))
  })
})
