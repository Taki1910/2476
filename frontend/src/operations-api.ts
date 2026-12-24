import { csrf, request } from './api'
import type {
  CreateInventoryTransfer,
  InventoryReport,
  InventoryTransfer,
  InventoryTransferOptions,
  ManagedVoucherClaim,
  ManagerInventoryReceipt,
  ManagerProductCommand,
  ManagerProductDetail,
  ManagerProductInventory,
  ManagerProductListItem,
  ManagerProductState,
  ManagerVariantCommand,
  MerchandisingAssistantAvailability,
  MerchandisingCandidatePage,
  MerchandisingCandidateQuery,
  MerchandisingCopyRequest,
  MerchandisingCopySuggestion,
  MerchandisingIntentResult,
  NetSalesReport,
  Page,
  PaymentReconciliationResult,
  PickupFulfillment,
  PickupTask,
  PosReceipt,
  PosRegister,
  PosShift,
  PosVariant,
  ProductEvidenceState,
  ProductPresentationReference,
  ProductSalesReport,
  PromotionCampaign,
  PromotionCampaignList,
  PromotionDraft,
  PromotionPreview,
  PromotionProductReference,
  PromotionRule,
  ReconciliationReport,
  ReportPagination,
  ReportScope,
  ShippingLocation,
  ShippingRule,
  StaffAccessRecord,
  StaffLocation,
  VoucherClaim,
} from './api'
import type { CloneStorefrontPublished, PublishStorefrontDraft, SaveStorefrontDraft, StorefrontManagementState, StorefrontRevision } from './merchandising'
import type { ProductPresentationManagementState, ProductPresentationRevision, PublishProductPresentation, SaveProductPresentationDraft } from './product-presentation'
import type { ProductEvidence } from './product-evidence'

