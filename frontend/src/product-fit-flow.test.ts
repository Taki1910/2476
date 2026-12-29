import { describe, expect, it, vi } from 'vitest'
import { api, type FitAnalysis, type ProductDetail } from './api'
import { cart } from './cart'
import { formatVnd } from './format'
import { setLocale, t } from './i18n'
import {
  A, B, catalogComponent, click, deferred, env, find, fitGuidance, fitProduct,
  fitSuccess, installCartFlowHooks, mount, order, productComponent, settle, text,
  twoMedia, type Node,
} from './test-helpers/cart-flow-harness'

installCartFlowHooks()

describe('product presentation rendering', () => {
  it('renders compact copy only on the card that has published presentation', async () => {
    vi.spyOn(api, 'storefrontHomepage').mockResolvedValue({ publishedRevisionId: null, publishedAt: null, sections: [] })
    vi.spyOn(api, 'products').mockResolvedValue([
      {
        id: A, name: 'Court Classic', category: 'Court', collection: 'Court Originals', featured: false,
        newArrival: false, campaignEligible: false, merchandisingRank: 1, heroImage: null, primaryImage: null,
        variantCount: 4, availableVariantCount: 3, fromAmount: 1490000,
        presentation: { summary: { vi: 'Bản Court', en: 'Court evidence' } },
        evidence: null, fitSummary: null,
      },
      {
        id: B, name: 'Court High', category: 'Court', collection: 'Court Originals', featured: false,
        newArrival: false, campaignEligible: false, merchandisingRank: 2, heroImage: null, primaryImage: null,
        variantCount: 4, availableVariantCount: 3, fromAmount: 1690000, presentation: null,
        evidence: null, fitSummary: null,
      },
    ])
    await mount(catalogComponent, '/')

    const summaries: Node[] = []
    const collect = (target: Node) => {
      if (String(target.props.class).includes('product-presentation-summary')) summaries.push(target)
      target.children.forEach(collect)
    }
    collect(env.root)
    expect(summaries).toHaveLength(1)
    expect(summaries[0].props.class).toContain('compact')
    expect(text(summaries[0])).toBe('Court evidence')
  })

  it('places full PDP presentation after the purchase decision and omits the null state', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct, presentation: { summary: { vi: 'Bằng chứng VI', en: 'Published evidence' } },
    })
    await mount(productComponent, '/products/fit-product')

    const order: Node[] = []
    const collect = (target: Node) => { order.push(target); target.children.forEach(collect) }
    collect(env.root)
    const decision = find(env.root, target => String(target.props.class).includes('product-decision'))!
    const purchase = find(env.root, target => text(target) === t('Choose a size to add'))!
    const summary = find(env.root, target => String(target.props.class).includes('product-presentation-summary'))!
    expect(text(summary)).toBe('Published evidence')
    expect(order.indexOf(summary)).toBeGreaterThan(order.indexOf(decision))
    expect(order.indexOf(summary)).toBeGreaterThan(order.indexOf(purchase))

    vi.mocked(api.product).mockResolvedValue({ ...fitProduct, presentation: null })
    env.app.unmount()
    await mount(productComponent, '/products/fit-product')
    expect(find(env.root, target => String(target.props.class).includes('product-presentation-summary'))).toBeUndefined()
  })
})

