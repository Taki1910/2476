import { ApiError, type ActivePromotion, type Order, type PickupTask, type ProductSummary } from './api'
import { locale, t } from './i18n'
import { CheckoutStorageError } from './checkout'
import { ReturnCommandStorageError } from './return-command'

export function canOpenVnPay(order: Order) {
  return order.status === 'PENDING_PAYMENT' && (order.paymentMethod === undefined || order.paymentMethod === 'VNPAY')
}

export const isCash = (order: Pick<Order, 'paymentMethod'>) =>
  order.paymentMethod === 'COD' || order.paymentMethod === 'PAY_AT_PICKUP'

export function pendingCashLabel(order: Order) {
  if (order.status !== 'PENDING_PAYMENT') return ''
  if (order.paymentMethod === 'COD') return 'Cash on delivery'
  if (order.paymentMethod === 'PAY_AT_PICKUP') return 'Pay at pickup'
  return ''
}
import { voucherError } from './voucher'
import type { CartItem } from './cart'

export function formatPromotionBadge(promo: ActivePromotion): string {
  if (promo.effectType === 'ITEM_PERCENT' && promo.percentageValue != null) {
    return `-${Math.round(promo.percentageValue)}%`
  }
  if (promo.effectType === 'ITEM_FIXED' && promo.fixedAmount != null) {
    return `-${formatVnd(promo.fixedAmount)}`
  }
  return promo.name
}

export function previewDiscountedAmount(amount: number, promo?: ActivePromotion | null): number {
  if (!promo || amount <= 0) return amount
  if (promo.effectType === 'ITEM_PERCENT' && promo.percentageValue != null) {
    return Math.max(0, amount - Math.round((amount * promo.percentageValue) / 100))
  }
  if (promo.effectType === 'ITEM_FIXED' && promo.fixedAmount != null) {
    return Math.max(0, amount - promo.fixedAmount)
  }
  return amount
}

export function formatSizeAvailability(product: Pick<ProductSummary, 'availableSizes' | 'availableVariantCount'>): string {
  const sizes = product.availableSizes
  if (sizes?.length) {
    const sorted = [...sizes].sort((a, b) => a.localeCompare(b, undefined, { numeric: true }))
    return sorted.length === 1 ? `EU ${sorted[0]}` : `EU ${sorted[0]}–${sorted[sorted.length - 1]}`
  }
  return `${product.availableVariantCount} ${t('available sizes')}`
}

const EVERYDAY_DISPLAY_CATEGORIES = new Set(['canvas', 'lifestyle', 'smart casual'])

export function displayCategory(category?: string | null): string {
  const trimmed = category?.trim()
  if (!trimmed) return ''
  return EVERYDAY_DISPLAY_CATEGORIES.has(trimmed.toLowerCase()) ? 'Everyday' : trimmed
}

export const formatVnd = (amount: number | string) =>
  `${new Intl.NumberFormat(locale.value, { maximumFractionDigits: 0 }).format(typeof amount === 'string' ? BigInt(amount) : amount)}\u00a0₫`

export const formatExpiry = (value: string) => new Intl.DateTimeFormat(locale.value, {
  timeZone: 'Asia/Ho_Chi_Minh',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
}).format(new Date(value))

export const formatDateTime = (value: string) => `${new Intl.DateTimeFormat(locale.value, {
  timeZone: 'Asia/Ho_Chi_Minh',
  day: '2-digit', month: '2-digit', year: 'numeric',
}).format(new Date(value))}, ${formatExpiry(value)}`

export const isExpired = (expiresAt: string, now = Date.now()) => new Date(expiresAt).getTime() <= now

// A cancelled order needs no preparation even if no fulfillment was ever created.
export const pickupDisplayState = (task: Pick<PickupTask, 'orderStatus' | 'fulfillmentStatus'>) =>
  task.orderStatus === 'CANCELLED' ? 'CANCELLED' : task.fulfillmentStatus

