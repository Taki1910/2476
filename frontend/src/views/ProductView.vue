<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { api, ApiError, type PickupBranch, type ProductDetail, type SizeOption, type Variant } from '../api'
import { addToCart, cart, cartCount } from '../cart'
import { displayCategory, errorCopy, formatPromotionBadge, formatVnd, previewDiscountedAmount } from '../format'
import { messageLabel, t } from '../i18n'
import { handleProductImageError, PRODUCT_IMAGE_PLACEHOLDER, productAlt, productDetailImage, productListingImage } from '../product-media'
import { evidenceHighlights, evidenceValueLabel, productPositioning } from '../product-evidence'
import { buildPresetAdvice, resolveColorMediaIndex, wearFeelHighlights, type StylePresetId } from '../product-lookbook'
import FitAssistant from '../components/FitAssistant.vue'
import ProductPresentationSummary from '../components/ProductPresentationSummary.vue'
import { comparisonIds, toggleComparison } from '../comparison'

const route = useRoute()
const router = useRouter()
const product = ref<ProductDetail>()
const selected = ref<Variant>()
const selectedColor = ref('')
const requestedSize = ref('')
const loading = ref(true)
const branches = ref<PickupBranch[]>()
const branchError = ref(false)
const branchRetry = ref(0)

watch([selected, loading, branchRetry], async ([variant, busy], _, onCleanup) => {
  branches.value = undefined
  branchError.value = false
  if (busy || !variant || !product.value) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const result = await api.pickupBranches(product.value.id, variant.id, controller.signal)
    if (!controller.signal.aborted) branches.value = result
  } catch {
    if (!controller.signal.aborted) branchError.value = true
  }
})
const error = ref('')
const notFound = ref(false)
const cartMessage = ref<{ name: string; quantity: number } | null>(null)
const cartError = ref('')
const fitNotice = ref('')
const added = ref(false)
const selectedMediaIndex = ref(0)
const mainImageUnavailable = ref(false)
const comparisonMessage = ref('')
const activeStylePreset = ref<StylePresetId>('CASUAL_STREET')
const selectionHeading = ref<HTMLHeadingElement>()
const optionRecoveryEl = ref<HTMLDivElement>()
const fitNoticeEl = ref<HTMLParagraphElement>()
const fitGuide = ref<HTMLDetailsElement>()
const fitGuideSummary = ref<HTMLElement>()
const fitStudioSection = ref<HTMLElement>()
const fitAssistant = ref<InstanceType<typeof FitAssistant>>()
const stylingEntry = ref<HTMLButtonElement>()
const selectionPanel = ref<HTMLElement>()
const selectionInView = ref(false)
let addTimer: ReturnType<typeof setTimeout> | undefined
let toastTimer: ReturnType<typeof setTimeout> | undefined
let selectionObserver: IntersectionObserver | undefined
let loadVersion = 0

const productPrice = computed(() => {
  if (!product.value) return { label: t('Price'), value: '' }
  const pricing = product.value.pricing
  return pricing.state === 'RANGE'
    ? { label: t('Price range'), value: `${formatVnd(pricing.minimumAmount)} – ${formatVnd(pricing.maximumAmount)}` }
    : { label: t('Price'), value: formatVnd(pricing.minimumAmount) }
})
const activePromo = computed(() => product.value?.activePromotion ?? null)
const baseDisplayAmount = computed(() => selected.value?.amount ?? product.value?.pricing.minimumAmount ?? 0)
const discountedDisplayAmount = computed(() => previewDiscountedAmount(baseDisplayAmount.value, activePromo.value))
const showDiscountPreview = computed(() => !!activePromo.value && discountedDisplayAmount.value < baseDisplayAmount.value
  && (!!selected.value || product.value?.pricing.state === 'SINGLE'))
const selectedMedia = computed(() => product.value?.media[selectedMediaIndex.value])
const mainImageSource = computed(() => mainImageUnavailable.value ? PRODUCT_IMAGE_PLACEHOLDER : selectedMedia.value?.url ?? PRODUCT_IMAGE_PLACEHOLDER)
const mainImageAlt = computed(() => !selectedMedia.value || mainImageUnavailable.value
  ? t('No product image available')
  : productAlt(product.value?.name ?? '', selectedMedia.value.alt))