export const operationsApi = {
  shippingRules: () => request<ShippingRule[]>('/operations/shipping-rules'),
  shippingLocations: () => request<ShippingLocation[]>('/operations/shipping-rules/locations'),
  promotionCampaigns:()=>request<PromotionCampaignList>('/operations/promotions/campaigns'),
  promotionCampaign: (familyId: string) => request<PromotionCampaign>(`/operations/promotions/campaigns/${encodeURIComponent(familyId)}`),
  promotionProducts:(query='')=>request<PromotionProductReference[]>(`/operations/promotions/product-references${query?`?q=${encodeURIComponent(query)}`:''}`),
  async previewPromotion(draft:PromotionDraft,productId:string,quantity:number,shippingFeeAmount:number){const token=await csrf();return request<PromotionPreview>('/operations/promotions/preview',{method:'POST',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify({draft,productId,quantity,shippingFeeAmount})})},
  async setPromotionDiscoverability(familyId:string,publiclyDiscoverable:boolean){const token=await csrf();return request<PromotionCampaign>(`/operations/promotions/campaigns/${encodeURIComponent(familyId)}/discoverability`,{method:'PUT',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify({publiclyDiscoverable})})},
  promotionClaims:(familyId:string,page=0,size=20,query='')=>{const params=new URLSearchParams({familyId,page:String(page),size:String(size)});if(query)params.set('q',query);return request<Page<ManagedVoucherClaim>>(`/operations/promotions/voucher-claims?${params}`)},
  async revokeVoucherClaim(claimId:string){const token=await csrf();return request<VoucherClaim>(`/operations/promotions/voucher-claims/${encodeURIComponent(claimId)}/revoke`,{method:'PUT',headers:{[token.headerName]:token.token}})},
  async createPromotion(rule:PromotionDraft){const token=await csrf();return request<PromotionRule>('/operations/promotions',{method:'POST',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify(rule)})},
  async editPromotion(id:string,rule:PromotionDraft){const token=await csrf();return request<PromotionRule>(`/operations/promotions/${encodeURIComponent(id)}`,{method:'PUT',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify(rule)})},
  async transitionPromotion(id:string,action:'publish'|'retire'|'invalidate',expectedPublishedRevisionId?:string){const token=await csrf();return request<PromotionRule>(`/operations/promotions/${encodeURIComponent(id)}/${action}`,{method:'POST',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:action==='publish'?JSON.stringify({expectedPublishedRevisionId}):undefined})},
  async createShippingRule(rule: Omit<ShippingRule,'id'|'status'>) { const token=await csrf(); return request<ShippingRule>('/operations/shipping-rules',{method:'POST',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify(rule)}) },
  async transitionShippingRule(id:string, action:'publish'|'retire'|'invalidate') { const token=await csrf(); return request<ShippingRule>(`/operations/shipping-rules/${encodeURIComponent(id)}/${action}`,{method:'POST',headers:{[token.headerName]:token.token}}) },
  storefrontManagement: () => request<StorefrontManagementState>('/operations/storefront/homepage'),
  storefrontCandidates: ({ query = '', type = 'ALL', page = 0, size = 20 }: MerchandisingCandidateQuery = {}) => {
    const params = new URLSearchParams()
    if (query) params.set('query', query)
    params.set('type', type); params.set('page', String(page)); params.set('size', String(size))
    return request<MerchandisingCandidatePage>(`/operations/storefront/candidates?${params}`)
  },
  merchandisingAssistantAvailability: () => request<MerchandisingAssistantAvailability>('/operations/storefront/assistant/availability'),
  async rewriteMerchandisingCopy(command: MerchandisingCopyRequest) {
    const token = await csrf()
    return request<MerchandisingCopySuggestion>('/operations/storefront/assistant/copy', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async interpretMerchandisingIntent(managerRequest: string) {
    const token = await csrf()
    return request<MerchandisingIntentResult>('/operations/storefront/assistant/intent', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ request: managerRequest }) })
  },
  async cloneStorefrontPublished(command: CloneStorefrontPublished) {
    const token = await csrf()
    return request<StorefrontRevision>('/operations/storefront/homepage/draft-from-published', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async saveStorefrontDraft(command: SaveStorefrontDraft) {
    const token = await csrf()
    return request<StorefrontRevision>('/operations/storefront/homepage/draft', { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async publishStorefrontDraft(command: PublishStorefrontDraft) {
    const token = await csrf()
    return request<StorefrontRevision>('/operations/storefront/homepage/publish', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  productPresentationState: (productId: string) => request<ProductPresentationManagementState>(`/operations/product-presentations/${encodeURIComponent(productId)}`),
  productPresentationProducts: () => request<ProductPresentationReference[]>('/operations/product-presentations/products'),
  async saveProductPresentationDraft(productId: string, command: SaveProductPresentationDraft) {
    const token = await csrf()
    return request<ProductPresentationRevision>(`/operations/product-presentations/${encodeURIComponent(productId)}/draft`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async publishProductPresentation(productId: string, command: PublishProductPresentation) {
    const token = await csrf()
    return request<ProductPresentationRevision>(`/operations/product-presentations/${encodeURIComponent(productId)}/publish`, { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  managerCatalog: (query = '') => request<ManagerProductListItem[]>(`/operations/catalog/products${query ? `?q=${encodeURIComponent(query)}` : ''}`),
  managerProduct: (productId: string) => request<ManagerProductDetail>(`/operations/catalog/products/${encodeURIComponent(productId)}`),
  managerInventory: (productId: string) => request<ManagerProductInventory>(`/operations/inventory/products/${encodeURIComponent(productId)}`),
  async createManagerProduct(command: ManagerProductCommand) {
    const token = await csrf()
    return request<ManagerProductState>('/catalog/products', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async updateManagerProduct(productId: string, command: ManagerProductCommand & { expectedEntityVersion: number }) {
    const token = await csrf()
    return request<ManagerProductState>(`/catalog/products/${encodeURIComponent(productId)}`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async createManagerVariant(productId: string, command: ManagerVariantCommand) {
    const token = await csrf()
    return request<{ id: string }>(`/catalog/products/${encodeURIComponent(productId)}/variants`, { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async updateManagerBarcode(variantId: string, expectedEntityVersion: number, barcode: string | null) {
    const token = await csrf()
    return request<void>(`/catalog/variants/${encodeURIComponent(variantId)}/barcode`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ expectedEntityVersion, barcode }) })
  },
  async replaceProductEvidence(productId: string, expectedEntityVersion: number, evidence: ProductEvidence) {
    const token = await csrf()
    return request<ProductEvidenceState>(`/catalog/products/${encodeURIComponent(productId)}/evidence`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ expectedEntityVersion, ...evidence }) })
  },
  async setVariantPrice(variantId: string, amount: number) {
    const token = await csrf()
    return request<void>(`/pricing/variants/${encodeURIComponent(variantId)}`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ amount }) })
  },
  async publishVariant(variantId: string, expectedEntityVersion: number) {
    const token = await csrf()
    return request<void>(`/catalog/variants/${encodeURIComponent(variantId)}/publish`, { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ expectedEntityVersion }) })
  },
  async retireVariant(variantId: string, expectedEntityVersion: number) {
    const token = await csrf()
    return request<void>(`/catalog/variants/${encodeURIComponent(variantId)}/retire`, { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ expectedEntityVersion }) })
  },
  async restoreVariant(variantId: string, expectedEntityVersion: number) {
    const token = await csrf()
    return request<void>(`/catalog/variants/${encodeURIComponent(variantId)}/restore`, { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ expectedEntityVersion }) })
  },
  async adjustManagerInventory(variantId: string, locationId: string, onHand: number, reason: string, expectedBalanceVersion: number | null, idempotencyKey: string) {
    const token = await csrf()
    return request(`/operations/inventory/variants/${encodeURIComponent(variantId)}/locations/${encodeURIComponent(locationId)}`, { method: 'PUT', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token }, body: JSON.stringify({ onHand, reason, expectedBalanceVersion }) })
  },
  async receiveManagerInventory(variantId: string, locationId: string, quantity: number, note: string, idempotencyKey: string) {
    const token = await csrf()
    return request<ManagerInventoryReceipt>(`/operations/inventory/variants/${encodeURIComponent(variantId)}/locations/${encodeURIComponent(locationId)}/receipts`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token }, body: JSON.stringify({ quantity, note }) })
  },
  inventoryTransfers: () => request<InventoryTransfer[]>('/operations/inventory/transfers'),
  inventoryTransferOptions: () => request<InventoryTransferOptions>('/operations/inventory/transfers/options'),
  async createInventoryTransfer(command: CreateInventoryTransfer, idempotencyKey: string) {
    const token = await csrf()
    return request<InventoryTransfer>('/operations/inventory/transfers', { method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token }, body: JSON.stringify(command) })
  },
  async dispatchInventoryTransfer(transferId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<InventoryTransfer>(`/operations/inventory/transfers/${encodeURIComponent(transferId)}/dispatch`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
  async receiveInventoryTransfer(transferId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<InventoryTransfer>(`/operations/inventory/transfers/${encodeURIComponent(transferId)}/receive`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
  pickupQueue: () => request<PickupTask[]>('/operations/fulfillments'),
  pickupTask: (orderId: string) => request<PickupTask>(`/operations/fulfillments/${encodeURIComponent(orderId)}`),
  posRegisters: () => request<PosRegister[]>('/operations/pos/registers'),
  currentPosShift: () => request<PosShift | undefined>('/operations/pos/shifts/current'),
  posBarcode: (shiftId: string, barcode: string) => request<PosVariant>(`/operations/pos/variants/barcode?shiftId=${encodeURIComponent(shiftId)}&barcode=${encodeURIComponent(barcode)}`),
  searchPosVariants: (shiftId: string, query: string) => request<PosVariant[]>(`/operations/pos/variants/search?shiftId=${encodeURIComponent(shiftId)}&q=${encodeURIComponent(query)}`),
  reportScope: () => request<ReportScope>('/operations/reports/scope'),
  netSales: (fromDate: string, toDate: string, locationId: string) => request<NetSalesReport>(`/operations/reports/net-sales?${new URLSearchParams({ fromDate, toDate, locationId })}`),
  productSales: (fromDate: string, toDate: string, locationId: string) => request<ProductSalesReport>(`/operations/reports/product-sales?${new URLSearchParams({ fromDate, toDate, locationId })}`),
  inventoryReport: (locationId: string, sku = '', paging?: Pick<ReportPagination, 'page' | 'size'>) =>
    request<InventoryReport>(`/operations/reports/inventory?${new URLSearchParams({ locationId, ...(sku ? { sku } : {}),
      ...(paging ? { page: String(paging.page), size: String(paging.size) } : {}) })}`),
  reconciliation: (fromDate: string, toDate: string, locationId: string,
    paging?: Pick<ReportPagination, 'page' | 'size'> & { exceptionsOnly?: boolean }) =>
    request<ReconciliationReport>(`/operations/reports/reconciliation?${new URLSearchParams({ fromDate, toDate, locationId,
      ...(paging ? { page: String(paging.page), size: String(paging.size) } : {}),
      ...(paging?.exceptionsOnly ? { exceptionsOnly: 'true' } : {}) })}`),
  async reconcilePaymentAttempt(attemptId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<PaymentReconciliationResult>(`/operations/payment-attempts/${encodeURIComponent(attemptId)}/reconcile`, {
      method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token },
    })
  },
  staffAccess: () => request<StaffAccessRecord[]>('/operations/staff-access'),
  globalStaffAccess: () => request<StaffAccessRecord[]>('/admin/identity/staff'),
  staffLocations: () => request<StaffLocation[]>('/operations/staff-access/locations'),
  staffCapabilities: () => request<{ code: string }[]>('/operations/staff-access/capabilities'),
  async setStaffCapability(accountId: string, permission: string, active: boolean) {
    const token = await csrf()
    return request<boolean>(`/operations/staff-access/${encodeURIComponent(accountId)}/capabilities/${encodeURIComponent(permission)}`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ active }) })
  },
  async setStaffAssignment(accountId: string, location: StaffLocation, active: boolean) {
    const token = await csrf()
    return request<boolean>(`/operations/staff-access/${encodeURIComponent(accountId)}/assignments`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ branchId: location.branchId, locationId: location.locationId, active }) })
  },
  async setAccountEnabled(accountId: string, active: boolean) {
    const token = await csrf()
    return request<boolean>(`/admin/identity/accounts/${encodeURIComponent(accountId)}/enabled`, { method: 'PUT', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ active }) })
  },
  async openPosShift(registerId: string) {
    const token = await csrf()
    return request<PosShift>('/operations/pos/shifts', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ registerId }) })
  },
  async closePosShift(shiftId: string) {
    const token = await csrf()
    return request<PosShift>(`/operations/pos/shifts/${encodeURIComponent(shiftId)}/close`, { method: 'POST', headers: { [token.headerName]: token.token } })
  },
  async sellPos(shiftId: string, variantId: string, expectedPriceVersionId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<PosReceipt>('/operations/pos/sales', { method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token }, body: JSON.stringify({ shiftId, variantId, expectedPriceVersionId }) })
  },
  async createPickup(orderId: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/orders/${encodeURIComponent(orderId)}/pickup-fulfillment`, { method: 'POST', headers: { [token.headerName]: token.token } })
  },
  async acceptFulfillment(fulfillmentId: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/fulfillments/${encodeURIComponent(fulfillmentId)}/accept`, { method: 'POST', headers: { [token.headerName]: token.token } })
  },
  async readyFulfillment(fulfillmentId: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/fulfillments/${encodeURIComponent(fulfillmentId)}/ready`, { method: 'POST', headers: { [token.headerName]: token.token } })
  },
  async handoverPickup(fulfillmentId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/pickup-fulfillments/${encodeURIComponent(fulfillmentId)}/handover`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
  async dispatchFulfillment(fulfillmentId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/fulfillments/${encodeURIComponent(fulfillmentId)}/dispatch`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
  async collectCash(fulfillmentId: string, shiftId: string, amount: number, key: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/fulfillments/${encodeURIComponent(fulfillmentId)}/collect-cash`, {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key, [token.headerName]: token.token },
      body: JSON.stringify({ shiftId, amount }),
    })
  },
  async refuseCod(fulfillmentId: string, key: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/fulfillments/${encodeURIComponent(fulfillmentId)}/refuse-cod`, {
      method: 'POST', headers: { 'Idempotency-Key': key, [token.headerName]: token.token },
    })
  },
  async deliverFulfillment(fulfillmentId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<PickupFulfillment>(`/fulfillments/${encodeURIComponent(fulfillmentId)}/delivered`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
}