export const errorCopy = (error: unknown) => {
  if (error instanceof CheckoutStorageError) return t('Browser storage is unavailable. Enable it before checkout so a retry cannot create another order.')
  if (error instanceof ReturnCommandStorageError) return t('Browser storage is unavailable. Enable it so the return action can be retried safely.')
  const apiError = error as ApiError
  if (error instanceof ApiError && apiError.code === 'CONCURRENCY_RETRY_REQUIRED') return t('This request conflicted with another operation. Try the same action again.')
  if (!(error instanceof ApiError) || apiError.status >= 500) return t('The service is temporarily unavailable. Please retry.')
  if (apiError.status === 401) return t('Your session has ended. Sign in again to continue.')
  if (apiError.status === 403) return t('This account is not authorized for this action or location.')
  if (apiError.code === 'AUTH_RATE_LIMITED') return apiError.retryAfterSeconds
    ? t('Too many sign-in attempts. Try again in {seconds} seconds.', { seconds: apiError.retryAfterSeconds })
    : t('Too many sign-in attempts. Please try again later.')
  if (apiError.code === 'REGISTRATION_RATE_LIMITED') return apiError.retryAfterSeconds
    ? t('Too many registration attempts. Try again in {seconds} seconds.', { seconds: apiError.retryAfterSeconds })
    : t('Too many registration attempts. Please try again later.')
  if (apiError.code === 'FIT_IMAGE_TOO_LARGE') return t('The image must be 5 MB or smaller.')
  if (apiError.code === 'FIT_IMAGE_FORMAT_UNSUPPORTED') return t('Only PNG or JPEG images up to 5 MB are accepted.')
  if (['FIT_IMAGE_INVALID', 'FIT_IMAGE_DIMENSIONS_INVALID'].includes(apiError.code)) return t('The image could not be used.')
  if (apiError.code === 'FIT_ANALYSIS_BUSY') return t('Fit analysis is busy. Please try again shortly.')
  if (apiError.code === 'VARIANT_UNAVAILABLE') return t('That variant is no longer available. Choose another size and try again.')
  if (apiError.code === 'IDENTITY_ALREADY_EXISTS') return t('An account with this login already exists.')
  if (apiError.code === 'RETURN_WINDOW_EXPIRED') return t('The request deadline for this order has passed.')
  if (apiError.code === 'RETURN_QUANTITY_EXCEEDED') return t('The requested quantity exceeds the remaining eligible quantity.')
  if (apiError.code === 'EXCHANGE_VARIANT_INELIGIBLE') return t('This replacement is no longer eligible. Choose another size.')
  if (apiError.code === 'RETURN_EXPIRED') return t('The replacement hold has expired.')
  if (apiError.code === 'INVALID_REFUND_RECONCILIATION_EVIDENCE') return t('A signed, definitive VNPAY refund response is required.')
  if (apiError.code === 'REVERSAL_RESOLUTION_INCOMPLETE') return t('The verified evidence cannot settle all affected reversals safely.')
  if (apiError.status === 404) return t('This record is no longer available. Refresh and try again.')
  if (apiError.status === 400) return t('Check the entered details and try again.')
  if (apiError.status === 409) return t('The state changed. Refresh before trying this action again.')
  return t('Something went wrong. Try again.')
}