const selectedColorOption = computed(() => product.value?.options.find(option => option.color === selectedColor.value))
const requestedOption = computed(() => selectedColorOption.value?.sizes.find(option => option.size === requestedSize.value))
const productTaxonomy = computed(() => [displayCategory(product.value?.category), product.value?.collection]
  .filter((value): value is string => Boolean(value)).map(value => t(value)).join(' · '))
const productEvidence = computed(() => {
  const statement = productPositioning(product.value?.evidence)
  return statement ? t(statement) : evidenceHighlights(product.value?.evidence).map(value => t(value)).join(' · ')
})
const fitSummary = computed(() => product.value?.fitSummary
  ? `${fitTendencyLabel(product.value.fitSummary.fitTendency)} · ${widthProfileLabel(product.value.fitSummary.widthProfile)}`
  : '')
const wearFeel = computed(() => product.value ? wearFeelHighlights(product.value) : [])
const stylePresets = computed(() => product.value ? buildPresetAdvice(product.value, selectedColor.value) : [])
const currentStylePreset = computed(() => stylePresets.value.find(item => item.id === activeStylePreset.value) ?? stylePresets.value[0])
const catalogDestination = computed(() => {
  const query = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  if (query) return { path: '/', query: { q: query }, hash: '#catalog-heading' }
  if (route.query.view === 'all') return { path: '/', query: { view: 'all' }, hash: '#catalog-heading' }
  return { path: '/', query: { view: 'all' }, hash: '#catalog-heading' }
})
const backLabel = computed(() => typeof route.query.q === 'string' && route.query.q.trim() ? 'Back to results' : 'All products')

function fitTendencyLabel(value: NonNullable<ProductDetail['fitGuidance']>['fitTendency']) {
  return t(value === 'RUNS_SMALL' ? 'Runs small' : value === 'RUNS_LARGE' ? 'Runs large' : 'True to size')
}

function widthProfileLabel(value: NonNullable<ProductDetail['fitGuidance']>['widthProfile']) {
  return t(value === 'NARROW' ? 'Narrow' : value === 'WIDE' ? 'Wide' : 'Regular')
}

async function loadProduct() {
  const version = ++loadVersion
  const productId = String(route.params.id)
  loading.value = true; error.value = ''; notFound.value = false; cartMessage.value = null; cartError.value = ''; fitNotice.value = ''
  try {
    const result = await api.product(productId)
    if (version !== loadVersion) return
    product.value = result
    selectedMediaIndex.value = 0
    mainImageUnavailable.value = false
    applyRouteVariant()
  } catch (reason) {
    if (version !== loadVersion) return
    if (reason instanceof ApiError && reason.status === 404) notFound.value = true
    else error.value = errorCopy(reason)
  } finally { if (version === loadVersion) loading.value = false }
}

function applyRouteVariant() {
  const variantParam = route.query.variant
  const sizeParam = typeof route.query.size === 'string' ? route.query.size.trim() : ''
  if (variantParam !== undefined && variantParam !== null && variantParam !== '') {
    const intended = product.value?.variants.find(variant => variant.id === variantParam)
    selectedColor.value = intended?.color ?? ''
    requestedSize.value = intended?.size ?? ''
    selected.value = intended?.availability === 'AVAILABLE' ? intended : undefined
  } else if (sizeParam) {
    const matchedOption = product.value?.options.find(option => option.sizes.some(size => size.size === sizeParam && size.availability === 'AVAILABLE'))
      ?? product.value?.options.find(option => option.sizes.some(size => size.availability === 'AVAILABLE'))
      ?? product.value?.options[0]
    const matchedSize = matchedOption?.sizes.find(size => size.size === sizeParam)
    selectedColor.value = matchedOption?.color ?? ''
    selectedMediaIndex.value = selectedColor.value ? resolveColorMediaIndex(product.value?.media ?? [], selectedColor.value) : 0
    requestedSize.value = matchedSize ? sizeParam : ''
    resolve(matchedSize)
  } else {
    const defaultOption = product.value?.options.find(option => option.sizes.some(size => size.availability === 'AVAILABLE'))
      ?? product.value?.options[0]
    selectedColor.value = defaultOption?.color ?? ''
    requestedSize.value = ''
    selected.value = undefined
  }
  resetSelectionFeedback()
}