describe('fitting product-detail interaction', () => {
  it('returns to the originating discovery context', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?q=white%20running')

    const back = find(env.root, target => String(target.props.class).includes('back-link'))!
    expect(text(back)).toBe('Back to results')
    expect(decodeURIComponent(String(back.props.href)).replaceAll('+', ' ')).toBe('/?q=white running#catalog-heading')
  })

  it('uses the full catalog as the fallback from a directly opened product', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')

    const back = find(env.root, target => String(target.props.class).includes('back-link'))!
    expect(text(back)).toBe('All products')
    expect(String(back.props.href)).toBe('/?view=all#catalog-heading')
  })

  it('places concise product and fit evidence in the decision area without repeating selection instructions', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      evidence: { intendedUse: 'ROAD_RUNNING', primarySurface: 'ROAD_TRACK', upperConstruction: 'MESH_TEXTILE', cutProfile: 'LOW_TOP', primarySoleProfile: 'FLEX_GROOVED' },
    })
    await mount(productComponent, '/products/fit-product')

    const decision = find(env.root, target => String(target.props.class).includes('product-decision-panel'))!
    expect(text(decision)).toContain('Mesh upper for road and track running.')
    expect(text(decision)).toContain('True to size · Regular')
    const media = find(env.root, target => String(target.props.class).includes('product-detail-figure'))!
    expect(text(media)).toContain('Illustrative product view. Your color and size selection below is what applies to the cart.')
    await click('Chalk')
    expect(text(decision)).toContain('Not sure about size?')
    const addPanel = find(decision, target => String(target.props.class).includes('product-add-panel'))!
    expect(find(addPanel, target => String(target.props.class).includes('selection-required'))).toBeUndefined()
  })

  it.each([
    ['media only', { media: twoMedia, fitGuidance: null }, true, false],
    ['fit only', { media: [], fitGuidance }, false, true],
    ['neither', { media: [], fitGuidance: null }, false, false],
    ['both', { media: twoMedia, fitGuidance }, true, true],
  ])('renders %s without empty evidence sections', async (_label, evidence, hasGallery, hasGuide) => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, ...evidence })
    await mount(productComponent, '/products/fit-product')

    expect(Boolean(find(env.root, target => String(target.props.class).includes('product-media-picker')))).toBe(hasGallery)
    expect(Boolean(find(env.root, target => target.tag === 'details' && String(target.props.class).includes('product-fit-evidence')))).toBe(hasGuide)
    expect(text(env.root)).not.toContain('N/A')
  })

  it.each(['en', 'vi-VN'] as const)('shows price before selection and explains the locked purchase action in %s', async language => {
    setLocale(language)
    vi.spyOn(api, 'product').mockResolvedValue({
      ...fitProduct,
      pricing: { state: 'RANGE', minimumAmount: 1111000, maximumAmount: 1333000, currency: 'VND' },
    })
    await mount(productComponent, '/products/fit-product')

    expect(text(env.root)).toContain(`${formatVnd(1111000)} – ${formatVnd(1333000)}`)
    expect(text(env.root)).toContain(t('Size and fit guide'))
    expect(find(env.root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Chalk'))).toBeDefined()
    expect(find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    const locked = find(env.root, target => target.tag === 'button' && text(target) === t('Choose a size to add'))
    expect(locked).toBeDefined()
    expect(locked!.props.disabled).toBe(true)
  })

  it.each(['en', 'vi-VN'] as const)('uses generic localized gallery navigation in %s', async language => {
    setLocale(language)
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, media: [
      twoMedia[0], { ...twoMedia[1], alt: 'Side profile on foot' },
    ] })
    await mount(productComponent, '/products/fit-product')

    const controls = find(env.root, target => String(target.props.class).includes('product-media-picker'))!
    expect(controls.props['aria-label']).toBe(t('Product images'))
    const thumbnails = controls.children.filter(target => target.tag === 'button')
    expect(thumbnails.map(button => button.props['aria-label'])).toEqual([
      t('Show image {position} of {total}', { position: 1, total: 2 }),
      t('Show image {position} of {total}', { position: 2, total: 2 }),
    ])
    ;(thumbnails[1].props.onClick as () => void)()
    await settle()
    const mainImage = find(env.root, target => target.tag === 'img' && String(target.props.width) === '1456')!
    expect(mainImage.props.src).toBe('/products/court-hero-1200.webp')
    expect(mainImage.props.alt).toBe('Side profile on foot')
    expect(thumbnails[0].children[0].props.loading).toBe('lazy')
  })

  it('shows an honest placeholder if the selected product image fails', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, media: twoMedia })
    await mount(productComponent, '/products/fit-product')
    const mainImage = find(env.root, target => target.tag === 'img' && String(target.props.width) === '1456')!

    expect(mainImage.props.onError).toBeTypeOf('function')
    ;(mainImage.props.onError as () => void)()
    await settle()
    expect(mainImage.props.src).toBe('/products/placeholder.svg')
    expect(mainImage.props.alt).toBe(t('No product image available'))
    ;(mainImage.props.onError as () => void)()
    await settle()
    expect(mainImage.props.src).toBe('/products/placeholder.svg')
  })

  it('enables the purchase action only after an explicit size choice', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')

    const size = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('41'))!
    ;(size.props.onClick as () => void)()
    await settle()

    expect(size.props['aria-pressed']).toBe(true)
    const add = find(env.root, target => target.tag === 'button' && text(target) === t('Add to cart'))
    expect(add).toBeDefined()
    expect(add!.props.disabled).not.toBe(true)
    expect(text(size)).toContain(t('Selected'))
  })

  it('keeps a mobile purchase action visible and sends an unselected shopper to size choices', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    const stickyAction = find(env.root, target => String(target.props.class).includes('mobile-purchase-action'))!

    expect(text(stickyAction)).toContain(t('Choose a size'))
    ;(stickyAction.props.onClick as () => void)()
    await settle()
    expect(find(env.root, target => target.props.id === 'variant-heading')!.focus).toHaveBeenCalled()
    await click('Chalk')
    const size = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('41'))!
    ;(size.props.onClick as () => void)()
    await settle()
    expect(text(stickyAction)).toContain(t('Add to cart'))
    ;(stickyAction.props.onClick as () => void)()
    await settle()
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe('chalk-41')
  })

  it('keeps a valid deep-linked variant selected', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=chalk-40')

    const selectedSize = find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)
    expect(selectedSize).toBeDefined()
    expect(text(selectedSize!)).toContain('40')
    expect(find(env.root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Chalk'))).toBeDefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Add to cart'))?.props.disabled).not.toBe(true)
  })

  it('reapplies a changed variant deep link without refetching the same product', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const router = await mount(productComponent, '/products/fit-product?variant=chalk-40')

    await router.replace('/products/fit-product?variant=ink-40')
    await settle()

    const selectedSize = find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)!
    expect(text(selectedSize)).toContain(t('Requested · Unavailable'))
    expect(find(env.root, target => String(target.props.class).includes('color-option') && target.props['aria-pressed'] === true && text(target) === t('Ink'))).toBeDefined()
    expect(api.product).toHaveBeenCalledOnce()
  })

  it('opens and focuses the fit guide from the size decision', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')

    const control = find(env.root, target => text(target) === t('View the size and fit guide'))!
    expect(control.tag).toBe('button')
    ;(control.props.onClick as () => void)()
    await settle()

    const guide = find(env.root, target => target.props.id === 'size-and-fit')! as Node & { open?: boolean }
    const summary = find(guide, target => target.tag === 'summary')!
    expect(guide.open).toBe(true)
    expect(summary.focus).toHaveBeenCalled()
  })

  it('keeps an unavailable deep-linked size explicit without offering purchase', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=ink-40')

    const selectedSize = find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)!
    expect(text(selectedSize)).toContain(t('Requested · Unavailable'))
    expect(text(env.root)).toContain(t('Available in {color}', { color: t('Chalk') }))
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
  })

  it('does not turn an invalid deep link into a default selection', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=not-a-variant')

    expect(find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Choose a color first'))?.props.disabled).toBe(true)
  })

  it('preserves the requested size but clears a stale variant when color changes', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=chalk-40')

    await click('Ink')

    const requested = find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)!
    expect(text(requested)).toContain('40')
    expect(text(requested)).toContain(t('Requested · Unavailable'))
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
    expect(text(env.root)).toContain(t('Available in {color}', { color: t('Chalk') }))
  })

  it('ignores a late product response from the previous route', async () => {
    let resolveOld!: (value: ProductDetail) => void
    let resolveNew!: (value: ProductDetail) => void
    vi.spyOn(api, 'product')
      .mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
      .mockImplementationOnce(() => new Promise(resolve => { resolveNew = resolve }))
    const router = await mount(productComponent, '/products/old')

    await router.push('/products/new'); await settle()
    resolveNew({ ...fitProduct, id: 'new', name: 'New Shoe' }); await settle()
    resolveOld({ ...fitProduct, id: 'old', name: 'Old Shoe' }); await settle()

    expect(api.product).toHaveBeenNthCalledWith(1, 'old')
    expect(api.product).toHaveBeenNthCalledWith(2, 'new')
    expect(text(env.root)).toContain('New Shoe')
    expect(text(env.root)).not.toContain('Old Shoe')
  })

  it('resets gallery selection to the new product first image across route changes', async () => {
    vi.spyOn(api, 'product')
      .mockResolvedValueOnce({ ...fitProduct, id: 'old', media: twoMedia })
      .mockResolvedValueOnce({ ...fitProduct, id: 'new', name: 'New Shoe', media: [
        { url: '/products/new-primary.png', position: 0, alt: 'New Shoe' },
        { url: '/products/new-hero.png', position: 1, alt: 'New Shoe' },
      ] })
    const router = await mount(productComponent, '/products/old')
    const oldPicker = find(env.root, target => String(target.props.class).includes('product-media-picker'))!
    ;(oldPicker.children.filter(target => target.tag === 'button')[1].props.onClick as () => void)()
    await settle()

    await router.push('/products/new'); await settle()
    const mainImage = find(env.root, target => target.tag === 'img' && String(target.props.width) === '1456')!
    expect(mainImage.props.src).toBe('/products/new-primary-1200.webp')
  })

  async function openFitChooser() {
    const entry = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))
    expect(entry).toBeDefined()
    ;(entry!.props.onClick as () => void)()
    await settle()
  }
  async function chooseFitMethod(label: string) {
    const button = find(env.root, target => target.tag === 'button' && text(target).startsWith(t(label)))
    expect(button, label).toBeDefined()
    ;(button!.props.onClick as () => void)()
    await settle()
  }
  async function openPhotoPicker() {
    await openFitChooser()
    await chooseFitMethod('Measure with a photo')
  }
  async function openQuickGuidance(size: string, perception: 'TIGHT' | 'ABOUT_RIGHT' | 'LOOSE') {
    await openFitChooser()
    await chooseFitMethod('I know my usual size')
    const sizeSelect = find(env.root, target => target.props.id === 'fit-usual-size')!
    ;(sizeSelect.props.onChange as (event: unknown) => void)({ target: { value: size } })
    const feeling = find(env.root, target => target.tag === 'input' && target.props.value === perception)!
    ;(feeling.props.onChange as () => void)()
    await settle()
    await click('Show my starting point')
  }
  async function chooseImage(type = 'image/png') {
    const upload = find(env.root, target => target.tag === 'input' && target.props.id === 'fit-photo-input')
    expect(upload).toBeDefined()
    ;(upload!.props.onChange as (event: Event) => void)({ target: { files: [new Blob(['image'], { type }) as File] } } as unknown as Event)
    await settle()
  }

  it.each([
    ['TIGHT', 'tight'],
    ['ABOUT_RIGHT', 'about right'],
    ['LOOSE', 'loose'],
  ] as const)('uses real Product evidence for %s quick guidance without adjusting the size', async (perception, feeling) => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await openQuickGuidance('40', perception)

    expect(text(env.root)).toContain('Start with EU 40')
    expect(text(env.root)).toContain(`Your usual EU 40 feels ${feeling}.`)
    expect(text(env.root)).toContain(t('True to size'))
    expect(text(env.root)).toContain(t('Regular'))
    expect(text(env.root)).toContain(t('This is a starting point, not an automatic size adjustment.'))
    expect(text(env.root)).not.toContain('EU 41')
    expect(find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    expect(cart.items).toHaveLength(0)

    await click('Apply EU {size}'.replace('{size}', '40'))
    expect(text(env.root)).toContain('Size 40 · Chalk')
    expect(cart.items).toHaveLength(0)
  })

  it.each(['en', 'vi-VN'] as const)('distinguishes the usual size, reference starting point, and applied size in %s', async language => {
    setLocale(language)
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    await click('Chalk')
    await openQuickGuidance('40', 'ABOUT_RIGHT')

    expect(text(env.root)).toContain(t('Your usual size'))
    expect(text(env.root)).toContain(t('Reference starting point'))
    expect(text(env.root)).not.toContain(t('Selected size'))
    const apply = find(env.root, target => target.tag === 'button' && text(target) === t('Apply EU {size}', { size: '40' }))!
    ;(apply.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).toContain(t('Selected size'))
    expect(text(env.root)).toContain('EU 40')
    expect(cart.items).toHaveLength(0)
  })

  it('keeps an unavailable usual size explicit and offers only real available colors', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product?variant=ink-40')
    await openQuickGuidance('40', 'ABOUT_RIGHT')

    expect(text(env.root)).toContain(t('This size is unavailable in the selected color.'))
    expect(text(env.root)).toContain(t('Available in another color:'))
    expect(text(env.root)).toContain(t('Chalk'))
    expect(text(env.root)).not.toContain(t('White'))
    expect(find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true && text(target).includes('40'))).toBeDefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Size unavailable'))?.props.disabled).toBe(true)
  })

  it('moves focus into the progressive flow and returns it to the entry control on close', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    await mount(productComponent, '/products/fit-product')
    const entry = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!
    ;(entry.props.onClick as () => void)()
    await settle()
    expect(find(env.root, target => target.props.id === 'fit-panel-heading')!.focus).toHaveBeenCalled()

    await chooseFitMethod('I know my usual size')
    expect(find(env.root, target => target.props.id === 'fit-step-heading')!.focus).toHaveBeenCalled()
    await click('Close')
    expect(find(env.root, target => target.tag === 'button' && String(target.props.class).includes('fit-entry'))!.focus).toHaveBeenCalled()
  })

  it('supports drop validation and photo preview without submitting automatically', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const analyze = vi.spyOn(api, 'fitAnalysis')
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    const zone = find(env.root, target => target.props.class === 'fit-drop-zone')!
    const drop = zone.props.onDrop as (event: unknown) => void
    drop({ preventDefault() {}, dataTransfer: { files: [{ type: 'image/png', size: 6 * 1024 * 1024 }] } })
    await settle()
    expect(text(env.root)).toContain(t('Only PNG or JPEG images up to 5 MB are accepted.'))
    drop({ preventDefault() {}, dataTransfer: { files: [new Blob(['image'], { type: 'image/png' })] } })
    await settle()
    expect(text(env.root)).toContain(t('Use this photo'))
    expect(analyze).not.toHaveBeenCalled()
  })

  it('keeps fit, selected color, and cart decisions explicit through a successful recommendation', async () => {
    cart.items = []
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    let resolveAnalysis!: (analysis: FitAnalysis) => void
    vi.spyOn(api, 'fitAnalysis').mockImplementation(() => new Promise(resolve => { resolveAnalysis = resolve }))
    await mount(productComponent, '/products/fit-product?variant=ink-40')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    expect(text(env.root)).toContain(t('Analyzing measurement…'))
    resolveAnalysis(fitSuccess)
    await settle()

    expect(vi.mocked(api.fitAnalysis).mock.calls[0].slice(0, 3)).toEqual(['fit-product', expect.anything(), 'Ink'])
    expect(text(env.root)).toContain('EU 40')
    expect(text(env.root)).toContain(t('Good photo quality'))
    expect(text(env.root)).toContain(t('Choose EU {size} instead', { size: '41' }))
    expect(text(env.root)).toContain(t('Recommended size is unavailable in the selected color.'))
    expect(cart.items).toHaveLength(0)

    const chooseChalk = find(env.root, target => target.tag === 'button' && text(target) === t('Choose {color}', { color: t('Chalk') }))
    expect(chooseChalk).toBeDefined()
    ;(chooseChalk!.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).toContain('Size 40 · Chalk')
    expect(text(env.root)).not.toContain(t('Recommended size is unavailable in the selected color.'))

    const selectRecommended = find(env.root, target => target.tag === 'button' && text(target) === t('Select EU {size}', { size: '40' }))
    ;(selectRecommended!.props.onClick as () => void)()
    await settle()
    expect(cart.items).toHaveLength(0)
    await click('Add to cart')
    expect(cart.items).toHaveLength(1)
    expect(cart.items[0].variantId).toBe('chalk-40')

    const manualSize = find(env.root, target => target.tag === 'button' && String(target.props.class).includes('variant-option') && text(target).includes('41'))
    expect(manualSize).toBeDefined()
    ;(manualSize!.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).toContain('Size 41 · Chalk')
    expect(cart.items).toHaveLength(1)

    await click('Ink')
    await (find(env.root, target => target.tag === 'button' && text(target) === t('Select EU {size}', { size: '40' }))!.props.onClick as () => void)()
    await settle()
    const selectionPanel = find(env.root, target => target.props.class === 'selection-panel')!
    expect(find(selectionPanel, target => String(target.props.class).includes('fit-selection-notice'))).toBeDefined()
    expect(find(selectionPanel, target => target.props.class === 'option-recovery')).toBeDefined()
  })

  it('does not show a photo result after the customer closes the pending analysis', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    const request = deferred<FitAnalysis>()
    vi.spyOn(api, 'fitAnalysis').mockReturnValue(request.promise)
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    await click('Close')

    request.resolve(fitSuccess)
    await settle()
    expect(text(env.root)).toContain(t('Find my size'))
    expect(text(env.root)).not.toContain(t('Your suggested size'))
    expect(find(env.root, target => target.props.id === 'fit-step-heading')).toBeUndefined()
  })

  it('keeps photo quality in collapsed details and the sizing caveat visible', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue({ ...fitSuccess, analysisConfidence: 'MEDIUM' })
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')

    const details = find(env.root, target => target.tag === 'details' && target.props.class === 'fit-photo-details')!
    expect(details.props.open).toBeUndefined()
    expect(text(details)).toContain(t('About this estimate'))
    expect(text(details)).toContain(t('Usable photo quality'))
    expect(text(env.root)).toContain(t('Photo-based estimate. Fit may vary.'))
    expect(text(env.root)).not.toContain('%')
  })

  it('does not select a Fit Assistant result until the customer accepts it', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue(fitSuccess)
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')

    expect(find(env.root, target => String(target.props.class).includes('variant-option') && target.props['aria-pressed'] === true)).toBeUndefined()
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Choose a size to add'))?.props.disabled).toBe(true)

    const accept = find(env.root, target => target.tag === 'button' && text(target).startsWith('Select EU'))!
    ;(accept.props.onClick as () => void)()
    await settle()
    expect(text(env.root)).toContain('Size 40 · Chalk')
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Add to cart'))?.props.disabled).not.toBe(true)
  })

  it('rejects an invalid image locally', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis')
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage('image/gif')
    expect(text(env.root)).toContain(t('Only PNG or JPEG images up to 5 MB are accepted.'))
    expect(api.fitAnalysis).not.toHaveBeenCalled()
  })

  it.each([
    'REFERENCE_NOT_FOUND', 'REFERENCE_CLIPPED', 'EXCESSIVE_PERSPECTIVE', 'IMAGE_TOO_BLURRY',
    'FOOT_NOT_FOUND', 'FOOT_PARTIAL', 'IMPLAUSIBLE_MEASUREMENT', 'ANALYSIS_INSUFFICIENT',
  ])('keeps RETAKE %s non-selectable with retry and quick-guidance recovery', async retakeReason => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue({ status: 'RETAKE', retakeReason, availableColors: [] })
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    expect(text(env.root)).toContain(t('Try a clearer photo'))
    expect(text(env.root)).toContain(t('Retake photo'))
    expect(text(env.root)).toContain(t('Use my usual size instead'))
    expect(text(env.root)).not.toContain('Select EU')
    await click('Use my usual size instead')
    expect(text(env.root)).toContain(t('What EU size do you usually wear?'))
  })

  it('explains out-of-range measurements honestly without asking to retake a clearer photo', async () => {
    vi.spyOn(api, 'product').mockResolvedValue(fitProduct)
    vi.spyOn(api, 'fitAnalysis').mockResolvedValue({ status: 'RETAKE', retakeReason: 'FIT_PROFILE_OUT_OF_RANGE', availableColors: [] })
    await mount(productComponent, '/products/fit-product')
    await openPhotoPicker()
    await chooseImage()
    await click('Use this photo')
    expect(text(env.root)).toContain(t('Measurement outside this model profile'))
    expect(text(env.root)).not.toContain(t('Try a clearer photo'))
    expect(text(env.root)).toContain(t('Use my usual size instead'))
    expect(text(env.root)).toContain(t('Retake photo'))
    expect(text(env.root)).not.toContain('Select EU')
  })

  it('does not offer a generic fitting flow for a product without a complete profile', async () => {
    vi.spyOn(api, 'product').mockResolvedValue({ ...fitProduct, fitSupported: false })
    await mount(productComponent, '/products/fit-product')
    expect(text(env.root)).toContain(t('This shoe model does not have a supported fit profile yet.'))
    expect(find(env.root, target => target.tag === 'button' && text(target) === t('Find my size'))).toBeUndefined()
  })
})