export const cartErrorCopy = (error: unknown, items: CartItem[]) => {
  if (!(error instanceof ApiError)) return errorCopy(error)
  if (error.code === 'COD_AMOUNT_LIMIT') return t('Pay cash on delivery for orders up to 5,000,000 VND.')
  if (error.code === 'UNPAID_ORDER_LIMIT') return t('You already have two unpaid cash orders. Complete or cancel one before placing another.')
  const item = items.find(line => line.variantId === error.variantId)
  const line = item ? `${item.productName} · ${t('Size')} ${item.size} · ${item.sku}` : t('A cart item')
  if (['INSUFFICIENT_STOCK', 'INSUFFICIENT_INVENTORY'].includes(error.code)) return t('{line} no longer has the requested quantity. Reduce the quantity or remove it, then check again.', { line })
  if (['VARIANT_NOT_SELLABLE', 'VARIANT_UNAVAILABLE'].includes(error.code)) return t('{line} is no longer available. Remove it or choose another size, then check again.', { line })
  if (error.code === 'NO_COMMON_PICKUP_LOCATION') return t('No single pickup location can supply this whole cart. Adjust the items or quantities and check again.')
  if (error.code === 'CART_AMOUNT_LIMIT') return t('This cart exceeds the payment limit of {amount}. Reduce the items or quantities and check again.', { amount: formatVnd(9999999999) })
  if (error.code === 'ZERO_PAYABLE_NOT_SUPPORTED') return t('Checkout with a zero total is not supported yet. Change the items or selected offer and request a fresh quote.')
  if (['SHIPPING_DESTINATION_INVALID', 'ADDRESS_PROVINCE_UNKNOWN', 'ADDRESS_DISTRICT_UNKNOWN', 'ADDRESS_WARD_UNKNOWN'].includes(error.code)) return t('Choose a valid delivery area.')
  if (error.code === 'SHIPPING_DESTINATION_UNSUPPORTED') return t('Delivery is not currently available for this destination.')
  if (error.code === 'SHIPPING_ESTIMATE_RATE_LIMITED') return error.retryAfterSeconds
    ? t('Too many shipping estimates. Try again in {seconds} seconds.', { seconds: error.retryAfterSeconds })
    : t('Too many shipping estimates. Try again later.')
  if (error.code === 'SHIPPING_QUOTE_STALE') return t('Stock or delivery pricing changed. Request a fresh quote.')
  if (error.code === 'PROMOTION_QUOTE_STALE') return t('Automatic offers changed. Request a fresh quote before checkout.')
  if (error.code === 'CHECKOUT_IN_ANOTHER_TAB') return t('Checkout or cart changed in another tab. Review the current cart before trying again.')
  if (['CART_QUOTE_EXPIRED', 'PRICE_QUOTE_EXPIRED'].includes(error.code)) return t('Your price confirmation expired. Request a fresh price, then try checkout again.')
  if (['IDEMPOTENCY_KEY_CONFLICT', 'PRICE_QUOTE_CONSUMED', 'CART_QUOTE_CONSUMED'].includes(error.code)) return t('This purchase needs verification. Open My Orders or retry the same checkout. Do not start a new purchase.')
  if (error.code.startsWith('VOUCHER_') || error.code === 'INVALID_VOUCHER_SELECTION') return voucherError(error)
  return errorCopy(error)
}

export const posErrorCopy = (error: unknown) => {
  const apiError = error as ApiError
  if (['INSUFFICIENT_INVENTORY', 'POS_SOLD_OUT_HERE'].includes(apiError.code)) return t('This pair was just sold or reserved. Look it up again before taking cash.')
  if (apiError.code === 'SHIFT_CLOSED') return t('This shift is closed. Open a new shift before making another sale.')
  if (apiError.code === 'SHIFT_ALREADY_OPEN') return t('This cashier or register already has an open shift. Refresh the current shift before continuing.')
  if (apiError.code === 'POS_BARCODE_NOT_FOUND') return t('No variant has that exact barcode. Check the label and scan again.')
  if (['POS_SKU_NOT_FOUND', 'POS_VARIANT_NOT_FOUND'].includes(apiError.code)) return t('No variant matches that exact SKU. Check the label and try again.')
  if (apiError.code === 'POS_VARIANT_RETIRED') return t('This variant was retired after lookup. No sale was created.')
  if (apiError.code === 'POS_VARIANT_NOT_PUBLISHED') return t('This variant is not published for sale. No sale was created.')
  if (apiError.code === 'POS_PRICE_UNAVAILABLE') return t('This variant has no current sale price. No sale was created.')
  if (apiError.code === 'POS_PRICE_CHANGED') return t('The price changed after lookup. Review the current price before taking cash.')
  if (apiError.code === 'REGISTER_UNAVAILABLE') return t('This register is not available for your active location assignment.')
  if (apiError.code === 'IDEMPOTENCY_KEY_CONFLICT') return t('This sale retry belongs to another variant. Look up the intended pair again.')
  return errorCopy(error)
}