const COLOR_SWATCHES: Record<string, string> = {
  white: '#fffdf8', chalk: '#f3efe6', cream: '#efe7d6', ivory: '#f4efe2', natural: '#e8e0cf',
  beige: '#d9ccb8', sand: '#d6c3a5', stone: '#c8c2b8', gum: '#b48758',
  black: '#191915', ink: '#1d222b', charcoal: '#3a3b3c', grey: '#8c8a84', gray: '#8c8a84', silver: '#bfc2c7',
  navy: '#1e3050', blue: '#2e5c9a', red: '#b8292f', burgundy: '#6e1f2d', pink: '#e94770', orange: '#d8662c',
  olive: '#5c6642', moss: '#556146', green: '#266343', lime: '#8db63c', brown: '#6c4932', tan: '#b98b5b',
}
function resolveSwatchHex(segment: string): string | undefined {
  const clean = segment.trim().toLowerCase()
  if (!clean) return undefined
  if (COLOR_SWATCHES[clean]) return COLOR_SWATCHES[clean]
  for (const word of clean.split(/\s+/)) {
    if (COLOR_SWATCHES[word]) return COLOR_SWATCHES[word]
  }
  return undefined
}
function colorSwatchStyle(color: string) {
  const resolved = [...new Set(color.split('/').map(resolveSwatchHex).filter((hex): hex is string => Boolean(hex)))]
  if (resolved.length >= 2) return { background: `linear-gradient(135deg, ${resolved[0]} 50%, ${resolved[1]} 50%)` }
  if (resolved.length === 1) return { backgroundColor: resolved[0] }
  return undefined
}

async function openFitGuide() {
  if (!fitGuide.value) return
  fitGuide.value.open = true
  await nextTick()
  fitGuideSummary.value?.focus()
}

function resetSelectionFeedback() {
  cartMessage.value = null; cartError.value = ''; fitNotice.value = ''
}

function focusSelection() { selectionHeading.value?.focus() }
function handleMainImageError() { mainImageUnavailable.value = true }
function selectMedia(index: number) { selectedMediaIndex.value = index; mainImageUnavailable.value = false }

function resolve(option: SizeOption | undefined) {
  selected.value = option?.availability === 'AVAILABLE' && option.variantId
    ? product.value?.variants.find(variant => variant.id === option.variantId)
    : undefined
}

function chooseColor(color: string) {
  selectedColor.value = color
  selected.value = undefined
  selectedMediaIndex.value = resolveColorMediaIndex(product.value?.media ?? [], color)
  mainImageUnavailable.value = false
  resetSelectionFeedback()
  resolve(product.value?.options.find(option => option.color === color)?.sizes
    .find(option => option.size === requestedSize.value))
}

function jumpToFittingStudio() {
  fitAssistant.value?.open?.()
  void nextTick(() => {
    fitStudioSection.value?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
  })
}

function chooseSize(option: SizeOption) {
  requestedSize.value = option.size
  resetSelectionFeedback()
  resolve(option)
}

function scrollToSelection() {
  void nextTick(() => {
    selectionHeading.value?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
    selectionHeading.value?.focus({ preventScroll: true })
  })
}

function syncSelectionVisibility() {
  const el = selectionPanel.value
  if (!el || typeof el.getBoundingClientRect !== 'function' || typeof window === 'undefined' || !window.innerHeight) {
    selectionInView.value = false
    return
  }
  const rect = el.getBoundingClientRect()
  selectionInView.value = rect.height > 0 && rect.bottom > 0 && rect.top < window.innerHeight
}

