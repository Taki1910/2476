<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watchEffect } from 'vue'
import { RouterLink } from 'vue-router'
import { api, ApiError, type FitAnalysis, type ProductFitGuidance, type StylingCheckResult, type Variant } from '../api'
import { errorCopy, formatVnd } from '../format'
import { locale, messageLabel, t } from '../i18n'
import type { StylePresetAdvice, StylePresetId } from '../product-lookbook'

const props = defineProps<{ productId: string; fitSupported?: boolean; fitGuidance?: ProductFitGuidance | null; selectedColor?: string; variants: Variant[]; stylePresets?: StylePresetAdvice[] }>()
const emit = defineEmits<{ 'select-size': [size: string]; 'select-color': [color: string, size?: string]; 'choose-size': [] }>()

type Step = 'closed' | 'choose' | 'quick' | 'quick-result' | 'photo' | 'check' | 'analyzing' | 'result' | 'styling' | 'styling-analyzing' | 'styling-result'
type Perception = 'TIGHT' | 'ABOUT_RIGHT' | 'LOOSE'
type FootShape = 'STANDARD' | 'WIDE_HIGH'
const perceptionOptions: Perception[] = ['TIGHT', 'ABOUT_RIGHT', 'LOOSE']
const footShapeOptions: FootShape[] = ['STANDARD', 'WIDE_HIGH']
const step = ref<Step>('closed')
const usualSize = ref('')
const perception = ref<Perception>()
const footShape = ref<FootShape>('STANDARD')
const file = ref<File>()
const preview = ref('')
const result = ref<FitAnalysis>()
const photoResultReady = computed(() => step.value === 'result' && result.value?.status === 'SUCCESS')
const isOutOfRange = computed(() => !error.value && result.value?.status === 'RETAKE' && result.value?.retakeReason === 'FIT_PROFILE_OUT_OF_RANGE')
const stylingResult = ref<StylingCheckResult>()
const error = ref('')
const waitPresetId = ref<StylePresetId>()
const slideshowPlaying = ref(false)
const slideshowCard = ref<HTMLElement>()
const waitLooks = {
  CASUAL_STREET: {
    label: 'Jeans', image: '/products/outfit-denim-posed.jpg',
    alt: 'White T-shirt, straight blue jeans and cream canvas sneakers',
    tip: 'Pair a white tee with straight jeans and light sneakers.',
  },
  WORK_SMART: {
    label: 'Chinos', image: '/products/outfit-chinos-posed.jpg',
    alt: 'Light blue shirt, beige chinos and cream low-top sneakers',
    tip: 'Pair a light blue shirt with beige chinos and cream sneakers.',
  },
  ACTIVE_SPORT: {
    label: 'Sporty casual', image: '/products/outfit-sporty-posed.jpg',
    alt: 'Green jacket over a pale tee, dark joggers and dark fabric sneakers',
    tip: 'Layer a light jacket over a tee with dark joggers for an everyday look.',
  },
}
const waitPreset = computed(() => props.stylePresets?.find(preset => preset.id === waitPresetId.value))
const stylingOpen = computed(() => step.value.startsWith('styling'))
const stylingSizeLabel = computed(() => props.fitSupported === false ? 'Choose a size' : 'Use my usual size instead')
const stylingReady = computed(() => stylingResult.value?.status === 'ANALYZED')
const stylingWaiting = computed(() => !stylingResult.value && !error.value)
let analysisVersion = 0
let fitUpload: AbortController | undefined
let stylingUpload: AbortController | undefined
let availabilityRequest: AbortController | undefined
let stylingTrigger: HTMLElement | undefined
const stylingAvailable = ref(false)
const maxStylingImageBytes = 2 * 1024 * 1024
const entryButton = ref<HTMLButtonElement>()
const panelHeading = ref<HTMLElement>()
const stepHeading = ref<HTMLElement>()

watchEffect(onCleanup => {
  const card = slideshowCard.value
  const presets = props.stylePresets
  if (!slideshowPlaying.value || !card || !presets || presets.length < 2) return

  let visible = typeof IntersectionObserver === 'undefined'
  const observer = typeof IntersectionObserver === 'undefined' ? undefined : new IntersectionObserver(([entry]) => { visible = entry.isIntersecting })
  observer?.observe(card)
  const timer = setInterval(() => {
    if (!visible || document.hidden) return
    const index = presets.findIndex(preset => preset.id === waitPresetId.value)
    waitPresetId.value = presets[(index + 1) % presets.length].id
  }, 3000)
  onCleanup(() => { clearInterval(timer); observer?.disconnect() })
})

