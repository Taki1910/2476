import type { ProductDetail } from './api'
import { t } from './i18n'
import { evidenceValueLabel } from './product-evidence'

export type StylePresetId = 'WORK_SMART' | 'CASUAL_STREET' | 'ACTIVE_SPORT'

export type StylePresetAdvice = {
  id: StylePresetId
  label: string
  outfitSummary: string
  compatibility: 'HIGH' | 'MEDIUM'
  reason: string
  socksAndHemTip: string
  swatchColors: [string, string]
  image: string
  imageAlt: string
}

const PRESET_DEFS: Record<StylePresetId, { label: string; outfit: string; swatchColors: [string, string]; image: string; imageAlt: string }> = {
  WORK_SMART: {
    label: 'Smart / Chinos',
    outfit: 'Neutral chinos or tailored trousers',
    swatchColors: ['#c8b99e', '#2f343c'],
    image: '/products/outfit-chinos-posed.jpg',
    imageAlt: 'Light blue shirt, beige chinos and cream low-top sneakers',
  },
  CASUAL_STREET: {
    label: 'Jeans / Street',
    outfit: 'Straight-leg denim or relaxed cargo',
    swatchColors: ['#364d6d', '#e5dec9'],
    image: '/products/outfit-denim-posed.jpg',
    imageAlt: 'White T-shirt, straight blue jeans and cream canvas sneakers',
  },
  ACTIVE_SPORT: {
    label: 'Active / Shorts',
    outfit: 'Athletic shorts or tapered joggers',
    swatchColors: ['#191915', '#9aa0a6'],
    image: '/products/outfit-sporty-posed.jpg',
    imageAlt: 'Green jacket over a pale tee, dark joggers and dark fabric sneakers',
  },
}

export function wearFeelHighlights(product: Pick<ProductDetail, 'evidence' | 'fitSummary'>): string[] {
  const highlights: string[] = []
  const ev = product.evidence
  const fit = product.fitSummary

  if (ev?.cutProfile === 'HIGH_TOP') highlights.push(t('High-cut collar frames the ankle cleanly.'))
  else if (ev?.cutProfile === 'LOW_TOP') highlights.push(t('Low-cut collar moves freely at the ankle.'))

  if (ev?.upperConstruction === 'KNIT_TEXTILE' || ev?.upperConstruction === 'MESH_TEXTILE') {
    highlights.push(t('Breathable textile upper adapts easily over the instep.'))
  } else if (ev?.upperConstruction === 'SYNTHETIC_LEATHER') {
    highlights.push(t('Structured synthetic leather holds shape cleanly.'))
  } else if (ev?.upperConstruction === 'CANVAS_TEXTILE') {
    highlights.push(t('Canvas upper breaks in naturally after a few wears.'))
  } else if (ev?.upperConstruction) {
    highlights.push(t(evidenceValueLabel(ev.upperConstruction)))
  }

  if (fit) {
    if (fit.widthProfile === 'NARROW') {
      highlights.push(t('Snug forefoot feel; wider feet may prefer one size up.'))
    } else if (fit.widthProfile === 'WIDE') {
      highlights.push(t('Roomy toe box for all-day comfort or wider feet.'))
    } else {
      highlights.push(t('Balanced regular width with steady everyday hold.'))
    }
  }
  return highlights.slice(0, 3)
}

export function buildPresetAdvice(
  product: Pick<ProductDetail, 'category' | 'evidence' | 'fitSummary'>,
  selectedColor?: string,
): StylePresetAdvice[] {
  const cut = product.evidence?.cutProfile
  const use = product.evidence?.intendedUse
  const isRunningOrTrail = use === 'ROAD_RUNNING' || use === 'TRAIL_RUNNING' || use === 'TRAIL_WALKING'
    || product.category === 'Running' || product.category === 'Trail'
  const colorLabel = selectedColor ? t(selectedColor) : t('the selected colorway')

  return (['CASUAL_STREET', 'WORK_SMART', 'ACTIVE_SPORT'] as const).map(id => {
    const def = PRESET_DEFS[id]
    if (id === 'WORK_SMART') {
      const compatible = !isRunningOrTrail && cut !== 'HIGH_TOP'
      return {
        id,
        label: t(def.label),
        outfitSummary: t(def.outfit),
        compatibility: compatible ? 'HIGH' : 'MEDIUM',
        reason: compatible
          ? t('Clean low-profile lines pair neatly with tailored hems in {color}.', { color: colorLabel })
          : t('Bold sporty or high-top silhouette stands out; keep trousers straight and minimal.'),
        socksAndHemTip: t('Choose no-show or solid crew socks with ankle-skimming trousers.'),
        swatchColors: def.swatchColors,
        image: def.image,
        imageAlt: def.imageAlt,
      }
    }
    if (id === 'ACTIVE_SPORT') {
      const compatible = isRunningOrTrail || product.category === 'Training'
      return {
        id,
        label: t(def.label),
        outfitSummary: t(def.outfit),
        compatibility: compatible ? 'HIGH' : 'MEDIUM',
        reason: compatible
          ? t('Supportive sole profile and breathable build match active sets naturally.')
          : t('Structured cupsole works for light walks and casual sporty layering.'),
        socksAndHemTip: t('Pair with cushioned ankle or mid-crew athletic socks.'),
        swatchColors: def.swatchColors,
        image: def.image,
        imageAlt: def.imageAlt,
      }
    }
    return {
      id,
      label: t(def.label),
      outfitSummary: t(def.outfit),
      compatibility: 'HIGH',
      reason: cut === 'HIGH_TOP'
        ? t('High-top profile in {color} anchors relaxed straight denim or cargo cleanly.', { color: colorLabel })
        : t('Balanced everyday silhouette in {color} pairs effortlessly with denim.', { color: colorLabel }),
      socksAndHemTip: cut === 'HIGH_TOP'
        ? t('Let straight cuffs rest lightly on the collar or cuff slightly above.')
        : t('Pair with clean off-white or tonal socks for a balanced profile.'),
      swatchColors: def.swatchColors,
      image: def.image,
      imageAlt: def.imageAlt,
    }
  })
}

export function resolveColorMediaIndex(media: Array<{ url: string; alt: string }>, color: string): number {
  const token = color.trim().toLowerCase()
  if (!token || media.length <= 1) return 0
  const idx = media.findIndex(item => item.url.toLowerCase().includes(token) || item.alt.toLowerCase().includes(token))
  return idx >= 0 ? idx : 0
}