function selectFitSize(size: string) {
  if (!product.value) return
  requestedSize.value = size
  resolve(selectedColorOption.value?.sizes.find(option => option.size === size))
  fitNotice.value = selected.value || !selectedColor.value ? '' : 'Recommended size is unavailable in the selected color.'
  if (fitNotice.value) {
    void nextTick(() => (optionRecoveryEl.value ?? fitNoticeEl.value ?? selectionHeading.value)
      ?.scrollIntoView?.({ behavior: 'smooth', block: 'center' }))
  } else if (selected.value) {
    scrollToSelection()
  }
}

function selectFitColor(color: string, size?: string) {
  if (size) requestedSize.value = size
  chooseColor(color)
  if (selected.value) scrollToSelection()
}

function add() {
  if (added.value || !selected.value || !product.value || selected.value.availability !== 'AVAILABLE') return false
  cartMessage.value = null; cartError.value = ''
  try {
    const result = addToCart({
      productId: product.value.id, productName: product.value.name, variantId: selected.value.id,
      sku: selected.value.sku, size: selected.value.size, color: selected.value.color,
      image: product.value.media[0]?.url ?? null,
      amount: selected.value.amount,
      ...(showDiscountPreview.value ? { previewDiscountedAmount: discountedDisplayAmount.value } : {}),
      currency: 'VND',
    })
    if (result === 'added') {
      cartMessage.value = { name: product.value.name, quantity: cartCount.value }
      added.value = true
      clearTimeout(addTimer); clearTimeout(toastTimer)
      addTimer = setTimeout(() => { added.value = false }, 700)
      toastTimer = setTimeout(() => { cartMessage.value = null }, 3500)
    }
    cartError.value = result === 'checkout-pending' ? 'Resolve your previous checkout in the cart before making changes.'
      : result === 'max-lines' ? 'Your cart can contain up to 50 size/color selections.'
      : result === 'max-quantity' ? 'Your cart already has the maximum quantity.' : ''
    return result === 'added'
  } catch (reason) { cartError.value = errorCopy(reason); return false }
}

function buyNow() {
  if (add()) void router.push('/cart')
}

function compareProduct() {
  const result = toggleComparison(product.value!.id)
  comparisonMessage.value = result === 'limit' ? 'You can compare up to three products.' : ''
}

watch(() => route.params.id, loadProduct)
watch([() => route.query.variant, () => route.query.size], applyRouteVariant)
watch(selectionPanel, el => {
  selectionObserver?.disconnect()
  selectionObserver = undefined
  syncSelectionVisibility()
  if (!el || typeof IntersectionObserver === 'undefined') return
  selectionObserver = new IntersectionObserver(entries => {
    selectionInView.value = entries.some(entry => entry.isIntersecting)
  }, { threshold: 0 })
  selectionObserver.observe(el)
}, { flush: 'post' })
onMounted(() => {
  void loadProduct()
  if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
    window.addEventListener('scroll', syncSelectionVisibility, { passive: true })
    window.addEventListener('resize', syncSelectionVisibility, { passive: true })
  }
})
onBeforeUnmount(() => {
  ++loadVersion; clearTimeout(addTimer); clearTimeout(toastTimer)
  selectionObserver?.disconnect()
  selectionObserver = undefined
  if (typeof window !== 'undefined' && typeof window.removeEventListener === 'function') {
    window.removeEventListener('scroll', syncSelectionVisibility)
    window.removeEventListener('resize', syncSelectionVisibility)
  }
})
</script>

