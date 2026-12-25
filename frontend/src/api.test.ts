import { operationsApi } from './operations-api'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, clearCsrfCache, SESSION_ENDED_EVENT } from './api'

describe('API session handling', () => {
  it('parses the contention retry contract without retrying the request', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'CONCURRENCY_RETRY_REQUIRED',
      detail: 'private SQL detail',
      retryable: true,
      reuseSameIdempotencyKey: true,
    }), { status: 503, headers: { 'Content-Type': 'application/problem+json' } }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(api.products()).rejects.toMatchObject({
      status: 503,
      code: 'CONCURRENCY_RETRY_REQUIRED',
      retryable: true,
      reuseSameIdempotencyKey: true,
    })
    expect(fetchMock).toHaveBeenCalledOnce()
  })

  it('accepts only literal true machine retry fields', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'CONCURRENCY_RETRY_REQUIRED', retryable: 'true', reuseSameIdempotencyKey: 1,
    }), { status: 503 })))

    await expect(api.products()).rejects.toMatchObject({ retryable: false, reuseSameIdempotencyKey: false })
  })

  it.each(['900', 'abc', '0', '-1', '1.5', '9007199254740992', null])('validates login Retry-After %s', async header => {
    const headers: Record<string, string> = header === null ? {} : { 'Retry-After': header }
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })))
      .mockResolvedValueOnce(new Response(JSON.stringify({ code: 'AUTH_RATE_LIMITED' }), { status: 429, headers })))
    await expect(api.login('account', 'password')).rejects.toMatchObject({
      status: 429, code: 'AUTH_RATE_LIMITED', retryAfterSeconds: header === '900' ? 900 : undefined,
    })
  })
  afterEach(() => {
    clearCsrfCache()
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  it('announces an expired session from any API request', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'UNAUTHORIZED' }), {
      status: 401,
      headers: { 'Content-Type': 'application/json' },
    })))
    vi.stubGlobal('window', new EventTarget())
    const listener = vi.fn()
    window.addEventListener(SESSION_ENDED_EVENT, listener, { once: true })

    await expect(api.products()).rejects.toMatchObject({ status: 401 })
    expect(listener).toHaveBeenCalledOnce()
  })

  it('encodes backend-authoritative storefront search terms', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('[]', { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.products('Metro Runner / 42')

    expect(fetchMock).toHaveBeenCalledWith('/api/v1/storefront/products?q=Metro%20Runner%20%2F%2042', expect.anything())
  })

  it('encodes deterministic discovery queries without changing the browse endpoint', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      query: 'giày trắng / chạy bộ', results: [], suggestions: [],
      interpreted: { colors: ['WHITE'], categories: ['RUNNING'], maximumPrice: null, skuLookup: false },
    }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.discovery('giày trắng / chạy bộ')

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/storefront/discovery?q=gi%C3%A0y%20tr%E1%BA%AFng%20%2F%20ch%E1%BA%A1y%20b%E1%BB%99',
      expect.objectContaining({ credentials: 'include' }),
    )
  })

  it('uploads fitting photos as multipart without inventing a content type', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ status: 'SUCCESS', availableColors: [] }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    const image = new File(['controlled'], 'fit.png', { type: 'image/png' })

    await api.fitAnalysis('product-1', image, 'White')

    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/storefront/products/product-1/fit-analysis?selectedColor=White')
    expect(fetchMock.mock.calls[1][1].headers).toEqual({ 'X-CSRF-TOKEN': 'csrf' })
    expect(fetchMock.mock.calls[1][1].body).toBeInstanceOf(FormData)
    expect(fetchMock.mock.calls[1][1].body.get('image')).toBe(image)
  })

  it('loads a bounded owned-orders page', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ items: [], page: 1, size: 20, hasNext: false }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.orders(1)

    expect(fetchMock).toHaveBeenCalledWith('/api/v1/orders?page=1&size=20', expect.objectContaining({ credentials: 'include' }))
  })

  it('cancels an owned pending order with CSRF protection', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'order-1', status: 'CANCELLED' }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.cancelOrder('order-1')

    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/orders/order-1/cancel')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({ method: 'POST', headers: { 'X-CSRF-TOKEN': 'csrf' } })
  })

  it('starts VNPAY from customer intent without client-authored money', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ attempt: { id: 'attempt-1' }, paymentUrl: 'https://sandbox.vnpayment.vn/pay' }), { status: 201 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.pay('order-1', 'payment-key')

    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/orders/order-1/payments')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({
      method: 'POST',
      headers: { 'Idempotency-Key': 'payment-key', 'X-CSRF-TOKEN': 'csrf' },
    })
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined()
  })

  it('submits confirmed cancellation identity without client-authored reversal amount', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ orderId: 'order-1', fulfillmentStatus: 'CANCELLED' }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.cancelConfirmed('order-1', 'cancel-key')

    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/orders/order-1/cancel')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({ method: 'POST', headers: { 'Idempotency-Key': 'cancel-key', 'X-CSRF-TOKEN': 'csrf' } })
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined()
  })

  it('protects terminal handover with CSRF and an idempotency key', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'pickup-1', status: 'HANDED_OVER' }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await operationsApi.handoverPickup('pickup-1', 'handover-key')

    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/pickup-fulfillments/pickup-1/handover')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({ method: 'POST', headers: { 'Idempotency-Key': 'handover-key', 'X-CSRF-TOKEN': 'csrf' } })
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined()
  })

  it('uses exact barcode and operational search endpoints', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response('{}', { status: 200 }))
      .mockResolvedValueOnce(new Response('[]', { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await operationsApi.posBarcode('shift/1', ' 000Ab-9 ')
    await operationsApi.searchPosVariants('shift/1', 'Court Black 41')

    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/operations/pos/variants/barcode?shiftId=shift%2F1&barcode=%20000Ab-9%20')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/operations/pos/variants/search?shiftId=shift%2F1&q=Court%20Black%2041')
  })

  it('submits reviewed POS price identity without client-authored money or quantity', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ orderId: 'order-1', total: 125000 }), { status: 201 }))
    vi.stubGlobal('fetch', fetchMock)

    await operationsApi.sellPos('shift-1', 'variant-1', 'price-version-1', 'sale-key')

    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/operations/pos/sales')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': 'sale-key', 'X-CSRF-TOKEN': 'csrf' },
    })
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({
      shiftId: 'shift-1', variantId: 'variant-1', expectedPriceVersionId: 'price-version-1',
    })
  })

  it('loads read-only reports with encoded scope and exclusive dates', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ netSales: '250000' }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await operationsApi.netSales('2026-08-28', '2026-08-29', 'location/1')

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/operations/reports/net-sales?fromDate=2026-08-28&toDate=2026-08-29&locationId=location%2F1',
      expect.objectContaining({ credentials: 'include' }),
    )
    expect(fetchMock.mock.calls[0][1].method).toBeUndefined()
  })

  it('bounds API waiting time without changing checkout identity', async () => {
    const signal = new AbortController().signal
    const timeout = vi.spyOn(AbortSignal, 'timeout').mockReturnValue(signal)
    const fetchMock = vi.fn().mockResolvedValue(new Response('[]', { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    await api.products()
    expect(timeout).toHaveBeenCalledWith(20_000)
    expect(fetchMock.mock.calls[0][1].signal).toBe(signal)
  })

  it('does not post the outfit image if closed while waiting for CSRF', async () => {
    const controller = new AbortController()
    let returnToken!: (response: Response) => void
    const fetchMock = vi.fn().mockReturnValueOnce(new Promise<Response>(resolve => { returnToken = resolve }))
    vi.stubGlobal('fetch', fetchMock)
    const pending = api.stylingCheck('product', new File(['encoded'], 'outfit.jpg', { type: 'image/jpeg' }), 'vi', controller.signal)
    const csrfSignal = fetchMock.mock.calls[0][1].signal as AbortSignal

    controller.abort()
    returnToken(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })))

    await expect(pending).rejects.toMatchObject({ name: 'AbortError' })
    expect(csrfSignal.aborted).toBe(false)
    expect(fetchMock).toHaveBeenCalledOnce()
  })

  it('does not poison a concurrent non-aborted caller when a signal-bound CSRF request aborts', async () => {
    const controller = new AbortController()
    let returnToken!: (response: Response) => void
    const fetchMock = vi.fn()
      .mockReturnValueOnce(new Promise<Response>(resolve => { returnToken = resolve }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ status: 'UNAVAILABLE', alternatives: [] })))
    vi.stubGlobal('fetch', fetchMock)

    const image = new File(['encoded'], 'outfit.jpg', { type: 'image/jpeg' })
    const abortedRequest = api.stylingCheck('product', image, 'vi', controller.signal)
    const liveRequest = api.stylingCheck('product', image, 'vi', new AbortController().signal)
    expect(fetchMock).toHaveBeenCalledOnce()
    controller.abort()
    await expect(abortedRequest).rejects.toMatchObject({ name: 'AbortError' })

    returnToken(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'fresh-csrf' })))
    await expect(liveRequest).resolves.toMatchObject({ status: 'UNAVAILABLE' })
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(fetchMock.mock.calls[1][1].headers['X-CSRF-TOKEN']).toBe('fresh-csrf')
  })

  it('sends the outfit request as a single JPEG body with no query or form fields', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })))
      .mockResolvedValueOnce(new Response(JSON.stringify({ status: 'UNAVAILABLE', alternatives: [] })))
    vi.stubGlobal('fetch', fetchMock)
    const image = new File(['encoded'], 'outfit.jpg', { type: 'image/jpeg' })
    await api.stylingCheck('product', image, 'en')
    expect(fetchMock).toHaveBeenLastCalledWith('/api/v1/storefront/products/product/styling-check', expect.objectContaining({
      method: 'POST', body: image,
      headers: { 'Content-Type': 'image/jpeg', 'Accept-Language': 'en', 'X-CSRF-TOKEN': 'csrf' },
    }))
  })

  it('quotes all normalized lines with CSRF and no cached prices', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'cart-quote' })))
    vi.stubGlobal('fetch', fetchMock)
    const variantId = 'aaaaaaaa-0000-0000-0000-000000000001'
    await api.cartQuote([{ variantId, quantity: 1 }, { variantId, quantity: 2 }])
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/storefront/cart-quotes')
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ items: [{ variantId, quantity: 3 }], fulfillment: { type: 'PICKUP' }, voucherSelection: { type: 'NONE' } })
    expect(fetchMock.mock.calls[1][1].headers['X-CSRF-TOKEN']).toBe('csrf')
  })

  it('sends stable destination codes without client-authored shipping money', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })))
      .mockResolvedValueOnce(new Response(JSON.stringify({})))
    vi.stubGlobal('fetch', fetchMock)
    await api.cartQuote([{ variantId: 'aaaaaaaa-0000-0000-0000-000000000001', quantity: 1 }],
      { type: 'DELIVERY', destinationProvinceCode: '79', destinationDistrictCode: '760', destinationWardCode: 'DEMO-760-01' })
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({
      items: [{ variantId: 'aaaaaaaa-0000-0000-0000-000000000001', quantity: 1 }],
      fulfillment: { type: 'DELIVERY', destinationProvinceCode: '79', destinationDistrictCode: '760', destinationWardCode: 'DEMO-760-01' },
      voucherSelection: { type: 'NONE' },
    })
  })

  it('loads wards within the selected province and district', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('[]', { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.wards('79', '760')

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/reference/provinces/79/districts/760/wards',
      expect.objectContaining({ credentials: 'include' }),
    )
  })

  it('submits one whole-cart command with stable ordering and the supplied key', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' })))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'one-order' })))
    vi.stubGlobal('fetch', fetchMock)
    const a = { variantId: 'aaaaaaaa-0000-0000-0000-000000000001', quantity: 3 }
    const b = { variantId: 'bbbbbbbb-0000-0000-0000-000000000002', quantity: 1 }
    const fulfillment = { type: 'PICKUP' as const, pickupLocationId: 'location' }
    await api.cartCheckout('quote', [b, a], 'same-key', fulfillment)
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/orders/cart-checkout')
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ quoteId: 'quote', items: [a, b], fulfillment })
    expect(fetchMock.mock.calls[1][1].headers['Idempotency-Key']).toBe('same-key')
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('uses explicit authoritative voucher selections and never sends voucher money', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }))).mockResolvedValueOnce(new Response(JSON.stringify({ id: 'quote' })))
    vi.stubGlobal('fetch', fetchMock)
    const variantId = 'aaaaaaaa-0000-0000-0000-000000000001'
    await api.cartQuote([{ variantId, quantity: 1 }], undefined, { type: 'CODE', code: 'SAVE-10' })
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ items: [{ variantId, quantity: 1 }], fulfillment: { type: 'PICKUP' }, voucherSelection: { type: 'CODE', code: 'SAVE-10' } })
  })

  it('preserves a line-specific ProblemDetail without exposing it as raw UI copy', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'INSUFFICIENT_STOCK', variantId: 'variant-b', detail: 'internal detail' }), { status: 409 })))
    await expect(api.product('p')).rejects.toMatchObject({ code: 'INSUFFICIENT_STOCK', variantId: 'variant-b' })
  })

  it('preserves semantic field identifiers from ProblemDetail', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'DELIVERY_ADDRESS_INVALID', detail: 'private detail', fieldErrors: { addressLine: 'INVALID' },
    }), { status: 400 })))

    await expect(api.product('p')).rejects.toMatchObject({
      code: 'DELIVERY_ADDRESS_INVALID', fieldErrors: { addressLine: 'INVALID' },
    })
  })

  it('reuses cached CSRF token across mutations and invalidates on 403 or logout', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'order-1', status: 'CANCELLED' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'order-2', status: 'CANCELLED' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ code: 'CSRF_INVALID' }), { status: 403 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf-2' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)

    await api.cancelOrder('order-1')
    await api.cancelOrder('order-2')
    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/auth/csrf')
    expect(fetchMock.mock.calls[2][1].headers).toMatchObject({ 'X-CSRF-TOKEN': 'csrf-1' })

    await expect(api.cancelOrder('order-3')).rejects.toMatchObject({ status: 403 })
    await api.logout()
    expect(fetchMock).toHaveBeenCalledTimes(6)
    expect(fetchMock.mock.calls[4][0]).toBe('/api/v1/auth/csrf')
    expect(fetchMock.mock.calls[5][1].headers).toMatchObject({ 'X-CSRF-TOKEN': 'csrf-2' })
  })
})
