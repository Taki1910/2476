---
name: Shoe Commerce
description: A two-layer design system separating accessibility and commercial-truth invariants from tunable Storefront and Operations aesthetics.
colors:
  signal-pink: "#e94770"
  signal-pink-deep: "#c72855"
  paper: "#f2eee5"
  paper-soft: "#f7f4ee"
  clean-paper: "#fffdf8"
  ink: "#191915"
  success-green: "#1c6b43"
  success-on-dark: "#8ff0b8"
  muted-ink: "#625d55"
  text-secondary: "#49443e"
  line: "#a69e90"
  border: "#837b6f"
  focus-blue: "#0c61ff"
  danger-red: "#a72424"
  warning-amber: "#774509"
  disabled-paper: "#ded8cc"
  skeleton-base: "#d8d1c5"
  surface-tint-success: "#eaf5ee"
  surface-tint-warning: "#fdf6ec"
  surface-tint-warning-strong: "#f5e6cf"
  surface-tint-danger: "#fdeeee"
  surface-tint-accent: "#fdeff3"
  surface-tint-info: "#edf4ff"
typography:
  display:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "clamp(3rem, 6.5vw, 5.75rem)"
    fontWeight: 800
    lineHeight: 1.08
    letterSpacing: "-0.04em"
  h1-storefront:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "clamp(2.4rem, 5vw, 4.5rem)"
    fontWeight: 800
    lineHeight: 1.08
    letterSpacing: "-0.035em"
  h1-operations:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "clamp(1.85rem, 3.2vw, 2.6rem)"
    fontWeight: 800
    lineHeight: 1.08
    letterSpacing: "-0.03em"
  h2-operations:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "clamp(1.25rem, 2vw, 1.65rem)"
    fontWeight: 750
    lineHeight: 1.08
    letterSpacing: "-0.025em"
  body:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.5
  label:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "0.75rem"
    fontWeight: 800
    letterSpacing: "0.06em"
rounded:
  square: "0px"
  soft-control: "4px"
  soft-card: "6px"
spacing:
  space-1: "4px"
  space-2: "8px"
  space-3: "12px"
  space-4: "16px"
  space-5: "24px"
  space-6: "32px"
  space-8: "48px"
layout:
  containerMax: "94rem"
  railPad: "max(clamp(1rem, 2.5vw, 2rem), calc((100% - 94rem) / 2))"
  targetMin: "44px"
components:
  button-primary:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.clean-paper}"
    rounded: "var(--surface-radius-control)"
    padding: "0.8rem 1.2rem"
    height: "3.25rem"
  input:
    backgroundColor: "{colors.clean-paper}"
    textColor: "{colors.ink}"
    rounded: "var(--surface-radius-control)"
    padding: "0.8rem 0.9rem"
    height: "3.25rem"
---

# Design System: Shoe Commerce

<!-- impeccable:design-map -->
Name: Shoe Commerce
Colors: primary: signal-pink #e94770 (non-text only); text-accent: signal-pink-deep #c72855; secondary: success-green #1c6b43; neutral: paper #f2eee5, line #a69e90, ink #191915
Fonts: Archivo Variable (single family)
Type sizes: display clamp(3rem, 6.5vw, 5.75rem), h1-storefront clamp(2.4rem, 5vw, 4.5rem), h1-operations clamp(1.85rem, 3.2vw, 2.6rem), h2-operations clamp(1.25rem, 2vw, 1.65rem), body 1rem, label 0.75rem (hard floor)
Spacing: 4px, 8px, 12px, 16px, 24px, 32px, 48px
Radius: Operations 0px (locked); Storefront default soft (4px controls, 6px cards, #f7f4ee) with ?style=proof opt-in 0px comparison
Architecture: Two-Layer System (Layer 1 Invariants · Layer 2 Surface Modes)
Layer 1 Invariants:
- Commercial truth: server-owned price, stock, and state; never fabricate media.
- Signal Pink Contrast Rule: #c72855 for text/prices/links/underlines; #e94770 strictly non-text, never full-pane form backgrounds.
- Vietnamese Diacritics Rule: line-height >= 1.08 on all prose headings; <= 0.90 only for diacritic-free numeric codes (404, %).
- Minimum readable font size: 0.75rem (12px); tabular-nums on money/counts/IDs/timestamps.
- Touch targets >= 44px, visible focus ring, non-color status cues, reduced-motion support.
- Uppercase rule: compact tracked uppercase only for structural thead th / dt labels, never decorative kickers.
Layer 2 Surface Modes & 3-Tier Device Strategy:
- Storefront ([data-surface="storefront"]): Mobile-first (320px–1440px+), editorial h1, soft default (4px/6px, #f7f4ee, softer borders); ?style=proof opt-in square 0px preview.
- Floor Staff (/operations/pos, /operations/fulfillments): Tablet & Mobile usable, compact h1/h2, 0px geometry.
- Back-Office Management (Reports, Catalog, Promotions, Storefront CMS, Product Copy, People, Transfers, Shipping, Refunds): Desktop-first (>= 1024px), 0px geometry, scrollable tables + non-blocking desktop notice below 1024px.
Full: .impeccable/design-full.md (read a section when you need its detail)
