import { operationsApi } from './operations-api'
import { describe, expect, it, vi } from 'vitest'
import { ApiError, type ManagedVoucherClaim, type PromotionCampaign, type PromotionRule, type ReconciliationEntry } from './api'
import { session } from './session'
import { setLocale, t } from './i18n'
import {
  A, click, deferred, env, find, installCartFlowHooks, inventoryTransfersComponent,
  mount, node, posComponent, promotionsComponent, reportsComponent, settle, text,
} from './test-helpers/cart-flow-harness'

installCartFlowHooks()

describe('transfer task filtering', () => {
  it('filters returned transfers and removes stale actions after a failed refresh', async () => {
    vi.spyOn(operationsApi, 'inventoryTransferOptions').mockResolvedValue({ locations: [], stock: [] })
    const reads = vi.spyOn(operationsApi, 'inventoryTransfers').mockResolvedValue([
      { transferId: 'draft-one', sourceLocationId: 'a', sourceLocationCode: 'A', sourceLocationName: 'A', destinationLocationId: 'b', destinationLocationCode: 'B', destinationLocationName: 'B', status: 'DRAFT', createdAt: '2026-10-01T00:00:00Z', dispatchedAt: null, receivedAt: null, items: [], replayed: false },
      { transferId: 'received-two', sourceLocationId: 'a', sourceLocationCode: 'A', sourceLocationName: 'A', destinationLocationId: 'b', destinationLocationCode: 'B', destinationLocationName: 'B', status: 'RECEIVED', createdAt: '2026-10-01T00:00:00Z', dispatchedAt: '2026-10-02T00:00:00Z', receivedAt: '2026-10-03T00:00:00Z', items: [], replayed: false },
    ])
    await mount(inventoryTransfersComponent, '/operations/inventory/transfers')
    const filter = find(env.root, target => target.tag === 'select' && !!target.props.onChange && text(target).includes('(2)'))!
    expect(text(env.root)).toContain('draft-one')
    ;(filter.props.onChange as Function)({ target: { value: 'RECEIVED' } })
    await settle()
    expect(text(env.root)).not.toContain('draft-one')
    expect(text(env.root)).toContain('received-two')
    ;(filter.props.onChange as Function)({ target: { value: 'DISPATCHED' } })
    await settle()
    expect(text(env.root)).toContain(t('No transfers match this status.'))
    reads.mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN', 'Denied'))
    await click('Refresh')
    expect(text(filter)).toContain('(0)')
    expect(text(env.root)).not.toContain('received-two')
    expect(find(env.root, target => target.props.role === 'alert')).toBeDefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Dispatch'))).toBeUndefined()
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
    const pager = find(env.root,node => node.props['aria-label'] === t(label))!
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

    expect(text(env.root)).toContain('order-1')
    expect(text(env.root)).toContain('capture-order-0-49')
    await nextPage('Reconciliation pages')
    expect(operationsApi.reconciliation).toHaveBeenLastCalledWith('2026-08-28','2026-08-30','location',{page:1,size:50})
    expect(operationsApi.inventoryReport).toHaveBeenCalledTimes(1)
    expect(operationsApi.netSales).toHaveBeenCalledTimes(1)
    expect(text(env.root)).toContain('capture-order-1-49')
    expect(text(env.root)).toContain('order-1')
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
    expect(text(env.root)).toContain(t('Reconcile with VNPAY'))

    await nextPage('Inventory pages')
    await nextPage('Reconciliation pages')
    pendingInventory.resolve({...firstInventory,pagination:{page:1,size:50,hasNext:false}})
    await settle()

    expect(text(env.root)).toContain(t('This account is not authorized for this action or location.'))
    expect(text(env.root)).not.toContain('DISCOUNTED-SKU')
    expect(text(env.root)).not.toContain('order-1')
    expect(text(env.root)).not.toContain(t('Reconcile with VNPAY'))
    expect(find(env.root,node => node.props['aria-label'] === t('Inventory pages'))).toBeUndefined()
  })

  it('shows reversal conflicts in both locales without offering a capture reconciliation action', async () => {
    session.account = { accountId:'operator',login:'operator',roles:['OPERATIONS'],permissions:['REPORT_VIEW','PAYMENT_RECONCILE'] }
    reportsFixture([{...paymentException, category:'REVERSAL_EVIDENCE_CONFLICT', referenceId:'conflict-1'}])
    await mount(reportsComponent,'/reports')
    expect(text(env.root)).toContain('Reversal evidence conflict')
    expect(text(env.root)).toContain('Successful reversals')
    expect(text(env.root)).toContain('VNPAY evidence conflicts with the recorded reversal.')
    expect(text(env.root)).not.toContain(t('Reconcile with VNPAY'))
    setLocale('vi-VN'); await settle()
    expect(text(env.root)).toContain('Xung đột chứng từ hoàn tiền')
    expect(text(env.root)).toContain('Hoàn tiền đã ghi nhận')
    expect(text(env.root)).toContain('Chứng từ VNPAY mâu thuẫn với giao dịch hoàn tiền đã ghi.')
  })

  it('renders server merchandise discounts, shipping and legacy explanation in both locales', async () => {
    reportsFixture()
    vi.mocked(operationsApi.netSales).mockResolvedValue({...net,unallocatedLegacyVoids:'150000'})
    await mount(reportsComponent,'/reports')
    expect(text(env.root)).toContain('Merchandise before discounts')
    expect(text(env.root)).toContain('Shipping reversals')
    expect(text(env.root)).toContain('Legacy reversals are not assigned to products')
    expect(text(env.root)).toContain('50,000')
    expect(text(env.root)).toContain('30,000')
    setLocale('vi-VN'); await settle()
    expect(text(env.root)).toContain('Tiền hàng trước giảm giá')
    expect(text(env.root)).toContain('Hoàn phí vận chuyển')
  })
  it('discards stale report groups and hides old results when a refresh fails', async () => {
    reportsFixture(); await mount(reportsComponent,'/reports')
    const stale=deferred<typeof net>()
    vi.mocked(operationsApi.netSales).mockReturnValueOnce(stale.promise).mockResolvedValueOnce({...net,netSales:'777'})
    const submit=()=>{ (find(env.root,n=>n.tag==='form')!.props.onSubmit as (event:unknown)=>void)({preventDefault:()=>{}}) }
    submit(); await settle(); submit(); await settle()
    expect(text(env.root)).toContain('777')
    stale.resolve({...net,netSales:'999'}); await settle()
    expect(text(env.root)).toContain('777'); expect(text(env.root)).not.toContain('999')
    vi.mocked(operationsApi.productSales).mockRejectedValueOnce(new ApiError(403,'ACCESS_DENIED','private'))
    submit(); await settle()
    expect(text(env.root)).not.toContain('DISCOUNTED-SKU')
    expect(text(env.root)).toContain(t('This account is not authorized for this action or location.'))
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
    expect(text(env.root)).toContain(t('Still requires review'))
  })
  it('does not expose the financial action without PAYMENT_RECONCILE', async () => {
    session.account = { accountId: 'reader', login: 'reader', roles: ['OPERATIONS'], permissions: ['REPORT_VIEW'] }
    reportsFixture([{ category:'PAYMENT_REVIEW',referenceId:'attempt-1',orderId:'order-1',status:'REVIEW_REQUIRED',amount:'125000',netEffect:'0',occurredAt:context.asOf,exception:true }])
    await mount(reportsComponent,'/reports')

    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Reconcile with VNPAY'))).toBeUndefined()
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
    const dialog = find(env.root, node => node.tag === 'dialog')!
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
      const usageLedger = find(env.root, node => node.props.class === 'usage-ledger')!
      const label = find(usageLedger, node => node.tag === 'dt' && text(node) === 'Claims')!
      return text(find(label.parent!, node => node.tag === 'dd')!)
    }
    const selectCampaign = async (name: string) => {
      const button = find(env.root, node => node.tag === 'button' && text(node).startsWith(name))!
      ;(button.props.onClick as () => void)()
      await settle()
    }

    expect(claimCount()).toBe('1')
    await click('Revoke')
    const dialog = find(env.root, node => node.props['aria-labelledby'] === 'revoke-dialog-title')!
    const confirm = find(dialog, node => node.tag === 'button' && text(node) === 'Revoke')!
    ;(confirm.props.onClick as () => void)()
    if (switchCampaign) {
      await selectCampaign('Other campaign')
      const publish = find(env.root, node => node.tag === 'button' && text(node) === 'Publish')!
      expect(publish.props.disabled).toBe(true)
      ;(publish.props.onClick as () => void)()
      await settle()
      expect(find(env.root, node => node.props['aria-labelledby'] === 'promotion-dialog-title')).toBeUndefined()
    }
    revokedOnServer = true
    response.resolve(revoked)
    await settle()

    expect(refresh).toHaveBeenCalledExactlyOnceWith('original')
    if (switchCampaign) {
      expect(claimCount()).toBe('7')
      expect(find(env.root, node => node.tag === 'button' && text(node) === 'Publish')?.props.disabled).toBe(false)
      expect(claims.mock.calls.map(([family]) => family)).toEqual(['original', 'other'])
      await selectCampaign('Original campaign')
    } else {
      expect(claims.mock.calls.map(([family]) => family)).toEqual(['original', 'original'])
    }
    expect(claimCount()).toBe('0')
    const claimLedger = find(env.root, node => node.props.class === 'claim-ledger')!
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
    const nextCampaign = find(env.root, node => node.tag === 'button' && text(node).startsWith('Current campaign'))!
    ;(nextCampaign.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).toContain('current@example.test')
    old.resolve({ items: [claim('older')], hasNext: false, page: 0, size: 20 })
    await settle()
    expect(text(env.root)).toContain('current@example.test')
    expect(text(env.root)).not.toContain('older@example.test')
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
    const scan = find(env.root, node => node.props.id === 'pos-lookup')!
    const form = find(env.root, node => node.props.class === 'sku-search')!
    async function submitBarcode(value: string) {
      ;(scan.props['onUpdate:modelValue'] as (value: string) => void)(value)
      ;(scan.props.onInput as () => void)()
      ;(form.props.onSubmit as (event: unknown) => void)({ preventDefault() {} })
      await settle()
    }

    await submitBarcode('valid-code')
    await click('Exact amount')
    const saleButton = find(env.root, node => node.tag === 'button' && text(node) === t('Complete cash sale'))!
    expect(saleButton.props.disabled).toBe(false)
    await submitBarcode('unknown-code')
    expect(barcode).toHaveBeenLastCalledWith('shift', 'unknown-code')
    expect(text(env.root)).toContain('RUN-42')
    expect(find(env.root, node => node.props.role === 'alert')).toBeDefined()
    expect(saleButton.props.disabled).toBe(false)
    expect(find(env.root, node => node.props.id === 'cash-status')?.props['data-status']).toBe('ready')
  })
})