function selectWaitPreset(id: StylePresetId) {
  slideshowPlaying.value = false
  waitPresetId.value = id
}

const productSizes = computed(() => [...new Set(props.variants.map(variant => variant.size))]
  .sort((left, right) => left.localeCompare(right, undefined, { numeric: true })))
const quickAvailableColors = computed(() => [...new Set(props.variants
  .filter(variant => variant.size === usualSize.value && variant.availability === 'AVAILABLE')
  .map(variant => variant.color))])
const quickProductAvailable = computed(() => quickAvailableColors.value.length > 0)
const quickSelectedColorAvailable = computed(() => !props.selectedColor || props.variants.some(variant => variant.size === usualSize.value
  && variant.color === props.selectedColor && variant.availability === 'AVAILABLE'))
const quickColorActions = computed(() => props.selectedColor && quickSelectedColorAvailable.value ? [] : quickAvailableColors.value)
const selectedColorAvailable = computed(() => {
  if (!result.value || !props.selectedColor) return result.value?.selectedColorAvailable !== false
  return props.variants.some(variant => variant.size === result.value?.recommendedSize
    && variant.color === props.selectedColor && variant.availability === 'AVAILABLE')
})
const showStockWarning = computed(() => result.value?.recommendedAvailable === false || !selectedColorAvailable.value)
const wideAlternativeSize = computed(() => {
  if (footShape.value !== 'WIDE_HIGH' || !usualSize.value) return null
  const idx = productSizes.value.indexOf(usualSize.value)
  if (idx < 0 || idx + 1 >= productSizes.value.length) return null
  const candidate = productSizes.value[idx + 1]
  return props.variants.some(variant => variant.size === candidate && variant.availability === 'AVAILABLE') ? candidate : null
})

