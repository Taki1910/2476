import { describe, expect, it, vi } from 'vitest'
import { returnApi, type ReturnPage } from './return-api'
import { api, ApiError, type Order } from './api'
import { session } from './session'
import { t } from './i18n'
import {
  click, deferred, env, find, findAll, installCartFlowHooks, mount,
  order, orderComponent, settle, shellComponent, text, type Node,
} from './test-helpers/cart-flow-harness'

installCartFlowHooks()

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
    const form = find(env.root, target => target.tag === 'form' && target.props.class === 'return-form')!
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
    expect(findAll(env.root, target => target.tag === 'button' && text(target) === 'Cancel request')).toHaveLength(1)
    await click('Cancel request')
    const dialog = find(env.root, target => target.tag === 'dialog' && target.props['aria-labelledby'] === 'return-action-title')!
    const confirm = find(dialog, target => target.tag === 'form')!
    await (confirm.props.onSubmit as (event: { preventDefault: () => void }) => Promise<void>)({ preventDefault() {} })
    await settle()
    expect(cancel).toHaveBeenCalledWith('a', false, 'request-a', 'cancel', expect.any(String), undefined)
    expect(find(env.root, target => target.tag === 'button' && text(target) === 'Cancel request')).toBeUndefined()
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
    expect(text(env.root)).toContain('Private address')
    await click('Refresh status')
    expect(text(env.root)).not.toContain('Private address')
    expect(text(env.root)).not.toContain('Private receiver')
    expect(text(env.root)).not.toContain('PRIVATE-A')
    expect(find(env.root, target => target.tag === 'dialog')).toBeUndefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Pay with VNPAY'))).toBeUndefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Cancel before dispatch'))).toBeUndefined()
    expect(find(env.root, target => target.props.role === 'alert')).toBeDefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Try again'))).toBeDefined()
  })

  it('allows an explicit retry after a temporary network failure without stale actions', async () => {
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder)
      .mockRejectedValueOnce(new TypeError('Failed to fetch')).mockResolvedValueOnce(privateOrder)
    await mount(orderComponent, '/orders/a')
    await click('Refresh status')
    expect(text(env.root)).toContain(t('The service is temporarily unavailable. Please retry.'))
    expect(text(env.root)).not.toContain('Private address')
    await click('Try again')
    expect(text(env.root)).toContain('Private address')
    expect(find(env.root, target => target.props.role === 'alert')).toBeUndefined()
  })

  it('clears the old order on a fast ID change and ignores its late refresh', async () => {
    const old = deferred<Order>(), latest = deferred<Order>()
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder).mockReturnValueOnce(old.promise).mockReturnValueOnce(latest.promise)
    const router = await mount(orderComponent, '/orders/a')
    await click('Refresh status')
    await router.push('/orders/b'); await settle()
    expect(text(env.root)).not.toContain('Private address')
    latest.resolve({ ...privateOrder, id: 'b', orderReference: 'CURRENT-B', deliveryAddress: 'Current address' }); await settle()
    old.resolve(privateOrder); await settle()
    expect(text(env.root)).toContain('CURRENT-B')
    expect(text(env.root)).not.toContain('PRIVATE-A')
    expect(text(env.root)).not.toContain('Private address')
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
    expect(find(env.root, n => n.props.role === 'alert')).toBeDefined()
    await click('Try again')
    expect(reads.mock.calls.map(args => args[0])).toEqual(['a', 'a', 'b', 'b'])
    expect(text(find(env.root, n => n.props.role === 'status')!)).toBe(t('Loading authoritative order status…'))
    expect(text(env.root)).not.toContain('PRIVATE-A')
    retry.resolve(currentOrder); await settle()
    if (state === 'pending') { old.resolve(privateOrder); await settle() }
    expect(text(env.root)).toContain('CURRENT-B')
    expect(text(env.root)).toContain('Address B')
    for (const secret of ['PRIVATE-A', 'Private receiver', '0900000000', 'Private address']) {
      expect(text(env.root)).not.toContain(secret)
    }
    expect(find(env.root, n => n.props.role === 'alert' || n.props.role === 'status')).toBeUndefined()
  })

  it.each(['PICKUP', 'DELIVERY'] as const)('renders authoritative location name and code for %s', async fulfillmentType => {
    vi.spyOn(api, 'order').mockResolvedValue({ ...privateOrder, fulfillmentType,
      locationName: 'Fixture location', locationCode: 'LOC-42' })
    await mount(orderComponent, '/orders/a')
    const label = t(fulfillmentType === 'PICKUP' ? 'Pickup location' : 'Dispatch location')
    const term = find(env.root, n => n.tag === 'dt' && text(n) === label)
    expect(term).toBeDefined()
    const value = term!.parent!.children.find(n => n.tag === 'dd')
    expect(value).toBeDefined()
    expect(text(value!)).toBe('Fixture location · LOC-42')
    expect(find(env.root, n => n.tag === 'dt' && text(n) === t(fulfillmentType === 'PICKUP' ? 'Dispatch location' : 'Pickup location'))).toBeUndefined()
  })

  it('clears private details and transaction actions while refresh remains deferred', async () => {
    const pending = deferred<Order>()
    vi.spyOn(api, 'order').mockResolvedValueOnce(privateOrder).mockReturnValueOnce(pending.promise)
    await mount(orderComponent, '/orders/a')
    expect(text(env.root)).toContain('PRIVATE-A')
    expect(find(env.root, n => n.tag === 'button' && text(n) === t('Pay with VNPAY'))).toBeDefined()
    expect(find(env.root, n => n.tag === 'button' && text(n) === t('Cancel before dispatch'))).toBeDefined()
    await click('Refresh status')
    const status = find(env.root, n => n.props.role === 'status')
    expect(status).toBeDefined()
    expect(text(status!)).toBe(t('Loading authoritative order status…'))
    for (const secret of ['PRIVATE-A', 'Private receiver', '0900000000', 'Private address']) expect(text(env.root)).not.toContain(secret)
    expect(find(env.root, n => n.tag === 'dialog')).toBeUndefined()
    expect(find(env.root, n => n.tag === 'button')).toBeUndefined()
    expect(find(env.root, n => n.props.role === 'alert')).toBeUndefined()
    pending.reject(new TypeError('offline')); await settle()
    expect(find(env.root, n => n.props.role === 'status')).toBeUndefined()
    expect(find(env.root, n => n.props.role === 'alert')).toBeDefined()
    expect(text(env.root)).not.toContain('PRIVATE-A')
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
    expect(text(env.root)).toContain('Private address')
    if (pending) await click('Refresh status')
    session.account = { accountId: 'other', login: 'other', roles: [], permissions: ['ORDER_PLACE'] }
    session.generation++
    await settle()
    old.resolve(privateOrder); await settle()
    expect(text(env.root)).not.toContain('Private address')
    expect(text(env.root)).not.toContain('PRIVATE-A')
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Pay with VNPAY'))).toBeUndefined()
  })
})
