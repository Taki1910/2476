import type { StorefrontHomepage } from './merchandising'
import type { ProductPresentation } from './product-presentation'
import type { ProductEvidence } from './product-evidence'

export type Account = { accountId: string; login: string; roles: string[]; permissions: string[] }
export type ActivePromotion = { name: string; effectType: 'ITEM_PERCENT' | 'ITEM_FIXED' | string; percentageValue: number | null; fixedAmount: number | null; discountedFromAmount: number }
export type ShippingBenefit = { freeShippingThreshold: number | null; promotionName: string | null }
export type ProductMerchandising = { category: string | null; collection: string | null; featured: boolean; newArrival: boolean; campaignEligible: boolean; merchandisingRank: number; heroImage: string | null; primaryImage: string | null }
export type FitSummary = { fitTendency: 'RUNS_SMALL' | 'TRUE_TO_SIZE' | 'RUNS_LARGE'; widthProfile: 'NARROW' | 'REGULAR' | 'WIDE' }
export type ProductSummary = ProductMerchandising & { id: string; name: string; variantCount: number; availableVariantCount: number; fromAmount: number; presentation: ProductPresentation | null; evidence: ProductEvidence | null; fitSummary: FitSummary | null; availableSizes?: string[]; activePromotion?: ActivePromotion | null }
export type Variant = { id: string; sku: string; size: string; color: string; availability: 'AVAILABLE' | 'UNAVAILABLE'; amount: number }
export type SizeOption = { size: string; variantId: string | null; sku: string | null; availability: 'AVAILABLE' | 'UNAVAILABLE'; amount: number | null; availableAlternativeColors: string[] }
export type PickupBranch = {
  branchId: string
  name: string
  available: boolean
  opensAt: string
  closesAt: string
  openNow: boolean
  preparationMinutes: { min: number; max: number } | null
}
export type ColorOption = { color: string; sizes: SizeOption[] }
export type InterpretedQuery = { colors: string[]; categories: string[]; maximumPrice: number | null; skuLookup: boolean; sizes?: string[] }
export type DiscoveryResponse = { query: string; results: ProductSummary[]; suggestions: ProductSummary[]; interpreted: InterpretedQuery }
export type ProductPricing = { state: 'SINGLE' | 'RANGE'; minimumAmount: number; maximumAmount: number; currency: 'VND' }
export type ProductEvidenceMedia = { url: string; position: number; alt: string }
export type ProductFitRange = { size: string; minimumFootLengthMm: number; maximumFootLengthMm: number; minimumFootWidthMm: number; maximumFootWidthMm: number }
export type ProductFitGuidance = { sizeSystem: 'EU'; fitTendency: 'RUNS_SMALL' | 'TRUE_TO_SIZE' | 'RUNS_LARGE'; widthProfile: 'NARROW' | 'REGULAR' | 'WIDE'; fitAssistantSupported: boolean; ranges: ProductFitRange[] }
export type ProductDetail = ProductMerchandising & { id: string; name: string; fitSupported?: boolean; variants: Variant[]; options: ColorOption[]; pricing: ProductPricing; media: ProductEvidenceMedia[]; fitGuidance: ProductFitGuidance | null; presentation: ProductPresentation | null; evidence: ProductEvidence | null; fitSummary: FitSummary | null; activePromotion?: ActivePromotion | null }
export type FitAnalysis = {
  status: 'SUCCESS' | 'RETAKE' | 'UNSUPPORTED_PRODUCT'
  retakeReason?: string
  footLengthMm?: number
  footWidthMm?: number
  recommendedSize?: string
  alternativeSize?: string
  analysisConfidence?: 'HIGH' | 'MEDIUM'
  analysisScore?: number
  explanation?: string
  warning?: string
  sizeSystem?: 'EU'
  fitTendency?: 'TRUE_TO_SIZE' | 'RUNS_SMALL' | 'RUNS_LARGE'
  widthProfile?: 'NARROW' | 'REGULAR' | 'WIDE'
  recommendedAvailable?: boolean
  selectedColorAvailable?: boolean | null
  availableColors: string[]
}
export type StylingAlternative = { id: string; name: string; category: string | null; fromAmount: number; image: string | null }
export type StylingCheckResult = {
  status: 'ANALYZED' | 'UNAVAILABLE'
  unavailableReason?: string | null
  outfitObserved?: string | null
  compatibilityLevel?: 'HIGH' | 'MEDIUM' | 'LOW' | null
  reasons: string[]
  stylingAdvice?: string | null
  alternatives: StylingAlternative[]
}
export type MerchandisingCandidateType = 'ALL' | 'BEST_SELLER' | 'PROMOTED' | 'NEEDS_REVIEW'
export type MerchandisingSellability = 'SELLABLE' | 'NO_PUBLISHED_VARIANT' | 'NO_EFFECTIVE_PRICE' | 'SOLD_OUT'
export type MerchandisingPromotionState = 'ACTIVE' | 'SCHEDULED'
export type MerchandisingReadinessClass = 'NOT_SELLABLE' | 'PRESENTATION_WEAK' | 'EVIDENCE_INCOMPLETE'
export type MerchandisingSalesEvidence = { units30d: number; grossSalesValue30d: number; periodStart: string; periodEnd: string; complete: boolean }
export type MerchandisingPromotionEvidence = { familyId: string; revisionId: string; name: string; effectType: string; percentageValue: number | null; fixedAmount: number | null; validFrom: string; validTo: string | null; state: MerchandisingPromotionState }
export type MerchandisingPlacement = { sectionId: string; sectionType: string; position: number; titleVi: string; titleEn: string }
export type MerchandisingReadinessWarning = { code: string; classification: MerchandisingReadinessClass }
export type MerchandisingCandidate = { productId: string; name: string; category: string | null; collection: string | null; imageUrl: string | null; colors: string[]; newArrival: boolean; sellability: MerchandisingSellability; aggregateAvailable: number; sales: MerchandisingSalesEvidence; promotions: MerchandisingPromotionEvidence[]; publishedPlacements: MerchandisingPlacement[]; draftPlacements: MerchandisingPlacement[]; warnings: MerchandisingReadinessWarning[]; reasonCodes: string[] }
export type MerchandisingCandidatePage = { candidates: MerchandisingCandidate[]; page: number; size: number; totalItems: number; totalPages: number }
export type MerchandisingCandidateQuery = { query?: string; type?: MerchandisingCandidateType; page?: number; size?: number }
export type MerchandisingAssistantAvailability = { enabled: boolean; available: boolean; status: 'AVAILABLE' | 'DISABLED' | 'NOT_CONFIGURED' }
export type MerchandisingCopyLocale = 'VI' | 'EN'
export type MerchandisingCopyField = 'TITLE' | 'SUPPORTING_TEXT' | 'CTA_LABEL'
export type MerchandisingCopyRequest = { locale: MerchandisingCopyLocale; field: MerchandisingCopyField; currentText: string; instruction: string; sectionPurpose: string; productIds: string[]; promotionFamilyId: string | null }
export type MerchandisingCopySuggestion = { primary: string; alternatives: string[]; notes: string }
export type MerchandisingIntent = 'BEST_SELLERS' | 'PROMOTED' | 'NEEDS_REVIEW' | 'SEARCH' | 'UNSUPPORTED'
export type MerchandisingIntentResult = { intent: MerchandisingIntent; query: string; explanation: string }
export type CartDemand = { variantId: string; quantity: number }
export type CartQuoteItem = CartDemand & { productName: string; sku: string; size: string; color: string; priceVersionId: string; unitPriceAmount: number; totalAmount: number }
export type PromotionAdjustment = { name:string; layer:'ITEM'|'ORDER_AUTOMATIC'|'VOUCHER_SELECTED'|'SHIPPING'; amount:number; acquisitionMode?:'AUTOMATIC'|'CODE'|'CLAIMABLE'; maskedCode?:string; claimId?:string }
export type VoucherSelection = { type:'NONE' } | { type:'CODE'; code:string } | { type:'CLAIM'; claimId:string }
export type PublicOffer = { familyId:string; acquisitionMode:'CODE'|'CLAIMABLE'; name:string; customerSummary:string; customerTerms:string; effectType:'ORDER_PERCENT'|'ORDER_FIXED'|'FREE_SHIPPING'; percentageValue?:number; fixedAmount?:number; minimumSpendAmount?:number; validFrom:string; validTo?:string; claimable:boolean; code?:string|null }
export type VoucherClaim = { claimId:string; familyId:string; claimStatus:'CLAIMED'|'REVOKED'; claimedAt:string; revokedAt?:string }
export type VoucherClaimState = { familyId:string; claimed:boolean; claim:VoucherClaim|null; offerAvailability:'UNCLAIMED'|'AVAILABLE'|'RESERVED'|'USED'|'EXPIRED'|'REVOKED'|'UNAVAILABLE' }
export type SavedVoucher = { claimId:string; claimStatus:'CLAIMED'|'REVOKED'; claimedAt:string; offer:PublicOffer; offerAvailability:'AVAILABLE'|'RESERVED'|'USED'|'EXPIRED'|'REVOKED'|'UNAVAILABLE'; termsAvailable:boolean }
export type Page<T> = { items:T[]; page:number; size:number; hasNext:boolean }
export type PickupLocation = { id: string; branchId?: string; code: string; name: string }
export type GeoReference = { code: string; label: string }
export type ShippingRule = { id: string; familyId: string; revisionNumber: number; status: 'DRAFT'|'PUBLISHED'|'RETIRED'|'INVALIDATED'; originScope: 'LOCATION'|'GLOBAL'; originLocationId?: string; provinceCode: string; districtCode: string; zoneCode: 'LOCAL_CORE'|'LOCAL_OUTER'|'INTER_PROVINCE'; feeAmount: number; priority: number; validFrom: string; validTo?: string }
export type ShippingLocation = { id:string; code:string; name:string; branchId:string; branchCode:string }
export type DeliveryDetails = { receiverName: string; receiverPhone: string; provinceCode: string; districtCode: string; wardCode: string; addressLine: string; note?: string }
export type FulfillmentChoice = { type: 'PICKUP'; pickupLocationId: string } | { type: 'DELIVERY'; delivery: DeliveryDetails }
export type CartQuote = { deliveryDays?: { min: number; max: number } | null; id: string; quotedAt: string; expiresAt: string; currency: 'VND'; fulfillmentType: 'PICKUP' | 'DELIVERY'; originLocationId?: string; originBranchId?: string; destinationProvinceCode?: string; destinationDistrictCode?: string; destinationWardCode?: string; shippingZoneCode?: string; merchandiseAmount: number; merchandiseDiscountAmount:number; shippingFeeAmount: number; shippingDiscountAmount:number; totalAmount: number; items: CartQuoteItem[]; adjustments:PromotionAdjustment[]; pickupLocations: PickupLocation[] }
export type DeliveryArea = { destinationProvinceCode: string; destinationDistrictCode: string; destinationWardCode: string }
export type ShippingEstimate = { deliveryDays?: { min: number; max: number } | null; currency: 'VND'; calculatedAt: string; merchandiseAmount: number; shippingFeeAmount: number; estimatedTotalAmount: number }
export type OrderItem = CartDemand & { id: string; reservationId: string | null; priceVersionId: string; sku: string; size: string; color: string | null; locationId: string; unitPriceAmount: number; totalAmount: number; productName?: string | null }
export type FulfillmentStatus = 'PENDING' | 'PICKING' | 'PREPARED' | 'OUT_FOR_DELIVERY' | 'DELIVERED' | 'HANDED_OVER' | 'CANCELLED'
export type Order = { paymentMethod?: 'VNPAY' | 'COD' | 'PAY_AT_PICKUP' | null; id: string; orderReference: string; items: OrderItem[]; itemCount: number; reservationId: string | null; reservationExpiresAt: string | null; priceQuoteId: string | null; priceVersionId: string | null; ownerAccountId: string; responsibleBranchId: string; status: 'PENDING_PAYMENT' | 'PAID' | 'CANCELLED'; createdAt: string; cancelledAt?: string; paidAt?: string; variantId: string | null; sku: string | null; size: string | null; locationId: string; locationCode: string; locationName: string; quantity: number; unitPriceAmount: number | null; currency: 'VND'; merchandiseAmount:number; merchandiseDiscountAmount:number; shippingDiscountAmount:number; adjustments:PromotionAdjustment[]; totalAmount: number; pickupStatus: 'PENDING_PAYMENT' | 'CANCELLED' | 'PAID_WAITING_PREPARATION' | 'READY_FOR_PICKUP' | 'READY_FOR_DISPATCH' | 'OUT_FOR_DELIVERY' | 'DELIVERED' | 'PICKED_UP' | 'CANCELLATION_PROCESSING' | 'CANCELLED_PAYMENT_REVERSED' | 'CANCELLED_REVERSAL_FAILED' | 'CANCELLED_REVERSAL_REVIEW'; fulfillmentType?: 'PICKUP' | 'DELIVERY'; fulfillmentStatus?: FulfillmentStatus; financialVoidStatus?: VoidStatus; cancellationEligible: boolean; acceptedAt?: string; readyAt?: string; handedOverAt?: string; dispatchedAt?: string; deliveredAt?: string; fulfillmentCancelledAt?: string; receiverName?: string; receiverPhone?: string; deliveryProvinceCode?: string; deliveryProvinceLabel?: string; deliveryDistrictCode?: string; deliveryDistrictLabel?: string; deliveryWardCode?: string; deliveryWardLabel?: string; deliveryAddressLine?: string; addressResolutionVersion?: string; deliveryAddress?: string; deliveryNote?: string; deliveryFeeAmount: number }
export type PromotionRule={id:string;familyId:string;revisionNumber:number;name:string;status:'DRAFT'|'PUBLISHED'|'RETIRED'|'INVALIDATED';layer:'ITEM'|'ORDER_AUTOMATIC'|'SHIPPING';effectType:'ITEM_PERCENT'|'ITEM_FIXED'|'ORDER_PERCENT'|'ORDER_FIXED'|'FREE_SHIPPING';percentageValue?:number;fixedAmount?:number;minimumSpendAmount?:number;buyQuantity?:number;globalUsageLimit?:number;perCustomerUsageLimit?:number;priority:number;validFrom:string;validTo?:string;productIds:string[];customerSummary?:string;customerTerms?:string;acquisitionMode:'AUTOMATIC'|'CODE'|'CLAIMABLE';normalizedCode?:string;publiclyDiscoverable:boolean}
export type PromotionDraft=Omit<PromotionRule,'id'|'status'|'familyId'|'normalizedCode'|'publiclyDiscoverable'>&{familyId?:string;normalizedCode?:string;publiclyDiscoverable?:boolean}
export type PromotionUsageMetrics={claimed:number;revoked:number;reserved:number;redeemed:number;released:number;paidAppliedOrders:number;discountGranted:number}
export type PromotionProductReference={id:string;name:string;category:string|null;publishedVariantCount:number;minimumAmount:number|null;sellable:boolean}
export type PromotionCampaign={familyId:string;state:'DRAFT'|'SCHEDULED'|'ACTIVE'|'ENDED'|'RETIRED'|'INVALIDATED';asOf:string;acquisitionMode:'AUTOMATIC'|'CODE'|'CLAIMABLE';normalizedCode:string|null;publiclyDiscoverable:boolean;currentPublished:PromotionRule|null;drafts:PromotionRule[];revisions:PromotionRule[];targetProducts:PromotionProductReference[];usage:PromotionUsageMetrics}
export type PromotionCampaignList={asOf:string;items:PromotionCampaign[]}
export type PromotionPreview={asOf:string;product:{productId:string;productName:string;variantId:string;sku:string;unitPriceAmount:number};quantity:number;merchandiseAmount:number;merchandiseDiscountAmount:number;shippingFeeAmount:number;shippingDiscountAmount:number;totalAmount:number;adjustments:{name:string;effectType:string;layer:string;baseAmount:number;discountAmount:number}[]}
export type ManagedVoucherClaim={claimId:string;familyId:string;claimedRevisionId:string;customerId:string;customerLogin:string;claimStatus:'CLAIMED'|'REVOKED';claimedAt:string;revokedAt:string|null;reserved:number;redeemed:number;released:number}
export type OrderPage = { items: Order[]; page: number; size: number; hasNext: boolean }
export type PaymentAttempt = { id: string; orderId: string; provider: 'VNPAY'; merchantTransactionReference: string; status: 'PENDING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'EXPIRED' | 'REVIEW_REQUIRED'; amount: number; currency: 'VND'; createdAt: string; expiresAt: string; cancelledAt?: string; resolvedAt?: string; providerTransactionNo?: string; providerResponseCode?: string; providerTransactionStatus?: string; providerPaidAt?: string }
export type PaymentInitiation = { attempt: PaymentAttempt; paymentUrl: string; created: boolean }
export type VoidStatus = 'PROCESSING' | 'SUCCEEDED' | 'FAILED_RETRYABLE' | 'UNKNOWN' | 'REVIEW_REQUIRED'
export type VoidView = { id: string; orderId: string; status: VoidStatus; amount: number; currency: 'VND'; attemptId: string; generation: number; attemptStatus: string; allocationStatuses: string[]; createdAt: string; resolvedAt?: string }
export type CancellationResult = { orderId: string; fulfillmentId: string; fulfillmentStatus: 'CANCELLED'; financialVoid: VoidView }
export type PickupFulfillment = { id: string; orderId: string; branchId: string; locationId: string; type: 'PICKUP' | 'DELIVERY'; status: FulfillmentStatus; createdAt: string; pickingStartedAt?: string; preparedAt?: string; handedOverAt?: string; dispatchedAt?: string; deliveredAt?: string; cancelledAt?: string; receiverName?: string; receiverPhone?: string; deliveryProvinceCode?: string; deliveryProvinceLabel?: string; deliveryDistrictCode?: string; deliveryDistrictLabel?: string; deliveryWardCode?: string; deliveryWardLabel?: string; deliveryAddressLine?: string; addressResolutionVersion?: string; deliveryAddress?: string; deliveryNote?: string; deliveryFeeAmount: number }
export type PickupItem = { sku: string; size: string; color: string | null; quantity: number; productName?: string | null }
export type PickupTask = { orderId: string; fulfillmentId?: string; branchId: string; branchCode: string; branchName: string; locationId: string; locationCode: string; locationName: string; items: PickupItem[]; itemCount: number; sku: string | null; size: string | null; quantity: number; orderStatus: Order['status']; paymentMethod?: Order['paymentMethod']; totalAmount?: number; fulfillmentType: 'PICKUP' | 'DELIVERY'; fulfillmentStatus: 'NOT_CREATED' | FulfillmentStatus; createdAt?: string; pickingStartedAt?: string; preparedAt?: string; handedOverAt?: string; dispatchedAt?: string; deliveredAt?: string; cancelledAt?: string; receiverName?: string; receiverPhone?: string; deliveryAddress?: string; deliveryNote?: string; deliveryFeeAmount: number; financialVoidStatus?: VoidStatus }
export type PosRegister = { id: string; code: string; locationId: string; locationCode: string; locationName: string; branchId: string }
export type PosShift = { id: string; register: PosRegister; status: 'OPEN' | 'CLOSED'; openedAt: string; closedAt?: string; expectedCash: number; currency: 'VND' }
export type PosSaleState = 'SELLABLE' | 'SOLD_OUT_HERE' | 'RETIRED' | 'NOT_PUBLISHED' | 'PRICE_UNAVAILABLE'
export type PosVariant = { id: string; productName: string; thumbnail?: string; sku: string; barcode?: string; size: string; color: string; lifecycleState: string; saleState: PosSaleState; priceVersionId?: string; amount: number | null; currency: 'VND'; onHand: number; reserved: number; available: number; registerId: string; registerCode: string; locationId: string; locationCode: string; locationName: string }
export type PosReceipt = { orderId: string; saleId: string; tenderId: string; shiftId: string; registerId: string; registerCode: string; locationId: string; locationCode: string; locationName: string; soldAt: string; sku: string; size: string; color: string; quantity: number; unitPrice: number; total: number; currency: 'VND'; tender: 'CASH'; fulfillmentStatus: 'HANDED_OVER' }
export type ReportLocation = { branchId: string; branchCode: string; branchName: string; locationId: string; locationCode: string; locationName: string }
export type ReportScope = { asOf: string; businessTimezone: 'Asia/Ho_Chi_Minh'; defaultFromDate: string; defaultToDate: string; locations: ReportLocation[] }
export type ReportContext = { from?: string; to?: string; asOf: string; businessTimezone: 'Asia/Ho_Chi_Minh'; scope: ReportLocation }
export type MerchandiseBreakdown = { itemDiscount: string; orderDiscount: string; voucherDiscount: string; merchandiseNetBeforeReversal: string }
export type NetSalesReport = MerchandiseBreakdown & { context: ReportContext; onlineGross: string; posGross: string; grossSales: string; successfulVoids: string; netSales: string; exceptionAmount: string; exceptionCount: number; currency: 'VND'; merchandiseGross: string; shippingGross: string; shippingDiscount: string; shippingNetBeforeReversal: string; merchandiseVoids: string; shippingVoids: string; unallocatedLegacyVoids: string }
export type ProductSalesRow = MerchandiseBreakdown & { variantId: string; sku: string; size: string; onlineGross: string; posGross: string; grossSales: string; successfulVoids: string; netSales: string }
export type ProductSalesReport = MerchandiseBreakdown & { context: ReportContext; rows: ProductSalesRow[]; onlineGross: string; posGross: string; grossSales: string; successfulVoids: string; netSales: string; currency: 'VND'; unallocatedLegacyVoids: string }
export type InventoryRow = { variantId: string; productName: string; sku: string; size: string; onHand: number; reserved: number; available: number; updatedAt: string }
export type InventoryMovement = { id: string; orderId?: string; variantId: string; sku: string; type: string; onHandDelta: number; reservedDelta: number; occurredAt: string }
export type InventoryReservation = { id: string; variantId: string; sku: string; quantity: number; status: string; createdAt: string; expiresAt?: string }
export type ReportPagination = { page: number; size: number; hasNext: boolean }
export type InventoryReport = { context: ReportContext; sku?: string; rows: InventoryRow[]; movements: InventoryMovement[]; reservations: InventoryReservation[]; pagination?: ReportPagination; lowStockCount?: number }
export type ReconciliationEntry = { category: string; referenceId: string; orderId: string; status: string; amount: string; netEffect: string; occurredAt: string; exception: boolean }
export type ReconciliationReport = { context: ReportContext; entries: ReconciliationEntry[]; exceptionAmount: string; exceptionCount: number; currency: 'VND'; pagination?: ReportPagination }
export type PaymentReconciliationResult = { attemptId: string; orderId: string; providerReference: string; previousState: string; currentState: string; outcome: 'RESOLVED_PAID'|'RESOLVED_FAILED'|'STILL_UNRESOLVED'|'STILL_REVIEW_REQUIRED'; resolved: boolean; replayed: boolean }
export type Problem = { status?: number; code?: string; detail?: string; variantId?: string; fieldErrors?: Record<string, string>; retryable?: boolean; reuseSameIdempotencyKey?: boolean }
export type StaffLocation = { branchId: string; branchCode: string; branchName: string; locationId: string; locationCode: string; locationName: string }
export type StaffAccessRecord = { accountId: string; login: string; status: string; baseRole: string; inheritedPermissions: string[]; directCapabilities: string[]; assignments: StaffLocation[] }
export type ManagerInventorySummary = { onHand: number; reserved: number; available: number; state: 'AVAILABLE' | 'SOLD_OUT' | 'NO_INVENTORY_EVIDENCE'; updatedAt: string | null }
export type ManagerProductListItem = { id: string; name: string; category: string | null; collection: string | null; variantCount: number; publishedVariantCount: number; draftVariantCount: number; retiredVariantCount: number; minCurrentPrice: number | null; maxCurrentPrice: number | null; pricingComplete: boolean; hasDuplicateOptions: boolean; publication: 'UNPUBLISHED' | 'PUBLISHED' | 'PARTIALLY_PUBLISHED'; inventory: ManagerInventorySummary | null }
export type ManagerVariantDetail = { id: string; sku: string; barcode: string | null; barcodeEditable: boolean; size: string; color: string; status: 'DRAFT' | 'PUBLISHED' | 'RETIRED'; entityVersion: number; currentPrice: number | null; pricingComplete: boolean; duplicateOptionCombination: boolean; inventory: ManagerInventorySummary | null; publishReady: boolean; publishReadinessCodes: string[] }
export type ManagerProductDetail = { id: string; name: string; category: string | null; collection: string | null; heroImage: string | null; primaryImage: string | null; evidence: ProductEvidence | null; entityVersion: number; variantCount: number; publishedVariantCount: number; hasDuplicateOptions: boolean; variants: ManagerVariantDetail[] }
export type ManagerInventoryBalance = { variantId: string; sku: string; size: string; color: string; status: 'DRAFT' | 'PUBLISHED' | 'RETIRED'; locationId: string; locationCode: string; locationName: string; branchId: string; branchCode: string; branchName: string; hasBalance: boolean; onHand: number; reserved: number; available: number; balanceVersion: number | null; updatedAt: string | null }
export type ManagerProductInventory = { productId: string; balances: ManagerInventoryBalance[] }
export type ManagerInventoryReceipt = { movementId: string; variantId: string; locationId: string; quantity: number; beforeOnHand: number; afterOnHand: number; reserved: number; available: number; onHandDelta: number; reservedDelta: number; note: string | null; created: boolean }
export type InventoryTransferLine = { variantId: string; sku: string; requestedQuantity: number; dispatchedQuantity: number; receivedQuantity: number }
export type InventoryTransfer = { transferId: string; sourceLocationId: string; sourceLocationCode: string; sourceLocationName: string; destinationLocationId: string; destinationLocationCode: string; destinationLocationName: string; status: 'DRAFT' | 'DISPATCHED' | 'RECEIVED'; createdAt: string; dispatchedAt: string | null; receivedAt: string | null; items: InventoryTransferLine[]; replayed: boolean }
export type InventoryTransferLocation = { branchId: string; branchCode: string; locationId: string; locationCode: string; locationName: string }
export type InventoryTransferStock = { locationId: string; variantId: string; sku: string; productName: string; onHand: number; reserved: number; available: number }
export type InventoryTransferOptions = { locations: InventoryTransferLocation[]; stock: InventoryTransferStock[] }
export type CreateInventoryTransfer = { sourceLocationId: string; destinationLocationId: string; items: { variantId: string; quantity: number }[] }
export type ManagerProductState = { id: string; name: string; category: string | null; collection: string | null; heroImage: string | null; primaryImage: string | null; entityVersion: number }
export type ManagerProductCommand = { name: string; category: string | null; collection: string | null; heroImage: string | null; primaryImage: string | null }
export type ManagerVariantCommand = { sku: string; size: string; color: string; barcode?: string | null }
export type ProductEvidenceState = { productId: string; name: string; category: string | null; collection: string | null; availableColors: string[]; fitProfile: FitSummary | null; evidence: ProductEvidence | null; entityVersion: number }
export type ProductPresentationReference = { id: string; name: string; category: string | null; collection: string | null }

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string, public variantId?: string,
    public retryAfterSeconds?: number, public fieldErrors: Record<string, string> = {},
    public retryable = false, public reuseSameIdempotencyKey = false) {
    super(message)
  }
}

