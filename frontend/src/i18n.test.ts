import { beforeEach, describe, expect, it, vi } from 'vitest'
import './operations-ui'
import i18nSource from './i18n.ts?raw'
import operationsUiSource from './operations-ui.ts?raw'
import { displayCategory } from './format'
import { commerceCount, locale, messageLabel, setLocale, t } from './i18n'
import { loginDestination, safeReturnTo } from './session'

describe('locale and return-route rules', () => {
  beforeEach(() => vi.stubGlobal('localStorage', { getItem: vi.fn(), setItem: vi.fn() }))

  it('persists an explicit language choice', () => {
    setLocale('vi-VN')
    expect(locale.value).toBe('vi-VN')
    expect(t('Net sales')).toBe('Doanh thu thuần')
    expect(t('Receiver name, phone, and delivery address are required.')).toBe('Bắt buộc nhập tên, số điện thoại người nhận và địa chỉ giao hàng.')
    expect(t('Choose a valid province, district, and ward.')).toBe('Vui lòng chọn tỉnh/thành phố, quận/huyện và phường/xã hợp lệ.')
    expect(t('Choose a valid province / city.')).toBe('Vui lòng chọn tỉnh/thành phố hợp lệ.')
    expect(t('Choose a valid district.')).toBe('Vui lòng chọn quận/huyện hợp lệ.')
    expect(t('Enter a valid street and house address.')).toBe('Vui lòng nhập số nhà và tên đường hợp lệ.')
    expect(t('Enter a shorter delivery note.')).toBe('Vui lòng rút gọn ghi chú giao hàng.')
    expect(localStorage.setItem).toHaveBeenCalledWith('shoe-commerce:locale', 'vi-VN')
  })

  it('keeps language controls working when persistence is blocked', () => {
    vi.stubGlobal('localStorage', { setItem: () => { throw new Error('denied') } })
    expect(() => setLocale('vi-VN')).not.toThrow()
    expect(t('Checkout recovery unavailable')).toBe('Chưa thể khôi phục lần đặt hàng')
  })

  it('can initialize the UI that explains unavailable checkout storage', async () => {
    vi.stubGlobal('localStorage', { getItem: () => { throw new Error('denied') } })
    vi.resetModules()
    const fresh = await import('./i18n')
    expect(['en', 'vi-VN']).toContain(fresh.locale.value)
  })

  it('changes existing error copy with the selected language', () => {
    const key = 'No sellable variant matches that SKU. Check the label and try again.'
    setLocale('vi-VN')
    const displayed = t(key)
    setLocale('en')
    expect(messageLabel(displayed)).toBe(key)
    setLocale('vi-VN')
    expect(messageLabel(key)).toBe(displayed)
  })

  it('uses natural singular and plural commerce counts', () => {
    setLocale('en')
    expect(commerceCount(1, 1)).toBe('1 selection · 1 pair')
    expect(commerceCount(2, 3)).toBe('2 selections · 3 pairs')
    setLocale('vi-VN')
    expect(commerceCount(2, 3)).toBe('2 lựa chọn · 3 đôi')
  })

  it('accepts only local return destinations', () => {
    expect(safeReturnTo('/products/one?variant=two')).toBe('/products/one?variant=two')
    expect(safeReturnTo('//attacker.example')).toBe('/')
    expect(safeReturnTo('https://attacker.example')).toBe('/')
  })

  it('distinguishes a register lane from account registration and translates cash actions', () => {
    setLocale('vi-VN')
    expect(t('Register')).toBe('Đăng ký')
    expect(t('Register lane')).toBe('Quầy thanh toán')
    expect(t('Take {amount} & complete sale', { amount: '100 ₫' })).toBe('Nhận 100 ₫ và hoàn tất giao dịch')
  })

  it('writes storefront discovery copy independently in Vietnamese', () => {
    setLocale('vi-VN')
    expect(t('Describe the shoe you’re looking for')).toBe('Mô tả đôi giày bạn đang tìm')
    expect(t('White running shoes under 2 million')).toBe('Giày trắng chạy bộ dưới 2 triệu')
    expect(t('No exact matches for “{query}”.', { query: 'giày tím' }))
      .toBe('Chưa thấy mẫu khớp “giày tím”.')
    expect(t('Results for “{query}”', { query: 'giày trắng' })).toBe('Kết quả cho “giày trắng”')
    expect(t('Matched: {criteria}', { criteria: 'Trắng · Chạy bộ' })).toBe('Đã nhận diện: Trắng · Chạy bộ')
    expect(t('Try a broader product name, color, use, or price.')).toBe('Hãy thử tên sản phẩm, màu sắc, nhu cầu hoặc mức giá rộng hơn.')
    expect(t('Not sure about size?')).toBe('Chưa chắc về kích cỡ?')
    expect(t('You might like')).toBe('Có thể bạn sẽ thích')
    expect(t('Search suggestions')).toBe('Gợi ý tìm kiếm')
    expect(t('Similar products')).toBe('Sản phẩm tương tự')
    expect(t('{count} search suggestions', { count: 3 })).toBe('3 gợi ý tìm kiếm')
  })

  it('uses the role workspace unless an explicit local destination was supplied', () => {
    const cashier = { accountId: 'cashier', login: 'cashier', roles: [], permissions: ['POS_SELL'] }
    const manager = { ...cashier, permissions: ['FULFILL_ORDER', 'REPORT_VIEW'] }
    expect(loginDestination(undefined, cashier)).toBe('/operations/pos')
    expect(loginDestination(undefined, manager)).toBe('/operations/fulfillments')
    expect(loginDestination('/products/one?variant=two&checkout=1', cashier)).toBe('/products/one?variant=two&checkout=1')
    expect(loginDestination('https://attacker.example', cashier)).toBe('/operations/pos')
  })

  it('translates missing offer/outfit keys and clarifies pickup preparation timing in Vietnamese', () => {
    setLocale('vi-VN')
    expect(t('Load more offers')).toBe('Tải thêm ưu đãi')
    expect(t('Load more vouchers')).toBe('Tải thêm voucher')
    expect(t('Jeans')).toBe('Quần jeans')
    expect(t('Chinos')).toBe('Quần chinos')
    expect(t('Promotions')).toBe('Khuyến mãi')
    expect(t('Min. {amount}', { amount: '1.500.000 ₫' })).toBe('Đơn từ 1.500.000 ₫')
    expect(t('Pick up at a store counter with no delivery fee.')).toContain('sau khi xác nhận thanh toán')
  })

  it('removes fabrications, em-dashes, and duplicate keys from Vietnamese translations', () => {
    setLocale('vi-VN')

    expect(t('Replacement issued')).toBe('Đã giao sản phẩm đổi')
    expect(i18nSource.match(/'Replacement issued':/g)).toHaveLength(1)

    const cartGuide = t('Review final price and availability in your cart, where you can choose pickup or delivery.')
    expect(cartGuide).not.toContain('15 phút')
    expect(cartGuide).not.toContain('—')

    const illustrative = t('Illustrative product view. Your color and size selection below is what applies to the cart.')
    expect(illustrative).not.toContain('Ảnh chụp')

    expect(t('Shop the collection')).toBe('Chọn mua từ bộ sưu tập')
    expect(t('Explore Collections')).toBe('Khám phá bộ sưu tập')
    expect(t('Runs small')).toBe('Phom nhỏ')
    expect(t('Runs large')).toBe('Phom lớn')
    expect(t('True to size')).toBe('Chuẩn kích cỡ')
    expect(t('Size')).toBe('Kích cỡ')
    expect(t('Fit')).toBe('Độ vừa')

    for (const source of [i18nSource, operationsUiSource]) {
      const entries = [...source.matchAll(/'((?:\\'|[^'])*)':\s*'((?:\\'|[^'])*)'/g)]
      for (const [, , value] of entries) {
        expect(value).not.toContain('—')
      }
    }
  })

  it('translates shell, collection, shipping rule, product status, and admin enum keys in Vietnamese', () => {
    setLocale('vi-VN')

    const keys = [
      'Footer navigation',
      'Color and material pairing',
      'Metro unit saving',
      'Court Weekend',
      'Court Originals',
      'Metro Motion',
      'Daily Essentials',
      'After Hours',
      'Published financial revisions are immutable. Create a new revision to change a fee.',
      'Zone',
      'Fee',
      'Rule family',
      'Revision',
      'Scope',
      'Destination',
      'Effective period',
      'Create new revision',
      'LOCAL_CORE',
      'LOCAL_OUTER',
      'INTER_PROVINCE',
      'LOCATION',
      'GLOBAL',
      'published',
      'draft',
      'retired',
      'available',
      'on hand',
      'reserved',
      'AUTOMATIC',
      'CODE',
      'CLAIMABLE',
      'ITEM_PERCENT',
      'ITEM_FIXED',
      'ORDER_PERCENT',
      'ORDER_FIXED',
      'FREE_SHIPPING',
      'Delivery handover',
      'Transfer dispatch',
      'Transfer receive',
      'Remove this item?',
      'Confirm remove',
      'Undo',
      'Dismiss',
    ]

    for (const key of keys) {
      expect(t(key)).not.toBe(key)
    }
  })

  it('distinguishes public Store from Storefront management in Vietnamese', () => {
    setLocale('vi-VN')
    expect(t('Store')).toBe('Cửa hàng')
    expect(t('Storefront')).toBe('Quản lý mặt tiền')
    expect(t('Store')).not.toBe(t('Storefront'))
    expect(t('This management workspace is optimized for desktop or landscape tablet. Scroll tables horizontally on narrow screens.'))
      .not.toBe('This management workspace is optimized for desktop or landscape tablet. Scroll tables horizontally on narrow screens.')
    for (const key of [
      'Start date must be on or before end date.',
      '{count} transactions require reconciliation review',
      '{amount} excluded from net sales until settled.',
      'Review exceptions',
    ]) {
      expect(t(key)).not.toBe(key)
      expect(t(key)).not.toContain('—')
    }
  })

  it('refines Vietnamese fit copy, shortens size-help links, translates compound colors, and unifies customer categories', () => {
    setLocale('vi-VN')
    expect(t('Narrow')).toBe('Bề ngang hẹp')
    expect(t('Regular')).toBe('Bề ngang tiêu chuẩn')
    expect(t('Wide')).toBe('Bề ngang rộng')
    expect(t('View the size and fit guide')).toBe('Bảng quy đổi size')
    expect(t('Find my size')).toBe('Gợi ý theo cỡ chân')
    expect(t('White / Burgundy')).toBe('Trắng / Đỏ đô')
    expect(t('White / UnknownToken')).toBe('White / UnknownToken')

    expect(displayCategory('Canvas')).toBe('Everyday')
    expect(displayCategory('Lifestyle')).toBe('Everyday')
    expect(displayCategory('Smart Casual')).toBe('Everyday')
    expect(displayCategory('Running')).toBe('Running')
    expect(displayCategory(null)).toBe('')
  })
})