<template>
  <div class="product-page">
    <RouterLink class="back-link" :to="catalogDestination"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M19 12H5m6 6-6-6 6-6" /></svg>{{ t(backLabel) }}</RouterLink>

    <div v-if="loading" class="detail-loading" role="status" aria-live="polite" :aria-label="t('Loading…')"><div class="skeleton-block"></div><div class="skeleton-lines"><span></span><span></span><span></span></div></div>
    <section v-else-if="notFound" class="centered-state"><p class="state-code">404</p><h1>{{ t('Product not found') }}</h1><p>{{ t('It may be unpublished or no longer available in the storefront.') }}</p><RouterLink class="text-button" to="/">{{ t('Return to products') }}</RouterLink></section>
    <section v-else-if="error" class="inline-state" role="alert"><h1>{{ t('Couldn’t load this product') }}</h1><p>{{ messageLabel(error) }}</p><button class="text-button" type="button" @click="loadProduct">{{ t('Try again') }}</button></section>

    <template v-else-if="product">
      <section class="product-decision">
        <div class="product-media-region">
          <figure class="product-detail-figure">
            <div class="product-detail-image"><picture><source v-if="productDetailImage(mainImageSource) !== mainImageSource" :srcset="productDetailImage(mainImageSource)" media="(min-width: 641px)" type="image/webp" /><source v-if="productListingImage(mainImageSource) !== mainImageSource" :srcset="productListingImage(mainImageSource)" media="(max-width: 640px)" type="image/webp" /><img :src="productDetailImage(mainImageSource)" :alt="mainImageAlt" width="1456" height="1092" fetchpriority="high" @error="handleMainImageError" /></picture></div>
            <figcaption>{{ t('Illustrative product view. Your color and size selection below is what applies to the cart.') }}</figcaption>
          </figure>
          <div v-if="product.media.length > 1" class="product-media-picker" role="group" :aria-label="t('Product images')">
            <button v-for="(media, index) in product.media" :key="`${media.position}-${media.url}`" type="button" class="product-media-option" :class="{ selected: selectedMediaIndex === index }" :aria-label="t('Show image {position} of {total}', { position: index + 1, total: product.media.length })" :aria-pressed="selectedMediaIndex === index" @click="selectMedia(index)"><img :src="productListingImage(media.url)" alt="" width="160" height="120" loading="lazy" @error="handleProductImageError" /></button>
          </div>
        </div>
        <div class="product-decision-panel">
          <header class="product-identity">
            <h1>{{ product.name }}</h1>
            <p v-if="productTaxonomy" class="product-taxonomy">{{ productTaxonomy }}</p>
            <div class="public-price" aria-live="polite">
              <template v-if="showDiscountPreview && activePromo">
                <strong>{{ formatVnd(discountedDisplayAmount) }}</strong>
                <s class="price-original">{{ formatVnd(baseDisplayAmount) }}</s>
                <span class="product-promo-pill">{{ formatPromotionBadge(activePromo) }} · {{ t(activePromo.name) }}</span>
              </template>
              <template v-else>
                <strong>{{ selected ? formatVnd(selected.amount) : productPrice.value }}</strong>
                <span v-if="selected || product.pricing.state === 'RANGE'">{{ selected ? t('Selected price') : productPrice.label }}</span>
              </template>
            </div>
            <div v-if="productEvidence" class="product-decision-evidence"><p>{{ productEvidence }}</p></div>
          </header>

          <section class="selection-panel" aria-labelledby="variant-heading">
            <h2 id="variant-heading" ref="selectionHeading" tabindex="-1" class="sr-only">{{ t('Choose a color and size') }}</h2>
            <p v-if="fitSummary" class="product-size-evidence"><span>{{ t('Fit') }}</span> <strong>{{ fitSummary }}</strong></p>
            <p v-if="product.fitSupported === false" class="product-size-evidence">{{ t('This shoe model does not have a supported fit profile yet.') }}</p>
            <div v-if="!product.options.length" class="inline-state"><h3>{{ t('No sizes available') }}</h3><p>{{ t('This product cannot be added to a cart right now.') }}</p></div>
            <template v-else>
              <fieldset class="color-list"><legend>{{ t('Color') }}</legend><button v-for="option in product.options" :key="option.color" type="button" class="color-option" :class="{ selected: selectedColor === option.color }" :aria-pressed="selectedColor === option.color" @click="chooseColor(option.color)"><span class="color-swatch" :style="colorSwatchStyle(option.color)" aria-hidden="true"></span><span>{{ t(option.color) }}</span></button></fieldset>
              <fieldset v-if="selectedColorOption" class="variant-list">
                <legend class="sr-only">{{ t('Choose your size') }}</legend>
                <div class="variant-list-head">
                  <strong>{{ t('Choose your size') }}</strong>
                  <p class="size-help">
                    <template v-if="product.fitGuidance"><span>{{ t('Not sure about size?') }}</span><button class="text-button" type="button" @click="openFitGuide">{{ t('View the size and fit guide') }}</button></template>
                    <button v-if="product.fitSupported !== false" class="text-button" type="button" @click="jumpToFittingStudio">{{ t('Find my size') }}</button>
                  </p>
                </div>
                <div class="variant-grid" :data-count="selectedColorOption.sizes.length">
                  <button v-for="option in selectedColorOption.sizes" :key="option.size" type="button" class="variant-option size-option" :class="{ selected: requestedSize === option.size, unavailable: option.availability === 'UNAVAILABLE' }" :aria-pressed="requestedSize === option.size" :aria-disabled="option.availability === 'UNAVAILABLE' ? 'true' : undefined" @click="chooseSize(option)"><span class="variant-size">{{ option.size }}</span><span class="availability" :class="option.availability.toLowerCase()">{{ t(requestedSize === option.size && option.availability === 'UNAVAILABLE' ? 'Requested · Unavailable' : requestedSize === option.size ? 'Selected' : option.availability === 'AVAILABLE' ? 'Available' : 'Unavailable') }}</span></button>
                </div>
              </fieldset>
              <div v-else class="selection-required"><strong>{{ t('Choose a color first') }}</strong><span>{{ t('Choose a color before selecting a size.') }}</span></div>
              <div v-if="requestedOption?.availability === 'UNAVAILABLE' && requestedOption.availableAlternativeColors.length" ref="optionRecoveryEl" class="option-recovery"><strong>{{ t('Available in another color:') }}</strong><div><button v-for="color in requestedOption.availableAlternativeColors" :key="color" class="text-button" type="button" @click="chooseColor(color)">{{ t('Available in {color}', { color: t(color) }) }}</button></div></div>
              <p v-if="fitNotice" ref="fitNoticeEl" class="form-error fit-selection-notice" role="alert">{{ t(fitNotice) }}</p>
            </template>

            <div class="product-add-panel">
              <div v-if="selected" class="selected-summary"><span>{{ t('Selected size') }}</span><strong>{{ t('Size') }} {{ selected.size }} · {{ t(selected.color) }}</strong></div>
              <div v-if="cartMessage" class="cart-toast" role="status" aria-live="polite"><span>{{ t('Added {name} · In cart: {quantity}', cartMessage) }}</span><RouterLink to="/cart">{{ t('View cart') }}</RouterLink></div>
              <p v-if="cartError" class="form-error" role="alert">{{ messageLabel(cartError) }}</p>
              <p v-if="cart.storageError" class="form-error" role="alert">{{ t('Browser storage is unavailable. Your cart may not survive a refresh.') }}</p>
              <div ref="selectionPanel" class="product-actions-primary">
                <button class="primary-button quote-button" type="button" :disabled="added || !selected" @click="add">{{ t(!selectedColor ? 'Choose a color first' : !selected ? requestedSize ? 'Size unavailable' : 'Choose a size to add' : added ? 'Added to cart.' : 'Add to cart') }}</button>
                <button class="secondary-button" type="button" :disabled="added || !selected" @click="buyNow">{{ t('Buy now') }}</button>
              </div>
              <div class="purchase-assurance">
                <p>{{ t('Review final price and availability in your cart, where you can choose pickup or delivery.') }}</p>
                <ul class="purchase-assurance-list">
                  <li>{{ t('Free in-store pickup (0 ₫)') }}</li>
                  <li>{{ t('Verified VNPAY payment & instant stock hold') }}</li>
                  <li>{{ t('Cancel & full refund before dispatch or pickup') }}</li>
                </ul>
              </div>
              <div v-if="wearFeel.length" class="product-feel-strip" :aria-label="t('Wearing feel & build')">
                <span class="product-feel-label">{{ t('Wearing feel & build') }}</span>
                <ul><li v-for="note in wearFeel" :key="note">{{ note }}</li></ul>
              </div>
              <section class="branch-stock" aria-labelledby="pickup-heading">
                <strong id="pickup-heading">{{ t('Pickup by branch') }}</strong>
                <div aria-live="polite">
                  <template v-if="!selected">{{ t('Select a size to check branch availability.') }}</template>
                  <template v-else-if="branchError">
                    {{ t('Could not check branch availability.') }}
                    <button class="text-button" type="button" @click="branchRetry++">{{ t('Try again') }}</button>
                  </template>
                  <template v-else-if="!branches">{{ t('Checking branches…') }}</template>
                  <template v-else-if="!branches.length">{{ t('No pickup branches found.') }}</template>
                  <ul v-else>
                    <li v-for="branch in branches" :key="branch.branchId">
                      <div><strong>{{ branch.name }}</strong><b>{{ t(branch.available ? 'Available' : 'Sold out') }}</b></div>
                      {{ t(branch.openNow ? 'Open now' : 'Closed now') }} · {{ t('Daily {start}–{end} (Vietnam time)', { start: branch.opensAt, end: branch.closesAt }) }}
                      <div v-if="branch.preparationMinutes">{{ t('Estimated preparation: {min}–{max} min', branch.preparationMinutes) }}</div>
                    </li>
                  </ul>
                </div>
              </section>
              <div class="product-utility-links">
                <button class="comparison-product-button text-button" type="button" :aria-pressed="comparisonIds.includes(product.id)" @click="compareProduct">{{ t(comparisonIds.includes(product.id) ? 'Remove from comparison' : 'Compare') }}</button>
                <RouterLink class="text-button" to="/cart">{{ t('View cart') }}</RouterLink>
              </div>
              <p v-if="comparisonMessage" class="comparison-limit-message" role="status">{{ t(comparisonMessage) }}</p>
            </div>
          </section>
        </div>
      </section>

      <ProductPresentationSummary :presentation="product.presentation" />

      <section v-if="stylePresets.length" class="lookbook-presets" :aria-label="t('Outfit & lookbook')">
        <div class="lookbook-head">
          <div>
            <h2>{{ t('Outfit & lookbook') }}</h2>
            <p>{{ t('Pair this shoe with') }}</p>
          </div>
          <div class="lookbook-tabs" role="group" :aria-label="t('Outfit & lookbook')">
            <button v-for="preset in stylePresets" :key="preset.id" type="button" class="quick-chip" :aria-pressed="activeStylePreset === preset.id" @click="activeStylePreset = preset.id">{{ preset.label }}</button>
          </div>
        </div>
        <div v-if="currentStylePreset" class="lookbook-body">
          <div class="lookbook-swatch-board">
            <span class="lookbook-board-title">{{ t('Color and material pairing') }}</span>
            <div class="lookbook-swatch-grid">
              <div v-if="selectedColor" class="lookbook-swatch-item">
                <span class="lookbook-swatch-chip" :style="colorSwatchStyle(selectedColor)" aria-hidden="true"></span>
                <span>{{ t(selectedColor) }}</span>
              </div>
              <div v-if="product.evidence?.upperConstruction" class="lookbook-swatch-item">
                <span class="lookbook-swatch-material">{{ t(evidenceValueLabel(product.evidence.upperConstruction)) }}</span>
              </div>
              <div class="lookbook-swatch-item" aria-hidden="true">
                <span class="lookbook-swatch-chip" :style="{ backgroundColor: currentStylePreset.swatchColors[0] }"></span>
                <span class="lookbook-swatch-chip" :style="{ backgroundColor: currentStylePreset.swatchColors[1] }"></span>
              </div>
            </div>
          </div>
          <div class="lookbook-copy">
            <div class="lookbook-title-row">
              <strong>{{ currentStylePreset.outfitSummary }}</strong>
              <span class="compatibility-badge" :data-level="currentStylePreset.compatibility">{{ t(currentStylePreset.compatibility === 'HIGH' ? 'Great match' : 'Works with care') }}</span>
            </div>
            <p>{{ currentStylePreset.reason }}</p>
            <small>{{ currentStylePreset.socksAndHemTip }}</small>
          </div>
        </div>
        <div v-if="fitAssistant?.stylingAvailable">
          <button ref="stylingEntry" class="text-button lookbook-photo-entry" type="button" aria-controls="product-fit-assistant" :aria-expanded="fitAssistant.stylingOpen" @click="fitAssistant.openStyling(stylingEntry)">{{ t('Check outfit with photo (AI)') }}</button>
        </div>
      </section>

      <div id="product-fit-assistant" ref="fitStudioSection">
        <FitAssistant :key="product.id" ref="fitAssistant" :product-id="product.id" :fit-supported="product.fitSupported" :fit-guidance="product.fitGuidance" :selected-color="selectedColor || undefined" :variants="product.variants" :style-presets="stylePresets" @select-size="selectFitSize" @select-color="selectFitColor" @choose-size="focusSelection" />
      </div>

      <details v-if="product.fitGuidance" id="size-and-fit" ref="fitGuide" class="product-fit-evidence">
        <summary ref="fitGuideSummary">{{ t('Size and fit guide') }}</summary>
        <div class="product-fit-evidence-body">
          <dl class="product-fit-profile">
            <div><dt>{{ t('Sizing system') }}</dt><dd>{{ product.fitGuidance.sizeSystem }}</dd></div>
            <div><dt>{{ t('Fit tendency') }}</dt><dd>{{ fitTendencyLabel(product.fitGuidance.fitTendency) }}</dd></div>
            <div><dt>{{ t('Width profile') }}</dt><dd>{{ widthProfileLabel(product.fitGuidance.widthProfile) }}</dd></div>
          </dl>
          <div class="product-fit-table">
            <table>
              <thead><tr><th scope="col">{{ t('Size') }}</th><th scope="col">{{ t('Foot length') }}</th><th scope="col">{{ t('Foot width') }}</th></tr></thead>
              <tbody><tr v-for="range in product.fitGuidance.ranges" :key="range.size"><th scope="row">{{ range.size }}</th><td>{{ (range.minimumFootLengthMm / 10).toFixed(1) }}–{{ (range.maximumFootLengthMm / 10).toFixed(1) }} cm ({{ range.minimumFootLengthMm }}–{{ range.maximumFootLengthMm }} mm)</td><td>{{ (range.minimumFootWidthMm / 10).toFixed(1) }}–{{ (range.maximumFootWidthMm / 10).toFixed(1) }} cm ({{ range.minimumFootWidthMm }}–{{ range.maximumFootWidthMm }} mm)</td></tr></tbody>
            </table>
          </div>
          <p class="fit-evidence-disclaimer">{{ t('These measurements are sizing guidance, not a guarantee of fit.') }}</p>
        </div>
      </details>

      <div v-if="product.options.length" class="mobile-purchase-bar" :hidden="selectionInView || undefined" :aria-hidden="selectionInView ? 'true' : undefined">
        <div class="mobile-purchase-summary">
          <strong>
            <template v-if="selected && showDiscountPreview">{{ formatVnd(discountedDisplayAmount) }} <s class="price-original">{{ formatVnd(selected.amount) }}</s></template>
            <template v-else>{{ selected ? formatVnd(selected.amount) : t('Choose a size first') }}</template>
          </strong>
          <span>{{ selected ? `EU ${selected.size} · ${t(selected.color)}` : t('Choose a color and size to continue.') }}</span>
          <p v-if="cartError" class="form-error" role="alert">{{ messageLabel(cartError) }}</p>
          <p v-if="cart.storageError" class="form-error" role="alert">{{ t('Browser storage is unavailable. Your cart may not survive a refresh.') }}</p>
        </div>
        <button class="primary-button mobile-purchase-action" type="button" :disabled="added" @click="selected ? add() : scrollToSelection()">{{ t(selected ? added ? 'Added to cart.' : 'Add to cart' : 'Choose a size') }}</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.branch-stock { margin-top: 1rem; font-size: .875rem; line-height: 1.5; overflow-wrap: anywhere; }
.branch-stock ul { margin: 0; padding: 0; list-style: none; }
.branch-stock li { margin-top: .5rem; padding-top: .5rem; border-top: 1px solid var(--line); color: var(--muted-readable); }
.branch-stock li > div:first-child { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 0 .5rem; color: var(--ink); }
</style>