export const SESSION_ENDED_EVENT = 'shoe-commerce:session-ended'

async function parse<T>(response: Response): Promise<T> {
  if (response.ok) return response.status === 204 ? undefined as T : response.json() as Promise<T>
  const problem = await response.json().catch(() => ({} as Problem)) as Problem
  const retry = response.headers.get('Retry-After') ?? ''
  const retryAfterSeconds = response.status === 429 && /^\d+$/.test(retry) && Number.isSafeInteger(Number(retry)) && Number(retry) > 0 ? Number(retry) : undefined
  throw new ApiError(response.status, problem.code ?? `HTTP_${response.status}`, problem.detail ?? 'The request could not be completed.', problem.variantId, retryAfterSeconds, problem.fieldErrors, problem.retryable === true, problem.reuseSameIdempotencyKey === true)
}

// Demand identity only; amounts and availability are exclusively server-owned.
export function normalizeCartDemand(items: CartDemand[]): CartDemand[] {
  if (!items.length || items.length > 50) throw new Error('Invalid cart size')
  const merged = new Map<string, number>()
  for (const item of items) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(item.variantId)
      || !Number.isInteger(item.quantity) || item.quantity < 1 || item.quantity > 10) throw new Error('Invalid cart line')
    const variantId = item.variantId.toLowerCase()
    const quantity = (merged.get(variantId) ?? 0) + item.quantity
    if (quantity > 10) throw new Error('Invalid cart quantity')
    merged.set(variantId, quantity)
  }
  return [...merged].sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0).map(([variantId, quantity]) => ({ variantId, quantity }))
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const timeout = AbortSignal.timeout(20_000)
  const signal = init?.signal ? AbortSignal.any([init.signal, timeout]) : timeout
  const response = await fetch(`/api/v1${path}`, { credentials: 'include', ...init, signal })
  if (response.status === 401 || response.status === 403) clearCsrfCache()
  if (response.status === 401 && path !== '/auth/login') window.dispatchEvent(new Event(SESSION_ENDED_EVENT))
  return parse<T>(response)
}

