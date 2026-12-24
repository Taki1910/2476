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

## Overview

**Creative North Star: "The Stockroom Proof Sheet"**

Shoe Commerce treats commercial facts like a precise proof sheet: bold identity
at the entrance, then ruled rows, explicit states, and unambiguous actions. The
system is warm without being soft and expressive without obscuring operational
truth. Customer and staff surfaces share one visual language while changing
density to match the task.

**Key Characteristics:**

- Warm paper fields with near-black structure.
- Square, confident controls and thin ruled evidence.
- Signal color is reserved for price/action; green is reserved for success.
- Responsive layouts collapse by reading order without horizontal scrolling.

## Colors

Signal pink carries current-price and active-action emphasis. Paper and ink do
most of the work; semantic green, red, and blue remain narrowly scoped.

**The Evidence Color Rule.** Accent color marks a commercial fact or active
route, never decorative chrome. Green means a completed operation, not generic
positive decoration.

**The Signal Pink Contrast Rule.** `#e94770` (`--accent`) on warm paper `#f2eee5`
reaches only `3.24:1` contrast. Every text element, price, link, active underline,
and promo label MUST use `--accent-surface` (`#c72855`, `4.69:1` on `#f2eee5`).
Reserve `#e94770` strictly for non-text graphical blocks or large solid fills
paired with `#191915` ink.

## Typography

Archivo Variable is the only type family. Heavy, tightly tracked display text
creates the identity; compact uppercase labels organize facts; body copy stays
at a readable line height and avoids long measures.

**The Numeral Rule.** Monetary amounts, quantities, identifiers, and timestamps
use tabular numerals where alignment aids scanning.

**The Vietnamese Diacritics Rule.** Stacked Vietnamese diacritics (such as `Ộ`,
`Ự`, `Ể`, `Ệ`) collide when line-height drops below `1.0`. Display and headline
headings carrying prose MUST use `1.04–1.08` line-height; tight `0.80–0.90`
line-heights are restricted strictly to diacritic-free numeric codes (`404`, `0`).

## Layout

Page gutters align to a single `94rem` container rail (`--container: 94rem`,
`--rail-pad: max(var(--space), calc((100% - var(--container)) / 2))` with
`--space: clamp(1rem, 2.5vw, 2rem)`). Official responsive breakpoints are
`1280px` (collection rail split), `1100px` (rail collapse), `768px` / `760px`
(single-column task stack), `420px` (full-width compound controls), and `320px`
minimum viewport without horizontal overflow.

Storefront (`Persuade`) and staff workspaces (`Operate`) share one visual grammar
while adapting density: desktop operational surfaces use a wide task station
with a narrower sticky evidence rail, while storefront views prioritize flat
4:3 product proof grids.

## Elevation & Depth

The system is flat by default. Thin ink or muted rules establish hierarchy;
wide soft shadows are limited to interrupted states such as dialogs and inline
errors. Focus uses a high-contrast blue outline rather than shadow decoration.

**The Ruled Surface Rule.** Prefer borders and tonal fields to generic cards.
Elevation must communicate state or protected focus.

## Shapes

Controls, data fields, marks, and containers are square (`0px`). Pills and
ornamental rounding are absent; small circles are limited to status indicators
and loading spinners whose geometry carries meaning.

## Components

Primary buttons are near-black with clean-paper text, at least 44px tall, and
invert on hover without moving layout. Inputs use clean paper, a one-pixel ink
border, visible labels, and the global focus outline. Navigation uses compact
bold links with a two-pixel active underline. Operational facts appear in ruled
definition lists rather than card grids. Terminal receipts use one saturated
semantic field, a text-and-icon outcome, immutable facts, and one clear next
action.

### Storefront & Customer Flows

- **Product Card:** Flat `1px solid var(--line)` border on `--white` (hover
  strengthens the border to `var(--ink)` and turns the title `--accent-surface`
  with zero shadow, card lift, or image scale). All product media uses `4:3`
  `object-fit: cover` (`*-640.webp` for listings, `*-1200.webp` for detail/hero).
  Metadata order is fixed: Name -> Price (`--accent-surface`, `tabular-nums`) +
  Size range -> Category -> max one concise muted summary (`--muted-ink`).
- **Campaign & Hero Banners:** Stay aligned inside the `94rem` rail using Proof
  Sheet tokens (`--paper`, `--white`, `--ink`, `--accent-surface`) and square
  `0px` bar indicators—never invent off-spec dark or neon palettes.
- **Product Detail (PDP):** Sticky `4:3` media region on desktop (`min-width: 769px`);
  `2×2` balanced size grid when 4 or fewer sizes exist; square `0px` color
  swatches (two-half flex split for dual colorways, no gradients); honest Proof
  Sheet colorway/material swatch board instead of unrelated generic shoe photos.
- **Destructive Actions in Cart:** Removing a cart line requires an inline
  confirmation (`[Confirm remove]` / `[Cancel]`) before deletion plus a 1-click
  Undo recovery banner (`role="status"`) that stays visible even if the cart
  empties to 0 items.

## Do's and Don'ts

### Do:

- **Do** expose server-owned price, availability, scope, and state as labeled facts.
- **Do** use native controls, visible focus, actionable errors, and 44px minimum targets.
- **Do** keep mobile reading order task-first and remove duplicated summaries.

### Don't:

- **Don't** invent product imagery, claims, stock, prices, or financial state.
- **Don't** use rounded dashboard cards, gradients, glass, or decorative icon tiles.
- **Don't** use accent or success colors as ambient decoration.
- **Don't** turn small uppercase labels into ornamental section kickers.
