import { describe, expect, it } from 'vitest'
import { ApiError } from './api'
import { cartErrorCopy, errorCopy, formatDateTime, formatPromotionBadge, formatVnd, isExpired, pickupDisplayState, posErrorCopy, previewDiscountedAmount } from './format'
import { setLocale, t } from './i18n'

describe('storefront presentation rules', () => {
  it('uses safe contention copy before generic 503 copy in both locales', () => {
    const contention = new ApiError(503, 'CONCURRENCY_RETRY_REQUIRED', 'private SQL detail')
    setLocale('en')
    expect(errorCopy(contention)).toBe('This request conflicted with another operation. Try the same action again.')
    expect(errorCopy(new ApiError(503, 'SERVICE_UNAVAILABLE', 'private'))).toBe('The service is temporarily unavailable. Please retry.')
    setLocale('vi-VN')
    expect(errorCopy(contention)).toBe('Yêu cầu đang xung đột với một thao tác khác. Hãy thử lại thao tác này.')
  })

  it('localizes login throttling without disclosing server details', () => {
    const error = new ApiError(429, 'AUTH_RATE_LIMITED', 'private account information', undefined, 900)
    setLocale('vi-VN')
    expect(errorCopy(error)).toContain('900 giây')
    setLocale('en')
    expect(errorCopy(error)).toContain('900 seconds')
    expect(errorCopy(new ApiError(429, 'AUTH_RATE_LIMITED', 'private'))).toContain('try again later')
  })
  it('explains unsupported zero-total carts in both locales without suggesting an exceeded limit', () => {
    const error = new ApiError(400, 'ZERO_PAYABLE_NOT_SUPPORTED', 'internal')
    setLocale('vi-VN')
    expect(cartErrorCopy(error, [])).toContain('0 đồng')
    setLocale('en')
    expect(cartErrorCopy(error, [])).toContain('zero total')
  })

  it('formats exact integer đồng without decimal money', () => {
    setLocale('vi-VN')
    expect(formatVnd(125000)).toMatch(/125[.\s]000/)
    expect(formatVnd('9007199254740993')).toMatch(/9[.\s]007[.\s]199[.\s]254[.\s]740[.\s]993/)
  })

  it('switches centralized copy and locale formatting', () => {
    setLocale('vi-VN')
    expect(t('Sign in')).toBe('Đăng nhập')
    expect(formatVnd(1490000)).toMatch(/1\.490\.000/)
    setLocale('en')
    expect(t('Sign in')).toBe('Sign in')
    expect(formatVnd(1490000)).toMatch(/1,490,000/)
  })

  it('expires at the server-provided instant', () => {
    expect(isExpired('2026-08-26T02:15:00Z', Date.parse('2026-08-26T02:15:00Z'))).toBe(true)
    expect(isExpired('2026-08-26T02:15:00Z', Date.parse('2026-08-26T02:14:59Z'))).toBe(false)
  })

  it('shows a payment timestamp with its calendar date', () => {
    expect(formatDateTime('2026-08-26T02:15:00Z')).toContain('2026')
  })

  it('uses business time, concise Vietnamese dates and localized safe errors', () => {
    setLocale('vi-VN')
    expect(formatDateTime('2026-08-30T21:12:08Z')).toBe('31/08/2026, 04:12')
    expect(posErrorCopy(new ApiError(404, 'POS_VARIANT_NOT_FOUND', 'internal exact SKU detail'))).toContain('đầy đủ SKU')
    expect(errorCopy(new ApiError(500, 'INTERNAL_ERROR', 'SQL credentials stacktrace'))).toBe(t('The service is temporarily unavailable. Please retry.'))
  })

  it('maps an availability conflict to a recovery action', () => {
    setLocale('en')
    expect(errorCopy(new ApiError(409, 'VARIANT_UNAVAILABLE', 'conflict'))).toContain('Choose another size')
  })

  it('stops cash intake after a cross-channel inventory loss', () => {
    setLocale('en')
    expect(posErrorCopy(new ApiError(409, 'INSUFFICIENT_INVENTORY', 'conflict'))).toContain('before taking cash')
  })

  it('does not count cancelled orders without fulfillment as needing pickup setup', () => {
    expect(pickupDisplayState({ orderStatus: 'CANCELLED', fulfillmentStatus: 'NOT_CREATED' })).toBe('CANCELLED')
    expect(pickupDisplayState({ orderStatus: 'PAID', fulfillmentStatus: 'NOT_CREATED' })).toBe('NOT_CREATED')
  })

  it('formats active item promotion badges and discounted preview amounts', () => {
    setLocale('vi-VN')
    const percentPromo = { name: 'Court Weekend', effectType: 'ITEM_PERCENT', percentageValue: 10, fixedAmount: null, discountedFromAmount: 1341000 }
    expect(formatPromotionBadge(percentPromo)).toBe('-10%')
    expect(previewDiscountedAmount(1490000, percentPromo)).toBe(1341000)

    const fixedPromo = { name: 'Metro unit saving', effectType: 'ITEM_FIXED', percentageValue: null, fixedAmount: 100000, discountedFromAmount: 1690000 }
    expect(formatPromotionBadge(fixedPromo)).toMatch(/-100\.000/)
    expect(previewDiscountedAmount(1790000, fixedPromo)).toBe(1690000)
  })

  it('delegates VOUCHER_* errors in cartErrorCopy to localized voucher copy instead of generic 500 copy', () => {
    setLocale('en')
    const message = cartErrorCopy(new ApiError(400, 'VOUCHER_EXPIRED', 'raw backend detail'), [])
    expect(message).toContain('expired')
    expect(message).not.toContain('temporarily unavailable')
    expect(message).not.toContain('raw backend detail')
  })

  it('localizes registration throttling with retry delay in both locales', () => {
    const timed = new ApiError(429, 'REGISTRATION_RATE_LIMITED', 'raw limit detail', undefined, 900)
    setLocale('vi-VN')
    expect(errorCopy(timed)).toContain('900 giây')
    setLocale('en')
    expect(errorCopy(timed)).toContain('900 seconds')
    expect(errorCopy(new ApiError(429, 'REGISTRATION_RATE_LIMITED', 'raw'))).toContain('try again later')
  })
})