let cachedCsrf: Promise<{ headerName: string; token: string }> | null = null
export function clearCsrfCache() { cachedCsrf = null }

export async function csrf(signal?: AbortSignal): Promise<{ headerName: string; token: string }> {
  signal?.throwIfAborted()
  if (!cachedCsrf) {
    const pending = request<{ headerName: string; token: string }>('/auth/csrf').catch(error => {
      if (cachedCsrf === pending) cachedCsrf = null
      throw error
    })
    cachedCsrf = pending
  }
  const pending = cachedCsrf
  if (!signal) return pending

  // A caller can stop waiting without cancelling the token request shared by other mutations.
  const token = await new Promise<Awaited<typeof pending>>((resolve, reject) => {
    const abort = () => reject(signal.reason)
    signal.addEventListener('abort', abort, { once: true })
    void pending.then(resolve, reject).finally(() => signal.removeEventListener('abort', abort))
  })
  signal.throwIfAborted()
  return token
}

export const api = {
  me: () => request<Account>('/auth/me'),
  products: (query = '') => request<ProductSummary[]>(`/storefront/products${query ? `?q=${encodeURIComponent(query)}` : ''}`),
  discovery: (query: string) => request<DiscoveryResponse>(`/storefront/discovery?q=${encodeURIComponent(query)}`),
  product: (id: string) => request<ProductDetail>(`/storefront/products/${encodeURIComponent(id)}`),
  pickupBranches: (productId: string, variantId: string, signal: AbortSignal) =>
    request<PickupBranch[]>(`/storefront/products/${encodeURIComponent(productId)}/variants/${encodeURIComponent(variantId)}/branches`, { signal }),
  async fitAnalysis(productId: string, image: File, selectedColor?: string, signal?: AbortSignal) {
    const token = await csrf(signal)
    signal?.throwIfAborted()
    const form = new FormData()
    form.append('image', image)
    const query = selectedColor ? `?selectedColor=${encodeURIComponent(selectedColor)}` : ''
    return request<FitAnalysis>(`/storefront/products/${encodeURIComponent(productId)}/fit-analysis${query}`, {
      method: 'POST', headers: { [token.headerName]: token.token }, body: form, signal,
    })
  },
  stylingAvailability: (signal: AbortSignal) => request<{ available: boolean }>('/storefront/products/styling-availability', { signal }),
  async stylingCheck(productId: string, image: File, language: 'vi' | 'en', signal?: AbortSignal) {
    const token = await csrf(signal)
    signal?.throwIfAborted()
    return request<StylingCheckResult>(`/storefront/products/${encodeURIComponent(productId)}/styling-check`, {
      method: 'POST', headers: { 'Content-Type': image.type, 'Accept-Language': language, [token.headerName]: token.token },
      body: image, signal,
    })
  },
  shippingBenefits: () => request<ShippingBenefit>('/storefront/shipping-benefits'),
  storefrontHomepage: () => request<StorefrontHomepage<ProductSummary, PublicOffer>>('/storefront/homepage'),
  async login(username: string, password: string) {
    const token = await csrf()
    const body = new URLSearchParams({ username, password })
    try {
      return await request<Account>('/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded', [token.headerName]: token.token }, body })
    } finally {
      clearCsrfCache()
    }
  },
  async register(login: string, password: string) {
    const token = await csrf()
    try {
      return await request<{ accountId: string; login: string }>('/auth/register', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body: JSON.stringify({ login, password }) })
    } finally {
      clearCsrfCache()
    }
  },
  async logout() {
    const token = await csrf()
    try {
      return await request<void>('/auth/logout', { method: 'POST', headers: { [token.headerName]: token.token } })
    } finally {
      clearCsrfCache()
    }
  },
  provinces: () => request<GeoReference[]>('/reference/provinces'),
  districts: (provinceCode: string) => request<GeoReference[]>(`/reference/provinces/${encodeURIComponent(provinceCode)}/districts`),
  wards: (provinceCode: string, districtCode: string) => request<GeoReference[]>(`/reference/provinces/${encodeURIComponent(provinceCode)}/districts/${encodeURIComponent(districtCode)}/wards`),
  publicOffers: (page=0,size=20)=>request<Page<PublicOffer>>(`/storefront/promotions?page=${page}&size=${size}`),
  publicOffer: (familyId:string)=>request<PublicOffer>(`/storefront/promotions/${encodeURIComponent(familyId)}`),
  savedVouchers: (page=0,size=20)=>request<Page<SavedVoucher>>(`/me/voucher-claims?page=${page}&size=${size}`),
  voucherClaimState: (familyId:string)=>request<VoucherClaimState>(`/me/voucher-claims/${encodeURIComponent(familyId)}`),
  async claimVoucher(familyId:string){const token=await csrf();return request<VoucherClaim>(`/me/voucher-claims/${encodeURIComponent(familyId)}`,{method:'PUT',headers:{[token.headerName]:token.token}})},
  async shippingEstimate(items: CartDemand[], area: DeliveryArea) {
    const body = JSON.stringify({ items: normalizeCartDemand(items), ...area })
    const token = await csrf()
    return request<ShippingEstimate>('/storefront/shipping-estimates', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body })
  },
  async cartQuote(items: CartDemand[], fulfillment?: { type: 'PICKUP' } | ({ type: 'DELIVERY' } & DeliveryArea), voucherSelection:VoucherSelection={type:'NONE'}) {
    const body = JSON.stringify({ items: normalizeCartDemand(items), fulfillment: fulfillment ?? { type: 'PICKUP' }, voucherSelection })
    const token = await csrf()
    return request<CartQuote>('/storefront/cart-quotes', { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, body })
  },
  async cartCheckout(quoteId: string, items: CartDemand[], idempotencyKey: string, fulfillment: FulfillmentChoice,
    paymentMethod?: NonNullable<Order['paymentMethod']>) {
    const body = JSON.stringify({ quoteId, items: normalizeCartDemand(items), fulfillment, paymentMethod })
    const token = await csrf()
    return request<Order>('/orders/cart-checkout', { method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token }, body })
  },
  async cancelOrder(orderId: string) {
    const token = await csrf()
    return request<Order>(`/orders/${encodeURIComponent(orderId)}/cancel`, { method: 'POST', headers: { [token.headerName]: token.token } })
  },
  async cancelConfirmed(orderId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<CancellationResult>(`/orders/${encodeURIComponent(orderId)}/cancel`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
  async retryVoid(orderId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<VoidView>(`/orders/${encodeURIComponent(orderId)}/void/retry`, { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token } })
  },
  order: (orderId: string) => request<Order>(`/orders/${encodeURIComponent(orderId)}`),
  orders: (page = 0, size = 20) => request<OrderPage>(`/orders?page=${page}&size=${size}`),
  paymentAttempt: (attemptId: string) => request<PaymentAttempt>(`/payment-attempts/${encodeURIComponent(attemptId)}`),
  async pay(orderId: string, idempotencyKey: string) {
    const token = await csrf()
    return request<PaymentInitiation>(`/orders/${encodeURIComponent(orderId)}/payments`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey, [token.headerName]: token.token },
    })
  },
}
