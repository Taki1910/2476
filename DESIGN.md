---
name: Shoe Commerce
description: A direct, evidence-led commerce interface for customers and store operators.
colors:
  signal-pink: "#e94770"
  signal-pink-deep: "#c72855"
  paper: "#f2eee5"
  clean-paper: "#fffdf8"
  ink: "#191915"
  success-green: "#1c6b43"
  muted-ink: "#625d55"
  text-secondary: "#49443e"
  line: "#bcb5a8"
  border: "#837b6f"
  focus-blue: "#0c61ff"
  danger-red: "#a72424"
  warning-amber: "#774509"
  disabled-paper: "#ded8cc"
  skeleton-base: "#d8d1c5"
  surface-tint-success: "#eaf5ee"
  surface-tint-warning: "#fdf6ec"
  surface-tint-danger: "#fdeeee"
  surface-tint-info: "#edf4ff"
typography:
  display:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "clamp(3.4rem, 8vw, 7rem)"
    fontWeight: 800
    lineHeight: 1.04
    letterSpacing: "-0.04em"
  headline:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "clamp(1.75rem, 4vw, 3.5rem)"
    fontWeight: 750
    lineHeight: 1.06
    letterSpacing: "-0.03em"
  body:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.5
  label:
    fontFamily: "Archivo Variable, sans-serif"
    fontSize: "0.75rem"
    fontWeight: 800
    letterSpacing: "0.07em"
rounded:
  square: "0px"
spacing:
  xs: "8px"
  sm: "16px"
  md: "24px"
  lg: "32px"
layout:
  containerMax: "94rem"
  railPad: "max(clamp(1rem, 2.5vw, 2rem), calc((100% - 94rem) / 2))"
components:
  button-primary:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.clean-paper}"
    rounded: "{rounded.square}"
    padding: "0.8rem 1.2rem"
    height: "3.25rem"
  input:
    backgroundColor: "{colors.clean-paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.square}"
    padding: "0.8rem 0.9rem"
    height: "3.25rem"
---

# Design System: Shoe Commerce

<!-- impeccable:design-map -->
Name: Shoe Commerce
Colors: primary: signal-pink #e94770; secondary: success-green #1c6b43; neutral: paper #f2eee5; neutral: ink #191915
Fonts: Archivo Variable (display, headline, body, label)
Type sizes: display clamp(3.4rem, 8vw, 7rem), headline clamp(1.75rem, 4vw, 3.5rem), body 1rem, label 0.75rem
Spacing: xs 8px, sm 16px, md 24px, lg 32px
Radius: square 0px
North Star: "The Stockroom Proof Sheet"
Rules:
- The Evidence Color Rule. Accent color marks a commercial fact or active
- The Signal Pink Contrast Rule. `#e94770` (`--accent`) on warm paper `#f2eee5`
- The Numeral Rule. Monetary amounts, quantities, identifiers, and timestamps
- The Vietnamese Diacritics Rule. Stacked Vietnamese diacritics (such as `Ộ`,
- The Ruled Surface Rule. Prefer borders and tonal fields to generic cards.
Don't:
- Don't invent product imagery, claims, stock, prices, or financial state.
- Don't use rounded dashboard cards, gradients, glass, or decorative icon tiles.
- Don't use accent or success colors as ambient decoration.
- Don't turn small uppercase labels into ornamental section kickers.
Do:
- Do expose server-owned price, availability, scope, and state as labeled facts.
- Do use native controls, visible focus, actionable errors, and 44px minimum targets.
- Do keep mobile reading order task-first and remove duplicated summaries.
Components (6): Primary Button, Authoritative Input, Active Navigation, Ruled Facts, Terminal Receipt, Product Card
Full: .impeccable/design-full.md (read a section when you need its detail)
