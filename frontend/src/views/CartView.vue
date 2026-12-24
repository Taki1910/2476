<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { provinceDistrictCode } from '../delivery-area'
import { api, ApiError, normalizeCartDemand, type CartQuote, type DeliveryArea, type FulfillmentChoice, type GeoReference, type Order, type PublicOffer, type SavedVoucher, type ShippingBenefit, type ShippingEstimate, type VoucherSelection } from '../api'
import { cart, cartCount, changedQuoteItems, MAX_CART_QUANTITY, removeFromCart, removePurchasedItems, restoreCartItem, savedCartDemand, setCartQuantity, type CartItem } from '../cart'
import { beginCheckout, checkoutLocked, checkoutRecovery, clearCheckout, invalidateRejectedCheckout, paymentDestination, readCheckout, recoverablePayment, submitCheckout, syncCheckoutStorage, withCheckoutLock } from '../checkout'
import CommerceItems from '../components/CommerceItems.vue'
import DemoPickupDetails from '../components/DemoPickupDetails.vue'
import OrderPriceBreakdown from '../components/OrderPriceBreakdown.vue'
import { canOpenVnPay, pendingCashLabel, formatDateTime, cartErrorCopy, errorCopy, formatExpiry, formatVnd, isExpired } from '../format'
import { messageLabel, t } from '../i18n'
import { handleProductImageError, PRODUCT_IMAGE_PLACEHOLDER, productAlt, productListingImage } from '../product-media'
import { GUEST_DELIVERY_AREA_KEY, session, signedInDeliveryKey } from '../session'
import { offerBenefit, voucherError } from '../voucher'

const router = useRouter()
const route = useRoute()
const quote = ref<CartQuote>()
let quotedSavedDemand: string | null | undefined
const shippingBenefit = ref<ShippingBenefit>()
const guestEstimate = ref<ShippingEstimate>()
const quoteLoading = ref(false)
const checkoutLoading = ref(false)
const failure = ref<unknown>()
const code=ref(''),savedVouchers=ref<SavedVoucher[]>([]),selectedClaim=ref(''),voucherLoading=ref(false),voucherListError=ref('')
const hasMoreVouchers = ref(false)
const publicClaimableOffers = ref<PublicOffer[]>([])
const claimingFamilyId = ref('')
const wardQuery = ref('')
const linkedFamily = computed(() => typeof route.query.voucher === 'string' ? route.query.voucher : '')
const linkedClaim = ref('')
const linkedVoucherError = ref('')
let linkedVoucherRequest = 0
const stalePreviousTotal=ref<number>(),staleFreshTotal=ref<number>(),staleNeedsReview=ref(false)
const paymentLoading = ref(false)
const paymentError = ref('')
const order = ref<Order>()
const pendingRemoveVariantId = ref<string | null>(null)
const lastRemoved = ref<{ item: CartItem; index: number } | null>(null)
const now = ref(Date.now())
const reviewPanel = ref<HTMLElement>()
const orderPanel = ref<HTMLElement>()
const payCash = ref(false)
const fulfillmentType = ref<'PICKUP' | 'DELIVERY'>('PICKUP')
const pickupLocationId = ref('')
const receiverName = ref('')
const receiverPhone = ref('')
const addressLine = ref('')
const deliveryNote = ref('')
const provinceCode = ref('')
const districtCode = ref('')
const wardCode = ref('')
const provinces = ref<GeoReference[]>([])
const districts = ref<GeoReference[]>([])
const legacyDistricts = computed(() => districts.value.filter(item => item.code !== provinceDistrictCode(provinceCode.value)))
const showDistrict = computed(() => legacyDistricts.value.length > 0 && districtCode.value !== provinceDistrictCode(provinceCode.value))

function selectDeliveryArea(options: GeoReference[], previous = '') {
  districts.value = options
  const preferred = previous && options.some(item => item.code === previous)
    ? previous : provinceDistrictCode(provinceCode.value)
  districtCode.value = options.find(item => item.code === preferred)?.code ?? ''
}
const wards = ref<GeoReference[]>([])
function normalizeSearchText(value: string) {
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D').toLowerCase()
}
const filteredWards = computed(() => {
  const q = normalizeSearchText(wardQuery.value.trim())
  if (!q) return wards.value
  return wards.value.filter(item => item.code === wardCode.value || normalizeSearchText(item.label).includes(q))
})
const provincesLoading = ref(false)
const provincesError = ref('')
const districtsLoading = ref(false)
const wardsLoading = ref(false)
let timer: number | undefined
let disposed = false
let districtLoadVersion = 0
let wardLoadVersion = 0
let restoringDeliveryDraft = false