function revokePreview() { if (preview.value) URL.revokeObjectURL(preview.value); preview.value = '' }
function clearImage() {
  ++analysisVersion
  slideshowPlaying.value = false
  fitUpload?.abort()
  fitUpload = undefined
  stylingUpload?.abort()
  stylingUpload = undefined
  revokePreview()
  file.value = undefined
  result.value = undefined
  stylingResult.value = undefined
  error.value = ''
}
function clearQuick() { usualSize.value = ''; perception.value = undefined; footShape.value = 'STANDARD' }
async function focus(target: typeof panelHeading | typeof stepHeading | typeof entryButton) { await nextTick(); target.value?.focus() }
function open() {
  stylingTrigger = undefined
  clearImage(); clearQuick(); step.value = 'choose'; void focus(panelHeading)
}
onMounted(async () => {
  const request = new AbortController()
  availabilityRequest = request
  try {
    const status = await api.stylingAvailability(request.signal)
    if (!request.signal.aborted) stylingAvailable.value = status.available === true
  } catch {
    // Size and A4 guidance remain available while styling status is unknown.
  }
})
async function close() {
  const trigger = stylingTrigger
  stylingTrigger = undefined
  clearImage(); clearQuick(); step.value = 'closed'
  await nextTick()
  ;(trigger ?? entryButton.value)?.focus()
}
function startQuick() {
  clearImage()
  if (props.fitSupported === false) {
    stylingTrigger = undefined
    step.value = 'closed'; emit('choose-size'); return
  }
  step.value = 'quick'; void focus(stepHeading)
}
function startStyling() {
  if (!stylingAvailable.value) return
  clearImage(); step.value = 'styling'; void focus(stepHeading)
}
function openStyling(trigger?: HTMLElement) {
  stylingTrigger = trigger
  if (stylingOpen.value) { void focus(stepHeading); return }
  startStyling()
}
defineExpose({ stylingAvailable, stylingOpen, openStyling, open })
function chooseUsualSize(event: Event) { usualSize.value = (event.target as HTMLSelectElement).value }
function showQuickResult() { if (!usualSize.value || !perception.value) return; step.value = 'quick-result'; void focus(stepHeading) }
function startPhoto() { clearImage(); step.value = 'photo'; void focus(stepHeading) }
function resetPhoto() { clearImage(); step.value = 'photo'; void focus(stepHeading) }
function pick(event: Event) {
  const selected = (event.target as HTMLInputElement).files?.[0]
  acceptImage(selected)
  ;(event.target as HTMLInputElement).value = ''
}
function drop(event: DragEvent) {
  if (event.dataTransfer?.files.length !== 1) { error.value = 'Choose one photo at a time.'; return }
  acceptImage(event.dataTransfer.files[0])
}
function acceptImage(selected?: File) {
  if (!selected) return
  clearImage()
  if (!['image/jpeg', 'image/png'].includes(selected.type) || !selected.size || selected.size > 5 * 1024 * 1024) {
    error.value = 'Only PNG or JPEG images up to 5 MB are accepted.'; step.value = 'photo'; return
  }
  revokePreview(); file.value = selected; preview.value = URL.createObjectURL(selected); error.value = ''; step.value = 'check'; void focus(stepHeading)
}
async function analyze() {
  if (!file.value) return
  const version = ++analysisVersion
  fitUpload?.abort()
  const controller = new AbortController()
  fitUpload = controller
  step.value = 'analyzing'; error.value = ''; void focus(stepHeading)
  try {
    const analysis = await api.fitAnalysis(props.productId, file.value, props.selectedColor, controller.signal)
    if (controller.signal.aborted || version !== analysisVersion || step.value !== 'analyzing') return
    result.value = analysis; step.value = 'result'
  }
  catch (reason) {
    if (controller.signal.aborted || version !== analysisVersion || step.value !== 'analyzing') return
    error.value = reason instanceof ApiError ? messageLabel(errorCopy(reason)) : t('The image could not be used.'); step.value = 'result'
  } finally {
    if (fitUpload === controller) fitUpload = undefined
  }
  void focus(stepHeading)
}
async function compressOutfitImage(selected: File): Promise<File> {
  const bitmap = await createImageBitmap(selected)
  const canvas = document.createElement('canvas')
  try {
    const maxEdge = 768
    const scale = Math.min(1, maxEdge / Math.max(bitmap.width, bitmap.height))
    canvas.width = Math.max(1, Math.round(bitmap.width * scale))
    canvas.height = Math.max(1, Math.round(bitmap.height * scale))
    const context = canvas.getContext('2d')
    if (!context) throw new Error('Could not prepare outfit photo')
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  } finally {
    bitmap.close()
  }
  const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.82))
  if (!blob?.size || blob.size > maxStylingImageBytes) throw new Error('Could not encode outfit photo')
  return new File([blob], 'outfit.jpg', { type: 'image/jpeg' })
}
function pickOutfitPhoto(event: Event) {
  const selected = (event.target as HTMLInputElement).files?.[0]
  ;(event.target as HTMLInputElement).value = ''
  if (!selected) return
  clearImage()
  if (!['image/jpeg', 'image/png'].includes(selected.type) || !selected.size || selected.size > maxStylingImageBytes) {
    error.value = 'Only PNG or JPEG images up to 2 MB are accepted.'; return
  }
  file.value = selected
  preview.value = URL.createObjectURL(selected)
}
async function submitOutfitPhoto() {
  if (step.value !== 'styling' || !file.value) return
  for (const name of ['styling.total', 'styling.prepare', 'styling.request']) performance.clearMeasures(name)
  const started = performance.now()
  const controller = new AbortController()
  stylingUpload = controller
  const { signal } = controller
  let requestStarted: number | undefined
  const activePreset = props.stylePresets?.find(preset => preset.id === 'ACTIVE_SPORT' && preset.compatibility === 'HIGH')
  waitPresetId.value = (activePreset ?? props.stylePresets?.[0])?.id
  slideshowPlaying.value = !globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  step.value = 'styling-analyzing'; error.value = ''; void focus(stepHeading)
  try {
    const payload = await compressOutfitImage(file.value)
    signal.throwIfAborted()
    requestStarted = performance.now()
    const response = await api.stylingCheck(props.productId, payload, locale.value === 'en' ? 'en' : 'vi', signal)
    if (signal.aborted) return
    stylingResult.value = response
  } catch (reason) {
    if (signal.aborted) return
    error.value = reason instanceof ApiError && reason.code === 'STYLING_RATE_LIMITED'
      ? t('Too many outfit photo requests. Try again shortly.')
      : reason instanceof ApiError ? messageLabel(errorCopy(reason)) : t('The image could not be used.')
  } finally {
    if (stylingUpload === controller) {
      stylingUpload = undefined
      slideshowPlaying.value = false
      file.value = undefined
      revokePreview()
    }
  }
  await nextTick()
  if (signal.aborted) return
  const finished = performance.now()
  performance.measure('styling.total', { start: started, end: finished })
  if (requestStarted !== undefined) {
    performance.measure('styling.prepare', { start: started, end: requestStarted })
    performance.measure('styling.request', { start: requestStarted, end: finished })
  }
}
function showStylingResult() { step.value = 'styling-result'; void focus(stepHeading) }
function reasonLabel(reason?: string) {
  return t(({ REFERENCE_NOT_FOUND: 'Reference sheet not found', REFERENCE_CLIPPED: 'Reference sheet is clipped', EXCESSIVE_PERSPECTIVE: 'The camera angle is too distorted', IMAGE_TOO_BLURRY: 'The image is too blurry', FOOT_NOT_FOUND: 'A whole foot was not found', FOOT_PARTIAL: 'The foot is too close to the sheet edge', IMPLAUSIBLE_MEASUREMENT: 'The measured geometry is not plausible', ANALYSIS_INSUFFICIENT: 'The image quality is not sufficient', FIT_PROFILE_OUT_OF_RANGE: 'Measurement outside this model profile' } as Record<string, string>)[reason ?? ''] ?? 'The image could not be used.')
}
function explanationLabel(explanation?: string) {
  return t(({ FIT_TENDENCY_SMALL: 'This model runs small. Its product-specific ranges already account for that.', FIT_TENDENCY_LARGE: 'This model runs large. Its product-specific ranges already account for that.', FIT_TENDENCY_TRUE: 'This model uses its product-specific length and width ranges.' } as Record<string, string>)[explanation ?? ''] ?? '')
}
function warningLabel(warning?: string) {
  return t(warning === 'WIDTH_SIZE_UP' ? 'Width moved the recommendation up one size.' : 'The measured width may not match this model well.')
}
function fitTendencyLabel() {
  const value = props.fitGuidance?.fitTendency
  return t(value === 'RUNS_SMALL' ? 'Runs small' : value === 'RUNS_LARGE' ? 'Runs large' : 'True to size')
}
function widthProfileLabel() {
  const value = props.fitGuidance?.widthProfile
  return t(value === 'NARROW' ? 'Narrow' : value === 'WIDE' ? 'Wide' : 'Regular')
}
function perceptionLabel() {
  return t(perception.value === 'TIGHT' ? 'tight' : perception.value === 'LOOSE' ? 'loose' : 'about right')
}
function selectSize(size?: string) { if (size) emit('select-size', size) }
function selectColor(color: string, size = result.value?.recommendedSize ?? usualSize.value) { emit('select-color', color, size) }
function confidenceLabel(confidence?: string) { return t(confidence === 'HIGH' ? 'Good photo quality' : 'Usable photo quality') }