type GuestDeliveryAreaDraft = { provinceCode: string; districtCode: string; wardCode: string }
type SignedInDeliveryDraft = { fulfillmentType: 'PICKUP' | 'DELIVERY'; provinceCode: string; districtCode: string; wardCode: string }
function saveGuestDeliveryArea() {
  if (session.account || typeof sessionStorage === 'undefined') return
  try {
    if (fulfillmentType.value === 'DELIVERY' && provinceCode.value) {
      const draft: GuestDeliveryAreaDraft = {
        provinceCode: provinceCode.value,
        districtCode: districtCode.value,
        wardCode: wardCode.value,
      }
      sessionStorage.setItem(GUEST_DELIVERY_AREA_KEY, JSON.stringify(draft))
    } else {
      sessionStorage.removeItem(GUEST_DELIVERY_AREA_KEY)
    }
  } catch { /* Transient delivery area draft is optional when storage is restricted. */ }
}
function saveSignedInDeliveryDraft() {
  if (!session.account || restoringDeliveryDraft || typeof sessionStorage === 'undefined') return
  try {
    const key = signedInDeliveryKey(session.account.accountId)
    if (fulfillmentType.value === 'DELIVERY' && cart.items.length > 0 && !order.value) {
      const draft: SignedInDeliveryDraft = {
        fulfillmentType: 'DELIVERY',
        provinceCode: provinceCode.value,
        districtCode: districtCode.value,
        wardCode: wardCode.value,
      }
      sessionStorage.setItem(key, JSON.stringify(draft))
    } else {
      sessionStorage.removeItem(key)
    }
  } catch { /* Transient delivery draft is optional when storage is restricted. */ }
}
function readSignedInDeliveryDraft(accountId: string): SignedInDeliveryDraft | null {
  if (typeof sessionStorage === 'undefined') return null
  try {
    const raw = sessionStorage.getItem(signedInDeliveryKey(accountId))
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<SignedInDeliveryDraft>
    if (parsed.fulfillmentType !== 'DELIVERY') return null
    return {
      fulfillmentType: 'DELIVERY',
      provinceCode: typeof parsed.provinceCode === 'string' ? parsed.provinceCode : '',
      districtCode: typeof parsed.districtCode === 'string' ? parsed.districtCode : '',
      wardCode: typeof parsed.wardCode === 'string' ? parsed.wardCode : '',
    }
  } catch { return null }
}
function clearSignedInDeliveryDraft(accountId: string) {
  if (typeof sessionStorage === 'undefined') return
  try { sessionStorage.removeItem(signedInDeliveryKey(accountId)) } catch { /* Optional storage cleanup. */ }
}
function consumeGuestDeliveryArea(): GuestDeliveryAreaDraft | null {
  if (typeof sessionStorage === 'undefined') return null
  try {
    const raw = sessionStorage.getItem(GUEST_DELIVERY_AREA_KEY)
    sessionStorage.removeItem(GUEST_DELIVERY_AREA_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<GuestDeliveryAreaDraft>
    if (typeof parsed.provinceCode !== 'string' || !parsed.provinceCode) return null
    return {
      provinceCode: parsed.provinceCode,
      districtCode: typeof parsed.districtCode === 'string' ? parsed.districtCode : '',
      wardCode: typeof parsed.wardCode === 'string' ? parsed.wardCode : '',
    }
  } catch { return null }
}
async function loadProvinces() {
  if (provinces.value.length) return true
  provincesLoading.value = true
  provincesError.value = ''
  try {
    provinces.value = await api.provinces()
    return true
  } catch (reason) {
    if (!disposed) provincesError.value = errorCopy(reason)
    return false
  } finally {
    if (!disposed) provincesLoading.value = false
  }
}

async function applyDeliveryDraft(draft: GuestDeliveryAreaDraft) {
  restoringDeliveryDraft = true
  try {
    fulfillmentType.value = 'DELIVERY'
    await loadProvinces()
    if (disposed || !draft.provinceCode || !provinces.value.some(item => item.code === draft.provinceCode)) return
    provinceCode.value = draft.provinceCode
    selectDeliveryArea(await api.districts(draft.provinceCode).catch(() => []), draft.districtCode)
    if (disposed || !districtCode.value) return
    wards.value = await api.wards(draft.provinceCode, districtCode.value).catch(() => [])
    if (draft.districtCode !== districtCode.value) return
    if (disposed || !draft.wardCode || !wards.value.some(item => item.code === draft.wardCode)) return
    wardCode.value = draft.wardCode
  } finally {
    await nextTick()
    restoringDeliveryDraft = false
  }
}

async function restoreDeliveryDraft() {
  if (!session.account || !cart.items.length) return
  const guestDraft = consumeGuestDeliveryArea()
  if (guestDraft) {
    await applyDeliveryDraft(guestDraft)
    saveSignedInDeliveryDraft()
    return
  }
  const signedDraft = readSignedInDeliveryDraft(session.account.accountId)
  if (signedDraft) await applyDeliveryDraft(signedDraft)
}

const expired = computed(() => quote.value ? isExpired(quote.value.expiresAt, now.value) : false)
const changes = computed(() => quote.value ? changedQuoteItems(quote.value, cart.items) : [])
const fieldErrors = computed(() => failure.value instanceof ApiError ? failure.value.fieldErrors : {})
const error = computed(() => failure.value && !Object.keys(fieldErrors.value).length ? cartErrorCopy(failure.value, cart.items) : '')
const affectedVariant = computed(() => (failure.value as { variantId?: string } | undefined)?.variantId)
const busy = computed(() => quoteLoading.value || checkoutLoading.value)
const selectedVoucher=computed(()=>quote.value?.adjustments.find(item=>item.acquisitionMode&&item.acquisitionMode!=='AUTOMATIC'))
const demandIdentity = computed(() => JSON.stringify(cart.items.map(({ variantId, quantity }) => ({ variantId, quantity }))))
const quoteFulfillment = computed<NonNullable<Parameters<typeof api.cartQuote>[1]>>(() => fulfillmentType.value === 'DELIVERY'
  ? { type: 'DELIVERY', destinationProvinceCode: provinceCode.value, destinationDistrictCode: districtCode.value, destinationWardCode: wardCode.value }
  : { type: 'PICKUP' })
const quoteContext = computed(() => ({ demand: demandIdentity.value, fulfillment: quoteFulfillment.value,
  accountId: session.account?.accountId, sessionGeneration: session.generation }))
const command = computed(() => checkoutRecovery.value.command)
const unresolved = computed(() => !!command.value && !command.value.rejected)
const fulfillment = computed<FulfillmentChoice | undefined>(() => {
  if (fulfillmentType.value === 'PICKUP') {
    return pickupLocationId.value ? { type: 'PICKUP', pickupLocationId: pickupLocationId.value } : undefined
  }
  if (!receiverName.value.trim() || !receiverPhone.value.trim() || !provinceCode.value || !districtCode.value || !wardCode.value || !addressLine.value.trim()) return
  return { type: 'DELIVERY', delivery: { receiverName: receiverName.value.trim(), receiverPhone: receiverPhone.value.trim(),
    provinceCode: provinceCode.value, districtCode: districtCode.value, wardCode: wardCode.value,
    addressLine: addressLine.value.trim(), ...(deliveryNote.value.trim() ? { note: deliveryNote.value.trim() } : {}) } }
})
function previewUnitAmount(item: CartItem) {
  return item.previewDiscountedAmount != null && item.previewDiscountedAmount < item.amount ? item.previewDiscountedAmount : item.amount
}
const estimatedMerchandiseAmount = computed(() => cart.items.reduce((total, item) => total + previewUnitAmount(item) * item.quantity, 0))
const freeShippingThreshold = computed(() => shippingBenefit.value?.freeShippingThreshold ?? null)
const freeShippingProgressBase = computed(() => quote.value
  ? Math.max(0, quote.value.merchandiseAmount - quote.value.merchandiseDiscountAmount)
  : estimatedMerchandiseAmount.value)
const freeShippingRemaining = computed(() => freeShippingThreshold.value == null || freeShippingThreshold.value <= 0
  ? null
  : Math.max(0, freeShippingThreshold.value - freeShippingProgressBase.value))
const freeShippingPercent = computed(() => !freeShippingThreshold.value || freeShippingThreshold.value <= 0
  ? 0
  : Math.min(100, Math.round((freeShippingProgressBase.value / freeShippingThreshold.value) * 100)))

function editQuantity(variantId: string, quantity: number) {
  if (pendingRemoveVariantId.value === variantId) pendingRemoveVariantId.value = null
  try { setCartQuantity(variantId, quantity) }
  catch (reason) { failure.value = reason }
}
function requestRemove(variantId: string) {
  pendingRemoveVariantId.value = variantId
}
function cancelRemove() {
  pendingRemoveVariantId.value = null
}
function confirmRemove(item: CartItem) {
  const index = cart.items.findIndex(line => line.variantId === item.variantId)
  const snapshot: CartItem = { ...item }
  try {
    removeFromCart(item.variantId)
    pendingRemoveVariantId.value = null
    lastRemoved.value = { item: snapshot, index: index >= 0 ? index : 0 }
  } catch (reason) {
    failure.value = reason
  }
}
function undoRemove() {
  const entry = lastRemoved.value
  if (!entry) return
  try {
    const result = restoreCartItem(entry.item, entry.index)
    if (result === 'restored') lastRemoved.value = null
  } catch (reason) {
    failure.value = reason
  }
}
function fieldValue(event: Event) { return (event.target as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement).value }
function hasFieldError(...fields: string[]) { return fields.some(field => !!fieldErrors.value[field]) }

function checkDeliveryArea(area: DeliveryArea) {
  const fields: Record<string, string> = {}
  if (!area.destinationProvinceCode) fields.provinceCode = 'REQUIRED'
  if (!area.destinationDistrictCode) fields.districtCode = 'REQUIRED'
  if (!area.destinationWardCode) fields.wardCode = 'REQUIRED'
  if (Object.keys(fields).length) throw new ApiError(400, 'INVALID_FULFILLMENT', 'Choose the delivery area.', undefined, undefined, fields)
}

async function estimateDelivery() {
  const context = quoteContext.value
  if (session.account || busy.value || !cart.items.length || context.fulfillment.type !== 'DELIVERY') return
  const { destinationProvinceCode, destinationDistrictCode, destinationWardCode } = context.fulfillment
  const area = { destinationProvinceCode, destinationDistrictCode, destinationWardCode }
  quoteLoading.value = true
  failure.value = undefined
  guestEstimate.value = undefined
  try {
    checkDeliveryArea(area)
    const result = await api.shippingEstimate(cart.items, area)
    if (!disposed && context === quoteContext.value) guestEstimate.value = result
  } catch (reason) {
    if (!disposed && context === quoteContext.value) failure.value = reason
  } finally { quoteLoading.value = false }
}

async function requestQuote(voucherSelection:VoucherSelection={type:'NONE'}) {
  if (busy.value || checkoutLocked.value || !cart.items.length) return
  if (!session.account) { saveGuestDeliveryArea(); await router.push({ path: '/login', query: { returnTo: '/cart' } }); return }
  quoteLoading.value = true; failure.value = undefined
  if (voucherSelection.type === 'NONE') quote.value = undefined
  const context = quoteContext.value
  const isCurrent = () => !disposed && context === quoteContext.value
  try {
    invalidateRejectedCheckout()
    if (context.fulfillment.type === 'DELIVERY') checkDeliveryArea(context.fulfillment)
    const savedDemand = savedCartDemand(session.account.accountId)
    const result = await api.cartQuote(cart.items, context.fulfillment, voucherSelection)
    if (!isCurrent()) return
    quotedSavedDemand = savedDemand
    quote.value = result; now.value = Date.now(); if(voucherSelection.type==='CODE')code.value=''
    if (!pickupLocationId.value || !result.pickupLocations.some(location => location.id === pickupLocationId.value)) {
      pickupLocationId.value = result.pickupLocations[0]?.id ?? ''
    }
    await nextTick(); reviewPanel.value?.focus()
  } catch (reason) { if (isCurrent()) failure.value = reason }
  finally { quoteLoading.value = false }
}

async function loadVouchers(){if(!session.account)return;const generation=session.generation,owner=session.account.accountId;voucherLoading.value=true;voucherListError.value='';try{const r=await api.savedVouchers();if(!disposed&&generation===session.generation&&owner===session.account?.accountId){savedVouchers.value=r.items;hasMoreVouchers.value=r.hasNext}}catch(e){if(!disposed&&generation===session.generation)voucherListError.value=voucherError(e)}finally{if(!disposed&&generation===session.generation)voucherLoading.value=false};if(typeof api.publicOffers==='function'){try{const pub=await api.publicOffers(0,10);if(!disposed&&generation===session.generation&&owner===session.account?.accountId)publicClaimableOffers.value=(pub.items??[]).filter(offer=>offer.acquisitionMode==='CLAIMABLE')}catch{if(!disposed&&generation===session.generation)publicClaimableOffers.value=[]}}}
const unsavedClaimableOffers = computed(() => {
  const savedFamilies = new Set(savedVouchers.value.map(item => item.offer.familyId))
  return publicClaimableOffers.value.filter(offer => !savedFamilies.has(offer.familyId))
})
function estimateOfferSaving(offer: PublicOffer, base: number): number {
  if (base <= 0) return 0
  if (offer.minimumSpendAmount != null && base < offer.minimumSpendAmount) return 0
  if (offer.effectType === 'ORDER_PERCENT' && offer.percentageValue != null) return Math.round((base * offer.percentageValue) / 100)
  if (offer.effectType === 'ORDER_FIXED' && offer.fixedAmount != null) return Math.min(base, offer.fixedAmount)
  return 0
}
const bestOfferFamilyId = computed(() => {
  const base = estimatedMerchandiseAmount.value
  const candidates: PublicOffer[] = [
    ...savedVouchers.value.filter(item => item.claimStatus === 'CLAIMED' && item.offerAvailability === 'AVAILABLE').map(item => item.offer),
    ...unsavedClaimableOffers.value,
  ]
  let bestId = ''
  let bestSaving = 0
  for (const offer of candidates) {
    const saving = estimateOfferSaving(offer, base)
    if (saving > bestSaving) { bestSaving = saving; bestId = offer.familyId }
  }
  return bestSaving > 0 ? bestId : ''
})
async function claimAndApply(familyId: string) {
  if (!session.account || claimingFamilyId.value || busy.value) return
  claimingFamilyId.value = familyId
  voucherListError.value = ''
  const generation = session.generation
  const owner = session.account.accountId
  try {
    await api.claimVoucher(familyId)
    await loadVouchers()
    if (disposed || generation !== session.generation || owner !== session.account?.accountId) return
    const claimed = savedVouchers.value.find(item => item.offer.familyId === familyId && item.claimStatus === 'CLAIMED' && item.offerAvailability === 'AVAILABLE')
    if (claimed) {
      selectedClaim.value = claimed.claimId
      await requestQuote({ type: 'CLAIM', claimId: claimed.claimId })
    }
  } catch (reason) {
    if (!disposed && generation === session.generation) voucherListError.value = voucherError(reason)
  } finally {
    if (claimingFamilyId.value === familyId) claimingFamilyId.value = ''
  }
}

watch(linkedFamily, async familyId => {
  const request = ++linkedVoucherRequest
  if (selectedClaim.value === linkedClaim.value) selectedClaim.value = ''
  linkedClaim.value = ''
  linkedVoucherError.value = ''
  const owner = session.account?.accountId
  const generation = session.generation
  if (!familyId || !owner) return
  const current = () => !disposed && request === linkedVoucherRequest
    && owner === session.account?.accountId && generation === session.generation
  try {
    const state = await api.voucherClaimState(familyId)
    if (!current()) return
    if (state.claim?.claimStatus !== 'CLAIMED' || state.offerAvailability !== 'AVAILABLE') {
      linkedVoucherError.value = t('This offer is unavailable. Choose another offer or continue without one.')
      return
    }
    linkedClaim.value = state.claim.claimId
    if (!selectedClaim.value) selectedClaim.value = linkedClaim.value
  } catch (reason) {
    if (current()) linkedVoucherError.value = voucherError(reason)
  }
}, { immediate: true })
function applyCode(){const value=code.value.trim().toUpperCase();if(value)requestQuote({type:'CODE',code:value})}
function applyClaim(){if(selectedClaim.value)requestQuote({type:'CLAIM',claimId:selectedClaim.value})}
function requestPrimaryQuote(){requestQuote(selectedClaim.value?{type:'CLAIM',claimId:selectedClaim.value}:{type:'NONE'})}
function removeOffer(){selectedClaim.value='';requestQuote({type:'NONE'})}
function voucherAvailabilityLabel(availability: SavedVoucher['offerAvailability']) {
  const labels: Record<SavedVoucher['offerAvailability'], string> = {
    AVAILABLE: 'Saved',
    RESERVED: 'Reserved for order',
    USED: 'Used',
    EXPIRED: 'Expired',
    REVOKED: 'Revoked',
    UNAVAILABLE: 'Not available',
  }
  return t(labels[availability] ?? availability)
}
async function refreshAfterStale(){await requestQuote({type:'NONE'});if(quote.value){staleFreshTotal.value=quote.value.totalAmount;staleNeedsReview.value=true}}

async function checkout() {
  if (busy.value || !session.account || checkoutRecovery.value.storageError) return
  if (!command.value && (!quote.value || expired.value || !cart.items.length || !fulfillment.value)) return
  const accountId = session.account.accountId
  const existingKey = command.value?.key
  const quoteId = quote.value?.id
  checkoutLoading.value = true; failure.value = undefined
  try {
    await withCheckoutLock(accountId, async () => {
      if (disposed || session.account?.accountId !== accountId) return
      const saved = readCheckout(accountId)
      if (saved?.key !== existingKey) {
        syncCheckoutStorage({ key: null })
        throw new ApiError(409, 'CHECKOUT_IN_ANOTHER_TAB', 'Checkout changed in another tab.')
      }
      if (!saved && (!quoteId || quote.value?.id !== quoteId || expired.value || !cart.items.length || !fulfillment.value)) return
      if (!saved) {
        const storedDemand = savedCartDemand(accountId)
        if (storedDemand == null || storedDemand !== quotedSavedDemand
            || storedDemand !== JSON.stringify(normalizeCartDemand(cart.items))) {
          quote.value = undefined
          throw new ApiError(409, 'CHECKOUT_IN_ANOTHER_TAB', 'Cart changed in another tab.')
        }
      }
      const submitted = saved ?? beginCheckout(accountId, quoteId!, cart.items, fulfillment.value!,
        payCash.value ? (fulfillmentType.value === 'DELIVERY' ? 'COD' : 'PAY_AT_PICKUP') : undefined)
      const result = await submitCheckout(submitted)
      if (!disposed && session.account?.accountId === accountId) {
        order.value = result; quote.value = undefined
      }
      if (readCheckout(accountId)?.key === submitted.key) {
        removePurchasedItems(submitted.items, accountId)
        clearCheckout(accountId)
      }
      clearSignedInDeliveryDraft(accountId)
      if (disposed || session.account?.accountId !== accountId) return
      await nextTick(); orderPanel.value?.focus()
    })
  } catch (reason) { if (!disposed) {if(reason instanceof ApiError&&reason.code==='VOUCHER_STALE'){stalePreviousTotal.value=quote.value?.totalAmount;quote.value=undefined;failure.value=undefined}else failure.value = reason} }
  finally { checkoutLoading.value = false }
}

async function startPayment() {
  if (!order.value || !canOpenVnPay(order.value) || paymentLoading.value) return
  paymentLoading.value = true; paymentError.value = ''
  try {
    const result = await recoverablePayment(order.value.id)
    if (!disposed) window.location.assign(paymentDestination(result))
  } catch (reason) { paymentError.value = errorCopy(reason); paymentLoading.value = false }
}

watch(quoteContext, () => {
  quote.value = undefined; guestEstimate.value = undefined; failure.value = undefined; stalePreviousTotal.value=undefined;staleFreshTotal.value=undefined;staleNeedsReview.value=false
  saveGuestDeliveryArea()
  saveSignedInDeliveryDraft()
})
watch(() => session.account?.accountId, (accountId, previousAccountId) => {
  if (accountId !== previousAccountId) {
    pendingRemoveVariantId.value = null
    lastRemoved.value = null
  }
  if (accountId && accountId !== previousAccountId) {
    loadVouchers()
    void restoreDeliveryDraft()
  }
})
watch([checkoutLocked, order], ([locked, createdOrder]) => {
  if (locked || createdOrder) {
    pendingRemoveVariantId.value = null
    lastRemoved.value = null
  }
})
watch([receiverName, receiverPhone, addressLine, deliveryNote, provinceCode, districtCode, wardCode, pickupLocationId], () => {
  failure.value = undefined
  try { invalidateRejectedCheckout() }
  catch (reason) { failure.value = reason }
})
watch(provinceCode, async value => {
  if (restoringDeliveryDraft) return
  const version = ++districtLoadVersion
  districtCode.value = ''; wardCode.value = ''; wardQuery.value = ''; districts.value = []; wards.value = []; districtsLoading.value = !!value; wardsLoading.value = false
  if (!value) return
  try { const result = await api.districts(value); if (!disposed && version === districtLoadVersion) selectDeliveryArea(result) }
  catch (reason) { if (!disposed && version === districtLoadVersion) failure.value = reason }
  finally { if (!disposed && version === districtLoadVersion) districtsLoading.value = false }
})
watch(fulfillmentType, () => { payCash.value = false })
watch(fulfillmentType, async value => { if (value === 'DELIVERY' && !restoringDeliveryDraft && !provinces.value.length) await loadProvinces() })
watch(districtCode, async value => {
  if (restoringDeliveryDraft) return
  const version = ++wardLoadVersion
  wardCode.value = ''; wardQuery.value = ''; wards.value = []; wardsLoading.value = !!value
  if (!value || !provinceCode.value) return
  try { const result = await api.wards(provinceCode.value, value); if (!disposed && version === wardLoadVersion) wards.value = result }
  catch (reason) { if (!disposed && version === wardLoadVersion) failure.value = reason }
  finally { if (!disposed && version === wardLoadVersion) wardsLoading.value = false }
})
onMounted(() => {
  timer = window.setInterval(() => { now.value = Date.now() }, 1000)
  loadVouchers()
  void restoreDeliveryDraft()
  if (typeof api.shippingBenefits === 'function') {
    void api.shippingBenefits().then(res => { if (!disposed) shippingBenefit.value = res }).catch(() => undefined)
  }
})
onBeforeUnmount(() => {
  if (router.currentRoute.value.path.startsWith('/promotions') || router.currentRoute.value.path === '/account/vouchers') {
    saveSignedInDeliveryDraft()
  }
  disposed = true; ++districtLoadVersion; ++wardLoadVersion; code.value='';savedVouchers.value=[]; if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="cart-page">
    <div class="page-topline"><RouterLink class="back-link" to="/"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M19 12H5m6 6-6-6 6-6" /></svg>{{ t('Continue shopping') }}</RouterLink></div>
    <div v-if="lastRemoved && !order && !checkoutLocked" class="cart-undo-bar" role="status" aria-live="polite">
      <span>{{ t('Removed {name} · Size {size} ({quantity}).', { name: lastRemoved.item.productName, size: lastRemoved.item.size, quantity: lastRemoved.item.quantity }) }}</span>
      <div class="cart-undo-actions">
        <button class="cart-undo-button" type="button" :disabled="busy" @click="undoRemove">{{ t('Undo') }}</button>
        <button class="text-button" type="button" @click="lastRemoved = null">{{ t('Dismiss') }}</button>
      </div>
    </div>

    <section v-if="checkoutRecovery.storageError" class="inline-state" role="alert">
      <h1>{{ t('Checkout recovery unavailable') }}</h1><p>{{ t('Browser storage is unavailable. Enable it before checkout so a retry cannot create another order.') }}</p><RouterLink class="text-button" to="/orders">{{ t('My Orders') }}</RouterLink>
    </section>
    <section v-else-if="!cart.items.length && !order && !command" class="cart-empty centered-state">
      <p class="state-code">0</p><h1>{{ t('Your cart is empty.') }}</h1><p>{{ t('Choose a shoe and size to start your order.') }}</p><RouterLink class="primary-button" to="/">{{ t('Shop shoes') }}</RouterLink>
    </section>

    <section v-if="!order && (cart.items.length || command)" class="cart-layout" aria-labelledby="cart-title">
      <div class="cart-main">
        <h1 id="cart-title">{{ t('Review your cart.') }}</h1>
        <p class="cart-lede">{{ t('Several shoes. One order and one payment. Review prices and availability before placing your order.') }}</p>
        <p v-if="cart.storageError" class="form-error" role="alert">{{ t('Browser storage is unavailable. Your cart may not survive a refresh.') }}</p>
        <div v-if="command" class="terminal-guidance" role="status">
          <p>{{ t(unresolved ? 'Your last checkout may already have created an order. Retry the same request to recover it before changing your cart.' : 'The server rejected checkout. Retry the same request, or edit the cart and request a new quote.') }}</p>
          <p>{{ t('Payment method') }} · {{ t(command.paymentMethod === 'COD' ? 'Cash on delivery' : command.paymentMethod === 'PAY_AT_PICKUP' ? 'Pay at pickup' : 'Pay with VNPAY') }}</p>
          <p>{{ t('The saved request contains {lines} selections and {units} pairs.', { lines: command.items.length, units: command.items.reduce((sum, item) => sum + item.quantity, 0) }) }}</p>
          <RouterLink class="text-button" to="/orders">{{ t('My Orders') }}</RouterLink>
        </div>
        <article v-for="item in cart.items" :key="item.variantId" class="cart-line" :aria-labelledby="'cart-line-' + item.variantId">
          <div class="cart-line-image"><img :src="item.image ? productListingImage(item.image) : PRODUCT_IMAGE_PLACEHOLDER" :alt="productAlt(item.productName)" width="480" height="360" loading="lazy" @error="handleProductImageError" /></div>
          <div class="cart-line-copy">
            <h2 :id="'cart-line-' + item.variantId"><RouterLink :to="{ path: '/products/' + item.productId, query: { variant: item.variantId } }">{{ item.productName }}</RouterLink></h2>
            <p>{{ t('Size') }} {{ item.size }} · {{ t(item.color) }}</p>
            <p class="field-help">{{ t('Reference price') }}: {{ formatVnd(previewUnitAmount(item)) }}<template v-if="previewUnitAmount(item) < item.amount"> <s class="price-original">{{ formatVnd(item.amount) }}</s></template></p>
            <p v-for="changed in changes.filter(line => line.variantId === item.variantId)" :key="changed.variantId" class="cart-change" role="status">{{ t('{name} · Size {size} is now {amount}. Review the updated total before continuing.', { name: item.productName, size: item.size, amount: formatVnd(changed.unitPriceAmount) }) }}</p>
            <div v-if="affectedVariant === item.variantId && error" :id="'cart-error-' + item.variantId" class="cart-change" role="alert">
              <p>{{ error }}</p>
              <RouterLink v-if="!checkoutLocked" class="cart-line-recovery" :to="{ path: '/products/' + item.productId, query: { variant: item.variantId } }">{{ t('Choose your size') }} · {{ item.productName }}</RouterLink>
            </div>
          </div>
          <div class="cart-line-controls">
            <strong class="cart-line-subtotal" :aria-label="t('Line subtotal')">{{ formatVnd(previewUnitAmount(item) * item.quantity) }}</strong>
            <label :for="'cart-quantity-' + item.variantId">{{ t('Quantity') }}<span class="sr-only"> · {{ item.productName }} · {{ t('Size') }} {{ item.size }}</span></label>
            <div class="quantity-stepper" role="group" :aria-label="t('Quantity') + ' · ' + item.productName + ' · ' + t('Size') + ' ' + item.size" :aria-describedby="'cart-limit-' + item.variantId">
              <button type="button" :disabled="busy || checkoutLocked || item.quantity <= 1" :aria-label="t('Decrease quantity') + ' · ' + item.productName + ' · ' + t('Size') + ' ' + item.size" @click="editQuantity(item.variantId, item.quantity - 1)">−</button>
              <output :id="'cart-quantity-' + item.variantId" aria-live="polite">{{ item.quantity }}</output>
              <button type="button" :disabled="busy || checkoutLocked || item.quantity >= MAX_CART_QUANTITY" :aria-label="t('Increase quantity') + ' · ' + item.productName + ' · ' + t('Size') + ' ' + item.size" @click="editQuantity(item.variantId, item.quantity + 1)">+</button>
            </div>
            <small :id="'cart-limit-' + item.variantId">{{ t('Purchase limit: {max} pairs per size/color. Stock is checked at checkout.', { max: MAX_CART_QUANTITY }) }}</small>
            <div v-if="pendingRemoveVariantId === item.variantId" class="cart-remove-confirm" role="group" :aria-label="t('Confirm removing {name}', { name: item.productName })" @keydown.esc="cancelRemove">
              <span>{{ t('Remove this item?') }}</span>
              <div class="cart-remove-confirm-actions">
                <button class="cart-remove-confirm-button" type="button" :disabled="busy || checkoutLocked" @click="confirmRemove(item)">{{ t('Confirm remove') }}</button>
                <button class="text-button" type="button" :disabled="busy" @click="cancelRemove">{{ t('Cancel') }}</button>
              </div>
            </div>
            <button v-else class="text-button cart-remove-button" type="button" :disabled="busy || checkoutLocked" :aria-label="t('Remove {name}, size {size}', { name: item.productName, size: item.size })" @click="requestRemove(item.variantId)">{{ t('Remove') }}</button>
          </div>
        </article>
        <button v-if="!session.account" class="text-button" type="button" :aria-expanded="fulfillmentType === 'DELIVERY'" aria-controls="cart-fulfillment" @click="fulfillmentType = fulfillmentType === 'DELIVERY' ? 'PICKUP' : 'DELIVERY'">{{ t('Estimate delivery before signing in') }}</button>
        <fieldset id="cart-fulfillment" class="fulfillment-choice" :hidden="!session.account && fulfillmentType !== 'DELIVERY'">
          <legend>{{ t(session.account ? 'How should we fulfill this order?' : 'Delivery area') }}</legend>
          <div v-if="session.account" class="fulfillment-options">
            <label><input type="radio" value="PICKUP" :checked="fulfillmentType==='PICKUP'" @change="fulfillmentType='PICKUP'" /> <span><strong>{{ t('Pick up in store') }}</strong><span class="free-pickup-badge">{{ t('Free · 0 ₫') }}</span><small>{{ t('Pick up at a store counter with no delivery fee.') }}</small></span></label>
            <label><input type="radio" value="DELIVERY" :checked="fulfillmentType==='DELIVERY'" @change="fulfillmentType='DELIVERY'" /> <span><strong>{{ t('Deliver to an address') }}</strong><small>{{ t('Choose your area to check the delivery fee before entering recipient details.') }}</small></span></label>
          </div>
          <div v-if="fulfillmentType==='DELIVERY'" class="delivery-fields">
            <p v-if="provincesError" class="form-error" role="alert">{{ messageLabel(provincesError) }} <button class="text-button" type="button" @click="loadProvinces">{{ t('Try again') }}</button></p>
            <button v-if="showDistrict && districts.some(area => area.code === provinceDistrictCode(provinceCode))"
                    type="button" class="text-button" @click="selectDeliveryArea(districts)">
              {{ t('Choose a ward using the new address format') }}
            </button>
            <div :class="showDistrict ? 'delivery-row-3' : 'delivery-row-2'">
              <label class="field-stack" for="delivery-province">{{ t('Province / city') }}<select id="delivery-province" :value="provinceCode" :aria-invalid="hasFieldError('provinceCode','destinationProvinceCode') || undefined" :aria-describedby="hasFieldError('provinceCode','destinationProvinceCode') ? 'delivery-province-error' : undefined" required @change="provinceCode=fieldValue($event)"><option value="" disabled>{{ t('Choose province / city') }}</option><option v-for="item in provinces" :key="item.code" :value="item.code">{{ item.label }}</option></select><small v-if="hasFieldError('provinceCode','destinationProvinceCode')" id="delivery-province-error" class="form-error">{{ t('Choose a valid province / city.') }}</small></label>
              <label v-if="showDistrict" class="field-stack" for="delivery-district">{{ t('District') }}<select id="delivery-district" :value="districtCode" :disabled="!provinceCode || districtsLoading" :aria-busy="districtsLoading" :aria-invalid="hasFieldError('districtCode','destinationDistrictCode') || undefined" :aria-describedby="hasFieldError('districtCode','destinationDistrictCode') ? 'delivery-district-error' : undefined" required @change="districtCode=fieldValue($event)"><option value="" disabled>{{ t('Choose district') }}</option><option v-for="item in legacyDistricts" :key="item.code" :value="item.code">{{ item.label }}</option></select><small v-if="hasFieldError('districtCode','destinationDistrictCode')" id="delivery-district-error" class="form-error">{{ t('Choose a valid district.') }}</small></label>
              <label class="field-stack" for="delivery-ward">{{ t('Ward') }}<input v-if="wards.length > 15" type="search" class="ward-filter-input" :value="wardQuery" :placeholder="t('Filter ward by name…')" :aria-label="t('Filter ward by name…')" autocomplete="off" @input="wardQuery = fieldValue($event)" /><select id="delivery-ward" :value="wardCode" :disabled="!districtCode || wardsLoading" :aria-busy="districtsLoading || wardsLoading" :aria-invalid="hasFieldError('wardCode','destinationWardCode') || undefined" :aria-describedby="hasFieldError('wardCode','destinationWardCode') ? 'delivery-ward-error' : undefined" required @change="wardCode=fieldValue($event)"><option value="" disabled>{{ t('Choose ward') }}</option><option v-for="item in filteredWards" :key="item.code" :value="item.code">{{ item.label }}</option></select><small v-if="hasFieldError('wardCode','destinationWardCode')" id="delivery-ward-error" class="form-error">{{ t('Choose a valid ward.') }}</small></label>
            </div>
            <div v-if="session.account" class="delivery-row-2">
              <label class="field-stack" for="receiver-name">{{ t('Receiver name') }}<input id="receiver-name" :value="receiverName" :aria-invalid="hasFieldError('receiverName') || undefined" :aria-describedby="hasFieldError('receiverName') ? 'receiver-name-error' : undefined" autocomplete="name" maxlength="120" required @input="receiverName = fieldValue($event)" /><small v-if="hasFieldError('receiverName')" id="receiver-name-error" class="form-error">{{ t('Enter the receiver name.') }}</small></label>
              <label class="field-stack" for="receiver-phone">{{ t('Receiver phone') }}<input id="receiver-phone" :value="receiverPhone" :aria-invalid="hasFieldError('receiverPhone') || undefined" :aria-describedby="hasFieldError('receiverPhone') ? 'receiver-phone-error' : undefined" type="tel" autocomplete="tel" maxlength="32" required @input="receiverPhone = fieldValue($event)" /><small v-if="hasFieldError('receiverPhone')" id="receiver-phone-error" class="form-error">{{ t('Enter a valid receiver phone.') }}</small></label>
            </div>
            <div v-if="session.account" class="delivery-row-2">
              <label class="field-stack" for="delivery-address-line">{{ t('Street and house address') }}<input id="delivery-address-line" :value="addressLine" :aria-invalid="hasFieldError('addressLine') ? 'true' : undefined" :aria-describedby="hasFieldError('addressLine') ? 'delivery-address-error' : undefined" autocomplete="street-address" maxlength="500" required @input="addressLine = fieldValue($event)" /><small v-if="hasFieldError('addressLine')" id="delivery-address-error" class="form-error">{{ t('Enter a valid street and house address.') }}</small></label>
              <label class="field-stack" for="delivery-note">{{ t('Delivery note (optional)') }}<input id="delivery-note" :value="deliveryNote" :aria-invalid="hasFieldError('note') || undefined" :aria-describedby="hasFieldError('note') ? 'delivery-note-error' : undefined" maxlength="500" @input="deliveryNote = fieldValue($event)" /><small v-if="hasFieldError('note')" id="delivery-note-error" class="form-error">{{ t('Enter a shorter delivery note.') }}</small></label>
            </div>
            <button v-if="!session.account" class="secondary-button" type="button" :disabled="busy || districtsLoading || wardsLoading" @click="estimateDelivery">{{ t(busy ? 'Checking delivery…' : 'Calculate estimate') }}</button>
            <div v-if="guestEstimate && !session.account" class="guest-shipping-estimate" role="status">
              <p v-if="guestEstimate.deliveryDays">{{ t('Estimated delivery in {min}–{max} days', guestEstimate.deliveryDays) }}</p>
              <dl><div><dt>{{ t('Merchandise subtotal (before offers)') }}</dt><dd>{{ formatVnd(guestEstimate.merchandiseAmount) }}</dd></div><div><dt>{{ t('Estimated delivery fee') }}</dt><dd>{{ formatVnd(guestEstimate.shippingFeeAmount) }}</dd></div><div><dt>{{ t('Estimated total before offers') }}</dt><dd><strong>{{ formatVnd(guestEstimate.estimatedTotalAmount) }}</strong></dd></div></dl>
              <p>{{ t('Sign in to confirm availability, eligible offers, and the final total.') }}</p>
            </div>
          </div>
        </fieldset>
      </div>

      <aside class="cart-summary" aria-labelledby="summary-title">
        <h2 id="summary-title">{{ t(session.account ? 'Checkout' : 'Cart summary') }}</h2>
        <dl><div><dt>{{ t('Selections') }}</dt><dd>{{ cart.items.length }}</dd></div><div><dt>{{ t('Pairs') }}</dt><dd>{{ cartCount }}</dd></div><div><dt>{{ t('Estimated merchandise subtotal') }}</dt><dd>{{ formatVnd(estimatedMerchandiseAmount) }}</dd></div></dl>
        <p v-if="!session.account && guestEstimate && estimatedMerchandiseAmount < guestEstimate.merchandiseAmount" class="field-help">{{ t('Includes active product discounts; the delivery estimate uses base prices before offers.') }}</p>
        <div v-if="freeShippingRemaining !== null && (!session.account || fulfillmentType === 'DELIVERY')" class="freeship-meter" :class="{ 'is-unlocked': freeShippingRemaining === 0 }" role="status">
          <p>{{ freeShippingRemaining === 0 ? t(!session.account && guestEstimate ? 'Eligible for free delivery after sign-in — estimate above is before offers.' : 'Eligible for free delivery!') : t('Add {amount} more for free delivery', { amount: formatVnd(freeShippingRemaining) }) }}</p>
          <div class="freeship-track" aria-hidden="true"><span class="freeship-fill" :style="{ transform: `scaleX(${freeShippingPercent / 100})` }"></span></div>
        </div>
        <p class="field-help">{{ t(session.account ? 'Cart count means total units. Prices shown when added are not a quote. The server confirms every line and the full total.' : 'Reference estimate from prices shown when items were added. Sign in to confirm availability, eligible offers, and the final total.') }}</p>
        <template v-if="!session.account">
          <button class="primary-button cart-primary-action" type="button" :disabled="busy || checkoutLocked || !cart.items.length" @click="requestQuote()">{{ t('Sign in to see your current total') }}</button>
          <div class="cart-guest-continuation" role="note">
            <strong>{{ t('Your cart will be kept when you sign in.') }}</strong>
            <p>{{ t('After sign-in, choose pickup or delivery and apply eligible offers or a voucher code.') }}</p>
          </div>
        </template>
        <p v-if="error" class="form-error" role="alert">{{ error }}</p>
        <section v-if="session.account" class="voucher-box" aria-labelledby="voucher-title">
          <h3 id="voucher-title">{{t('Voucher / Offer')}}</h3>
          <div v-if="selectedVoucher" class="voucher-applied" role="status">
            <div><strong>{{t('Applied')}} · {{selectedVoucher.name}}</strong><small v-if="selectedVoucher.maskedCode">{{t('Code')}} {{selectedVoucher.maskedCode}}</small></div>
            <b>−{{formatVnd(selectedVoucher.amount)}}</b>
            <button class="text-button" type="button" :disabled="busy" @click="removeOffer">{{t('Remove offer')}}</button>
          </div>
          <template v-else>
            <div class="saved-voucher-picker">
              <label for="saved-voucher">{{ t('Choose a saved offer') }}</label>
              <select id="saved-voucher" :value="selectedClaim" :disabled="busy || voucherLoading" @change="selectedClaim = fieldValue($event)">
                <option value="">{{ t(voucherLoading ? 'Loading saved offers…' : 'Select one offer') }}</option>
                <option v-if="linkedClaim && !savedVouchers.some(item => item.claimId === linkedClaim)" :value="linkedClaim">{{ t('Offer selected from My Vouchers') }}</option>
                <option v-for="item in savedVouchers" :key="item.claimId" :value="item.claimId"
                  :disabled="item.claimStatus !== 'CLAIMED' || item.offerAvailability !== 'AVAILABLE'">
                  {{ item.offer.name }} · {{ offerBenefit(item.offer) }}<template v-if="item.offer.minimumSpendAmount"> · {{ t('Min. {amount}', { amount: formatVnd(item.offer.minimumSpendAmount) }) }}</template> · {{ voucherAvailabilityLabel(item.offerAvailability) }}
                </option>
              </select>
              <button class="secondary-button" type="button" :disabled="busy || !selectedClaim" @click="applyClaim">{{ t('Apply saved offer') }}</button>
              <p v-if="linkedVoucherError || voucherListError" class="form-error" role="alert">{{ messageLabel(linkedVoucherError || voucherListError) }}</p>
              <RouterLink v-if="!voucherLoading && (hasMoreVouchers || !savedVouchers.length)" class="text-button" to="/account/vouchers" @click="saveSignedInDeliveryDraft">{{ t('My Vouchers') }}</RouterLink>
            </div>
            <div v-if="unsavedClaimableOffers.length" class="cart-discover-offers">
              <p class="cart-discover-offers-title">{{ t('Available offers to save & apply') }}</p>
              <ul>
                <li v-for="offer in unsavedClaimableOffers" :key="offer.familyId">
                  <div>
                    <strong>{{ offer.name }} <span v-if="bestOfferFamilyId === offer.familyId" class="offer-best-badge">{{ t('Best for this cart') }}</span></strong>
                    <small>{{ offerBenefit(offer) }}<template v-if="offer.minimumSpendAmount"> · {{ t('Min. {amount}', { amount: formatVnd(offer.minimumSpendAmount) }) }}</template></small>
                  </div>
                  <button type="button" class="secondary-button" :disabled="busy || !!claimingFamilyId" @click="claimAndApply(offer.familyId)">{{ t(claimingFamilyId === offer.familyId ? 'Saving…' : 'Save & apply') }}</button>
                </li>
              </ul>
            </div>
            <details class="voucher-code-disclosure"><summary>{{t('Have a code?')}}</summary><form class="voucher-code-form" @submit.prevent="applyCode"><label for="voucher-code">{{t('Enter code')}}</label><div><input id="voucher-code" :value="code" autocomplete="off" maxlength="32" :disabled="busy" @input="code=fieldValue($event)"/><button class="text-button" type="submit" :disabled="busy||!code.trim()">{{t(quoteLoading?'Applying…':'Apply code')}}</button></div></form></details>
            <RouterLink class="text-button" to="/promotions" @click="saveSignedInDeliveryDraft">{{ t('Browse available offers') }}</RouterLink>
          </template>
        </section>
        <section v-if="stalePreviousTotal!=null" class="voucher-stale" role="status" aria-live="polite"><h3>{{t('Your selected offer changed.')}}</h3><p>{{t('Checkout stopped before placing the order. Review a fresh total and submit again deliberately.') }}</p><dl><div><dt>{{t('Previously reviewed total')}}</dt><dd>{{formatVnd(stalePreviousTotal)}}</dd></div><div v-if="staleFreshTotal!=null"><dt>{{t('Fresh total without that offer')}}</dt><dd>{{formatVnd(staleFreshTotal)}}</dd></div></dl><button v-if="staleFreshTotal==null" class="primary-button" type="button" :disabled="busy" @click="refreshAfterStale">{{t('Get fresh total')}}</button><button v-else-if="staleNeedsReview" class="primary-button" type="button" @click="staleNeedsReview=false;stalePreviousTotal=undefined;staleFreshTotal=undefined">{{t('I reviewed the new total')}}</button></section>
        <p v-if="quote" class="cart-compact-total"><span>{{ t('Order total') }}</span><strong>{{ formatVnd(quote.totalAmount) }}</strong></p>
        <p v-if="quote?.deliveryDays && !expired" class="field-help">{{ t('Estimated delivery in {min}–{max} days', quote.deliveryDays) }}</p>
        <div v-if="quote" ref="reviewPanel" class="cart-quote" tabindex="-1" aria-labelledby="quote-heading">
          <h3 id="quote-heading">{{ t(expired ? 'Quote expired' : 'Review confirmed prices') }}</h3>
          <ul class="cart-quote-lines"><li v-for="line in quote.items" :key="line.variantId"><span>{{ line.productName }} · {{ t('Size') }} {{ line.size }} · {{ t(line.color) }}</span><small>{{ t('Unit price') }} {{ formatVnd(line.unitPriceAmount) }} · {{ t('Quantity') }} {{ line.quantity }}</small><b>{{ t('Subtotal') }} {{ formatVnd(line.totalAmount) }}</b></li></ul>
          <dl class="money-breakdown"><div><dt>{{ t('Merchandise subtotal') }}</dt><dd>{{ formatVnd(quote.merchandiseAmount) }}</dd></div><div v-for="(saving, index) in quote.adjustments" :key="`${saving.layer}-${saving.name}-${saving.amount}-${index}`"><dt>− {{ saving.acquisitionMode&&saving.acquisitionMode!=='AUTOMATIC'?t('Voucher'):saving.layer==='SHIPPING'?t('Free shipping'):t('Automatic offer') }} · {{saving.name}}</dt><dd>−{{formatVnd(saving.amount)}}</dd></div><div><dt>+ {{ t('Delivery fee') }}</dt><dd>{{ formatVnd(quote.shippingFeeAmount) }}</dd></div><div><dt>= {{ t('Order total') }}</dt><dd><strong>{{ formatVnd(quote.totalAmount) }}</strong></dd></div></dl>
          <small>{{ t('Valid until') }} {{ formatExpiry(quote.expiresAt) }}</small>
          <p>{{ t(expired ? 'Request a fresh quote before continuing.' : 'These prices are held until the quote expires. Stock is confirmed when you create the order.') }}</p>
          <div class="fulfillment-details">
            <label v-if="fulfillmentType === 'PICKUP'" class="field-stack" for="pickup-location">{{ t('Pickup location') }}
              <select id="pickup-location" :value="pickupLocationId" required @change="pickupLocationId = fieldValue($event)">
                <option v-for="location in quote.pickupLocations" :key="location.id" :value="location.id">{{ t(location.name) }} · {{ location.code }}</option>
              </select>
            </label>
            <label v-if="!expired && !command" class="field-stack" for="payment-method">{{ t('Payment method') }}
              <select id="payment-method" :disabled="busy" :value="payCash ? 'cash' : 'prepaid'" @change="payCash = fieldValue($event) === 'cash'">
                <option value="prepaid">{{ t('Pay with VNPAY') }}</option>
                <option value="cash">{{ t(fulfillmentType === 'DELIVERY' ? 'Cash on delivery' : 'Pay at pickup') }}</option>
              </select>
            </label>
            <DemoPickupDetails v-if="fulfillmentType === 'PICKUP'" :location-id="pickupLocationId" />
          </div>
        </div>
        <button v-if="command" class="checkout-button cart-primary-action" type="button" :disabled="busy || !!checkoutRecovery.storageError" @click="checkout">{{ t(checkoutLoading ? 'Recovering order…' : 'Retry saved checkout') }}</button>
        <button v-if="session.account && !unresolved && (!quote || expired || command?.rejected)" class="primary-button cart-primary-action" type="button" :disabled="busy || checkoutLocked || !cart.items.length" @click="requestPrimaryQuote()">{{ t(quoteLoading ? 'Checking price…' : 'Check price & availability') }}</button>
        <button v-if="quote && !expired && !command" class="checkout-button cart-primary-action" type="button" :disabled="busy || checkoutLocked || !fulfillment || staleNeedsReview" @click="checkout">{{ t(checkoutLoading ? 'Creating order…' : 'Confirm total & create order') }}</button>
        <p v-if="quote && !expired && !command" class="checkout-next-note"><a v-if="fulfillmentType === 'DELIVERY' && !fulfillment" href="#receiver-name">{{ t('Complete recipient details to place your order.') }}</a><template v-else-if="payCash">{{ t(fulfillmentType === 'DELIVERY' ? 'Pay cash on delivery for orders up to 5,000,000 VND.' : 'Pay cash at the counter within 24 hours of placing the order.') }}</template><template v-else>{{ t('Order reserves stock immediately. Complete payment via VNPAY on the next step.') }}</template></p>
      </aside>
    </section>

    <section v-if="order" ref="orderPanel" class="order-confirmation cart-order-confirmation" tabindex="-1" aria-labelledby="order-confirmation-title">
      <h1 id="order-confirmation-title">{{ t(pendingCashLabel(order) || (canOpenVnPay(order) ? 'Your order is ready for payment.' : 'Your order was recovered.')) }}</h1>
      <p v-if="pendingCashLabel(order)">{{ t(order.paymentMethod === 'COD' ? 'Pay the delivery person when you receive your order.' : 'Wait for the store to confirm your order is ready. Pay at the counter when collecting it.') }}</p>
      <p v-else-if="canOpenVnPay(order)">{{ t(order.fulfillmentType === 'DELIVERY' ? 'Keep this page or open My Orders. Delivery preparation starts after verified payment.' : 'Keep this page or open My Orders. The store will prepare your pickup after verified payment.') }}</p>
      <CommerceItems :items="order.items" />
      <dl><div><dt>{{ t('Order reference') }}</dt><dd>{{ order.orderReference }}</dd></div><div><dt>{{ t('Total units') }}</dt><dd>{{ order.quantity }}</dd></div></dl>
      <DemoPickupDetails v-if="order.fulfillmentType === 'PICKUP'" :location-id="order.locationId" />
      <OrderPriceBreakdown :order="order" />
      <p v-if="order.status === 'PENDING_PAYMENT' && order.paymentMethod !== 'COD' && order.reservationExpiresAt">{{ t('Your items are held until {time}.', { time: order.paymentMethod === 'PAY_AT_PICKUP' ? formatDateTime(order.reservationExpiresAt) : formatExpiry(order.reservationExpiresAt) }) }}</p>
      <div class="product-actions"><button v-if="canOpenVnPay(order)" class="primary-button" type="button" :disabled="paymentLoading" @click="startPayment">{{ t(paymentLoading ? 'Opening VNPAY…' : 'Pay with VNPAY') }}</button><RouterLink class="text-button" :to="'/orders/' + order.id">{{ t('Track order') }}</RouterLink><RouterLink class="text-button" to="/orders">{{ t('My Orders') }}</RouterLink></div>
      <p v-if="paymentError" class="form-error" role="alert">{{ messageLabel(paymentError) }}</p>
    </section>
  </div>
</template>