onBeforeUnmount(() => { availabilityRequest?.abort(); clearImage() })
</script>

<template>
  <p v-if="fitSupported === false && step === 'closed' && !stylePresets?.length" class="fit-unsupported" role="status">{{ t('This shoe model does not have a supported fit profile yet.') }}</p>
  <section v-else-if="fitSupported !== false || step !== 'closed'" class="fit-assistant" :class="{ 'is-closed': step === 'closed', 'has-photo-result': photoResultReady }" :aria-labelledby="step === 'closed' ? 'fit-heading' : 'fit-panel-heading'">
    <div class="fit-assistant-heading">
      <div>
        <h2 v-if="step === 'closed'" id="fit-heading">{{ t('Not sure about your size?') }}</h2>
        <h2 v-else id="fit-panel-heading" ref="panelHeading" tabindex="-1">{{ t(stylingOpen ? 'Check outfit with photo (AI)' : 'Find my size') }}</h2>
        <p v-if="!photoResultReady && !stylingOpen">{{ t(step === 'closed' ? 'Quick size or optional photo guidance' : 'Choose quick guidance or an A4-calibrated photo estimate.') }}</p>
      </div>
      <button v-if="step === 'closed'" ref="entryButton" class="fit-entry" type="button" @click="open"><span>{{ t('Find my size') }}</span><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14m-6-6 6 6-6 6" /></svg></button>
      <button v-else class="text-button" type="button" @click="close">{{ t('Close') }}</button>
    </div>

    <template v-if="step === 'choose'">
      <div class="fit-step-copy"><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Choose a guidance method') }}</h3><p>{{ t('Both paths keep the final size choice with you.') }}</p></div>
      <div class="fit-methods">
        <button type="button" @click="startQuick"><strong>{{ t('I know my usual size') }}</strong><span>{{ t('Use an EU size you already wear. It will not be adjusted automatically.') }}</span></button>
        <button v-if="stylingAvailable" type="button" @click="startStyling"><strong>{{ t('Check outfit with photo (AI)') }}</strong><span>{{ t('Upload an outfit photo to check color and silhouette harmony without A4 paper.') }}</span></button>
        <button type="button" @click="startPhoto"><strong>{{ t('Measure with a photo') }}</strong><span>{{ t('Use a calibrated image estimate. A fully visible A4 sheet is required.') }}</span></button>
      </div>
    </template>

    <template v-else-if="step === 'quick'">
      <div class="fit-step-copy"><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Use my usual size') }}</h3><p>{{ t('Size options come from this product only.') }}</p></div>
      <div class="fit-quick-form">
        <label for="fit-usual-size">{{ t('What EU size do you usually wear?') }}</label>
        <select id="fit-usual-size" :value="usualSize" @change="chooseUsualSize"><option value="" disabled>{{ t('Choose an EU size') }}</option><option v-for="size in productSizes" :key="size" :value="size">EU {{ size }}</option></select>
        <fieldset><legend>{{ t('How does your current footwear feel?') }}</legend><label v-for="option in perceptionOptions" :key="option"><input type="radio" name="fit-perception" :value="option" :checked="perception === option" @change="perception = option" /><span>{{ t(option === 'TIGHT' ? 'Tight' : option === 'LOOSE' ? 'Loose' : 'About right') }}</span></label></fieldset>
        <fieldset><legend>{{ t('How is your foot shape?') }}</legend><label v-for="shape in footShapeOptions" :key="shape"><input type="radio" name="fit-shape" :value="shape" :checked="footShape === shape" @change="footShape = shape" /><span>{{ t(shape === 'WIDE_HIGH' ? 'Wide foot or high instep' : 'Standard width') }}</span></label></fieldset>
        <div class="fit-actions"><button class="primary-button" type="button" :disabled="!usualSize || !perception" @click="showQuickResult">{{ t('Show my starting point') }}</button><button v-if="stylingAvailable" class="text-button" type="button" @click="startStyling">{{ t('Check outfit with photo (AI)') }}</button><button class="text-button" type="button" @click="startPhoto">{{ t('Measure with a photo') }}</button></div>
      </div>
    </template>

    <template v-else-if="step === 'quick-result'">
      <div class="fit-result fit-quick-result" aria-live="polite">
        <h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Start with EU {size}', { size: usualSize }) }}</h3>
        <dl class="fit-size-summary"><div><dt>{{ t('Your usual size') }}</dt><dd>EU {{ usualSize }}</dd></div><div><dt>{{ t('Reference starting point') }}</dt><dd>EU {{ usualSize }}</dd></div></dl>
        <p>{{ t('Your usual EU {size} feels {feeling}.', { size: usualSize, feeling: perceptionLabel() }) }}</p>
        <dl v-if="fitGuidance" class="fit-evidence"><div><dt>{{ t('Fit tendency') }}</dt><dd>{{ fitTendencyLabel() }}</dd></div><div><dt>{{ t('Width profile') }}</dt><dd>{{ widthProfileLabel() }}</dd></div></dl>
        <p v-if="wideAlternativeSize" class="fit-shape-advisory">{{ t('For wide feet or high insteps on this last, consider trying EU {size} if available for extra forefoot room.', { size: wideAlternativeSize }) }}</p>
        <p class="fit-disclaimer">{{ t('This is a starting point, not an automatic size adjustment.') }}</p>
        <div v-if="!quickProductAvailable" class="fit-stock-warning"><strong>{{ t('This size is currently unavailable.') }}</strong></div>
        <div v-else-if="!quickSelectedColorAvailable" class="fit-stock-warning"><strong>{{ t('This size is unavailable in the selected color.') }}</strong><span>{{ t('Available in another color:') }} {{ quickAvailableColors.map(color => t(color)).join(', ') }}</span></div>
        <div class="fit-actions">
          <button v-if="quickProductAvailable" class="primary-button" type="button" @click="selectSize(usualSize)">{{ t('Apply EU {size}', { size: usualSize }) }}</button>
          <button v-if="wideAlternativeSize" class="secondary-button" type="button" @click="selectSize(wideAlternativeSize)">{{ t('Apply EU {size}', { size: wideAlternativeSize }) }}</button>
          <button v-if="stylingAvailable" class="text-button" type="button" @click="startStyling">{{ t('Check outfit with photo (AI)') }}</button>
          <button class="text-button" type="button" @click="startQuick">{{ t('Change my answers') }}</button>
        </div>
        <div v-if="quickColorActions.length" class="fit-color-actions"><button v-for="color in quickColorActions" :key="color" type="button" class="text-button" @click="selectColor(color, usualSize)">{{ t('Choose {color}', { color: t(color) }) }}</button></div>
      </div>
    </template>

    <template v-else-if="step === 'styling'">
      <div class="fit-step-copy">
        <h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Outfit photo') }}</h3>
        <p>{{ t('Upload an outfit photo to check color and silhouette harmony without A4 paper.') }}</p>
      </div>
      <div class="fit-drop-zone">
        <p id="styling-upload-disclosure" class="styling-privacy-note">{{ t('When you confirm, we send the photo to a third-party AI provider to check your outfit. Keep faces and personal details out of the photo.') }}</p>
        <input id="styling-photo-input" class="fit-upload-input" type="file" accept="image/png,image/jpeg" aria-describedby="styling-upload-disclosure styling-upload-limit" @change="pickOutfitPhoto" />
        <label class="fit-upload-label" for="styling-photo-input">{{ t('Choose outfit photo') }}</label>
        <p id="styling-upload-limit">{{ t('Only PNG or JPEG images up to 2 MB are accepted.') }}</p>
      </div>
      <div v-if="preview" class="fit-preview"><img :src="preview" :alt="t('Selected outfit photo')" /></div>
      <p v-if="error" class="form-error" role="alert">{{ t(error) }}</p>
      <button class="primary-button" type="button" :disabled="!file" aria-describedby="styling-upload-disclosure" @click="submitOutfitPhoto">{{ t('Send photo for AI analysis') }}</button>
      <button class="text-button fit-method-switch" type="button" @click="startQuick">{{ t(stylingSizeLabel) }}</button>
    </template>

    <template v-else-if="step === 'styling-analyzing'">
      <div class="styling-wait-status" role="status">
        <span v-if="stylingWaiting" class="loader-mark" aria-hidden="true"></span>
        <h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ stylingWaiting ? t('Analyzing outfit…') : stylingReady ? t('Your outfit result is ready') : error || t('The outfit check did not finish.') }}</h3>
      </div>
      <div v-if="waitPreset" ref="slideshowCard" class="styling-wait-card">
        <div class="styling-wait-card-heading">
          <h4>{{ t('Outfit & lookbook') }}</h4>
          <button v-if="stylePresets && stylePresets.length > 1" class="text-button styling-slideshow-toggle" type="button" @click="slideshowPlaying = !slideshowPlaying">{{ t(slideshowPlaying ? 'Pause slideshow' : 'Play slideshow') }}</button>
        </div>
        <div class="lookbook-tabs" role="group" :aria-label="t('Outfit & lookbook')">
          <button v-for="preset in stylePresets" :key="preset.id" class="quick-chip" type="button" :aria-pressed="waitPresetId === preset.id" @focus="slideshowPlaying = false" @click="selectWaitPreset(preset.id)">{{ t(waitLooks[preset.id].label) }}</button>
        </div>
        <figure class="styling-wait-look">
          <img :key="waitPreset.id" :src="waitLooks[waitPreset.id].image" :alt="t(waitLooks[waitPreset.id].alt)" decoding="async" />
          <figcaption><p>{{ t(waitLooks[waitPreset.id].tip) }}</p><small>{{ t('Outfit illustration') }}</small></figcaption>
        </figure>
      </div>
      <div class="fit-actions">
        <button v-if="stylingReady" class="primary-button" type="button" @click="showStylingResult">{{ t('See your outfit result') }}</button>
        <button v-else-if="!stylingWaiting" class="text-button" type="button" @click="startStyling">{{ t('Try another outfit photo') }}</button>
        <button class="text-button" type="button" @click="startQuick">{{ t(stylingSizeLabel) }}</button>
      </div>
    </template>

    <template v-else-if="step === 'styling-result' && stylingResult">
      <div class="fit-result styling-result">
        <div class="lookbook-title-row">
          <h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Match level') }}</h3>
          <span class="compatibility-badge" :data-level="stylingResult.compatibilityLevel">{{ t(stylingResult.compatibilityLevel === 'HIGH' ? 'Great match' : stylingResult.compatibilityLevel === 'MEDIUM' ? 'Works with care' : 'Try another colorway or silhouette') }}</span>
        </div>
        <dl class="fit-size-summary">
          <div><dt>{{ t('Observed outfit') }}</dt><dd>{{ stylingResult.outfitObserved }}</dd></div>
          <div><dt>{{ t('Styling suggestion') }}</dt><dd>{{ stylingResult.stylingAdvice }}</dd></div>
        </dl>
        <div v-if="stylingResult.reasons.length" class="styling-reasons">
          <strong>{{ t('Why it works or clashes') }}</strong>
          <ul><li v-for="reason in stylingResult.reasons" :key="reason">{{ reason }}</li></ul>
        </div>
        <div v-if="stylingResult.alternatives.length" class="styling-alternatives">
          <strong>{{ t('Worth comparing with your outfit') }}</strong>
          <ul>
            <li v-for="alt in stylingResult.alternatives" :key="alt.id">
              <RouterLink :to="`/products/${alt.id}`">{{ alt.name }} · {{ formatVnd(alt.fromAmount) }}</RouterLink>
            </li>
          </ul>
        </div>
        <div class="fit-actions"><button class="text-button" type="button" @click="startStyling">{{ t('Try another outfit photo') }}</button><button class="text-button" type="button" @click="startQuick">{{ t(stylingSizeLabel) }}</button></div>
      </div>
    </template>

    <template v-else-if="step === 'photo'">
      <div class="fit-step-copy"><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Photo') }}</h3><p>{{ t('Show the entire A4 sheet and one whole foot inside it.') }}</p><p>{{ t('Keep the camera close to overhead, use good light, and avoid heavy shadows.') }}</p></div>
      <div class="fit-sequence" :aria-label="t('Photo, review, result')"><span class="active">{{ t('Photo') }}</span><span>{{ t('Review') }}</span><span>{{ t('Result') }}</span></div>
      <div class="fit-drop-zone" @dragover.prevent @drop.prevent="drop">
        <p>{{ t('Drop one photo here, or choose a file.') }}</p>
        <input id="fit-photo-input" class="fit-upload-input" type="file" accept="image/png,image/jpeg" capture="environment" aria-describedby="fit-upload-help" @change="pick" />
        <label class="fit-upload-label" for="fit-photo-input">{{ t('Choose or take a photo') }}</label>
        <p id="fit-upload-help">{{ t('Only PNG or JPEG images up to 5 MB are accepted.') }}</p>
        <p>{{ t('Show heel, toes and all A4 corners. Shoot from above in good light; avoid tilted views. Without a usable reference, no size can be estimated.') }}</p>
      </div>
      <p v-if="error" class="form-error" role="alert">{{ t(error) }}</p>
      <button class="text-button fit-method-switch" type="button" @click="startQuick">{{ t('Use my usual size instead') }}</button>
    </template>

    <template v-else-if="step === 'check'">
      <div class="fit-step-copy"><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Review your photo') }}</h3></div>
      <div class="fit-preview"><img :src="preview" :alt="t('Photo preview')" /></div>
      <p class="fit-check-copy">{{ t('Check that the A4 corners and the whole foot are visible before analyzing.') }}</p>
      <div class="fit-actions"><button class="primary-button" type="button" @click="analyze">{{ t('Use this photo') }}</button><button class="text-button" type="button" @click="resetPhoto">{{ t('Choose another photo') }}</button></div>
    </template>

    <template v-else-if="step === 'analyzing'">
      <div class="fit-busy" role="status" aria-live="polite"><span class="loader-mark"></span><div><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('Analyzing measurement…') }}</h3><p>{{ t('The image is used only for this request and is not saved.') }}</p></div></div>
    </template>

    <template v-else-if="step === 'result'">
      <div v-if="error || result?.status === 'RETAKE'" class="fit-result fit-retry" role="alert"><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t(isOutOfRange ? 'Measurement outside this model profile' : 'Try a clearer photo') }}</h3><p>{{ error || (isOutOfRange ? t('Your measured foot dimensions fall outside the available EU size range for this model. Choose your usual size or explore another model.') : reasonLabel(result?.retakeReason)) }}</p><div class="fit-actions"><button :class="isOutOfRange ? 'text-button' : 'primary-button'" type="button" @click="resetPhoto">{{ t('Retake photo') }}</button><button :class="isOutOfRange ? 'primary-button' : 'text-button'" type="button" @click="startQuick">{{ t('Use my usual size instead') }}</button></div></div>
      <div v-else-if="result?.status === 'UNSUPPORTED_PRODUCT'" class="fit-result" role="status"><h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">{{ t('This shoe model does not have a supported fit profile yet.') }}</h3></div>
      <div v-else-if="result" class="fit-result fit-photo-result" aria-live="polite">
        <h3 id="fit-step-heading" ref="stepHeading" tabindex="-1">
          <span>{{ t('Your suggested size') }}</span>
          <strong>EU {{ result.recommendedSize }}</strong>
        </h3>
        <dl v-if="result.footLengthMm != null || result.footWidthMm != null" class="fit-size-summary">
          <div v-if="result.footLengthMm != null"><dt>{{ t('Foot length') }}</dt><dd>{{ result.footLengthMm.toFixed(1) }} mm</dd></div>
          <div v-if="result.footWidthMm != null"><dt>{{ t('Foot width') }}</dt><dd>{{ result.footWidthMm.toFixed(1) }} mm</dd></div>
        </dl>
        <p class="fit-photo-note">{{ t('Photo-based estimate. Fit may vary.') }}</p>
        <p v-if="result.warning" class="fit-warning">{{ warningLabel(result.warning) }}</p>
        <div class="fit-actions fit-photo-actions">
          <button class="primary-button" type="button" @click="selectSize(result.recommendedSize)">{{ t('Select EU {size}', { size: result.recommendedSize ?? '' }) }}</button>
          <button v-if="result.alternativeSize" class="text-button fit-alternative" type="button" @click="selectSize(result.alternativeSize)">{{ t('Choose EU {size} instead', { size: result.alternativeSize }) }}</button>
        </div>
        <div v-if="showStockWarning" class="fit-stock-warning"><strong v-if="result.recommendedAvailable === false">{{ t('Recommended size is currently unavailable.') }}</strong><strong v-else>{{ t('Recommended size is unavailable in the selected color.') }}</strong><span v-if="result.recommendedAvailable !== false && !selectedColorAvailable">{{ t('Available in another color:') }} {{ result.availableColors.map(color => t(color)).join(', ') }}</span><span v-if="result.recommendedAvailable === false && !selectedColorAvailable">{{ t('Recommended size is unavailable in the selected color.') }}</span><div v-if="result.availableColors.length" class="fit-color-actions"><button v-for="color in result.availableColors" :key="color" type="button" class="text-button" @click="selectColor(color)">{{ t('Choose {color}', { color: t(color) }) }}</button></div></div>
        <details class="fit-photo-details">
          <summary>{{ t('About this estimate') }}</summary>
          <p v-if="result.analysisConfidence"><strong>{{ confidenceLabel(result.analysisConfidence) }}</strong></p>
          <p v-if="result.explanation">{{ explanationLabel(result.explanation) }}</p>
        </details>
      </div>
    </template>
  </section>
</template>
