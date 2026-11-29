---
name: Abeta KMP Kit
description: Precision server-driven UI platform and developer portal pairing tactile slate surfaces with WCAG AA calibrated emerald live signals and indigo architectural accents.
colors:
  signal-emerald: "#047857"
  signal-emerald-hover: "#065f46"
  signal-emerald-soft: "#ecfdf5"
  signal-emerald-dark: "#34d399"
  signal-emerald-dark-hover: "#6ee7b7"
  signal-emerald-dark-soft: "#0b2822"
  signal-emerald-ink: "#022c22"
  protocol-indigo: "#4338ca"
  protocol-indigo-hover: "#3730a3"
  protocol-indigo-mid: "#4f46e5"
  protocol-indigo-soft: "#eef2ff"
  protocol-indigo-dark: "#a5b4fc"
  protocol-indigo-dark-hover: "#c7d2fe"
  protocol-indigo-dark-soft: "#1e2246"
  nudge-amber: "#92400e"
  nudge-amber-soft: "#fffbeb"
  nudge-amber-dark: "#fbbf24"
  nudge-amber-dark-soft: "#2c1d07"
  canvas-slate: "#f8fafc"
  surface-white: "#ffffff"
  surface-subtle: "#f1f5f9"
  ink-slate: "#0f172a"
  ink-strong: "#334155"
  ink-secondary: "#475569"
  ink-muted: "#526072"
  code-ink: "#e2e8f0"
  canvas-midnight: "#080c14"
  surface-dark-elevated: "#0f1624"
  surface-dark-subtle: "#151e30"
  surface-dark-badge: "#1e293b"
  surface-code-dark: "#050810"
  shadow-obsidian: "#020617"
  ink-dark-secondary: "#cbd5e1"
  ink-dark-muted: "#94a3b8"
typography:
  display:
    fontFamily: "ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif"
    fontSize: "3.25rem"
    fontWeight: 800
    lineHeight: 1.08
    letterSpacing: "-0.035em"
  headline:
    fontFamily: "ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif"
    fontSize: "2rem"
    fontWeight: 750
    lineHeight: 1.18
    letterSpacing: "-0.03em"
  subhead:
    fontFamily: "ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif"
    fontSize: "1.5rem"
    fontWeight: 750
    lineHeight: 1.24
    letterSpacing: "-0.025em"
  title:
    fontFamily: "ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif"
    fontSize: "1.125rem"
    fontWeight: 700
    lineHeight: 1.35
    letterSpacing: "-0.02em"
  body:
    fontFamily: "ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif"
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.6
    letterSpacing: "0em"
  body-sm:
    fontFamily: "ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif"
    fontSize: "0.875rem"
    fontWeight: 400
    lineHeight: 1.55
    letterSpacing: "0em"
  label:
    fontFamily: "ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New', monospace"
    fontSize: "0.75rem"
    fontWeight: 700
    lineHeight: 1.4
    letterSpacing: "0.02em"
rounded:
  xs: "4px"
  sm: "10px"
  md: "16px"
  lg: "22px"
  pill: "999px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "24px"
  xxl: "32px"
  xxxl: "48px"
components:
  button-primary:
    backgroundColor: "{colors.signal-emerald}"
    textColor: "{colors.surface-white}"
    rounded: "{rounded.sm}"
    padding: "12px 18px"
  button-primary-hover:
    backgroundColor: "{colors.signal-emerald-hover}"
    textColor: "{colors.surface-white}"
  button-secondary:
    backgroundColor: "{colors.surface-white}"
    textColor: "{colors.ink-slate}"
    rounded: "{rounded.sm}"
    padding: "12px 18px"
  button-secondary-hover:
    backgroundColor: "{colors.surface-subtle}"
    textColor: "{colors.ink-slate}"
  button-indigo:
    backgroundColor: "{colors.protocol-indigo}"
    textColor: "{colors.surface-white}"
    rounded: "{rounded.sm}"
    padding: "12px 18px"
  card-surface:
    backgroundColor: "{colors.surface-white}"
    textColor: "{colors.ink-slate}"
    rounded: "{rounded.md}"
    padding: "20px"
  panel-elevated:
    backgroundColor: "{colors.surface-white}"
    textColor: "{colors.ink-slate}"
    rounded: "{rounded.lg}"
    padding: "24px"
  badge-emerald:
    backgroundColor: "{colors.signal-emerald-soft}"
    textColor: "{colors.signal-emerald}"
    rounded: "{rounded.pill}"
    padding: "4px 10px"
  code-block:
    backgroundColor: "{colors.ink-slate}"
    textColor: "{colors.code-ink}"
    rounded: "{rounded.sm}"
    padding: "16px"
---

# Design System: Abeta KMP Kit

## Overview

**Creative North Star: "The Protocol Workbench"**

Abeta KMP Kit is designed like a precision engineering workbench where live multiplatform software is inspected, tested, and adopted with zero friction. Across both the GitHub Pages developer portal (`docs/site/index.html`, `docs/site/styles.css`, `docs/site/app.js`) and the Compose Multiplatform token library (`kmp/design-tokens/src/commonMain/kotlin/dev/abeta/kmp/tokens/`), the visual language balances architectural calm with verifiable proof: cool slate canvases hold dense technical information without fatigue, while WCAG AA calibrated emerald, indigo, and amber accents spotlight interactive entry points, wire contracts, and live previews.

Rather than relying on heavy chrome, decorative gradients, or stacked eyebrows, hierarchy comes from crisp 1px slate hairlines, disciplined typographic weight shifts between system sans and monospace contract identifiers, and flat single-level containers that respond cleanly on hover and keyboard focus. Both light and dark themes are first-class citizens—light mode reads like clean architectural drafting paper (`#f8fafc` over `#ffffff`), while dark mode shifts to deep midnight slate (`#080c14` over `#0f1624`) so code blocks and real Compose Multiplatform captures stand out crisply.

**Key Characteristics:**
- Single-level tactile surfaces anchored by 1px translucent slate borders and neutral elevation shadows (never nested cards or chromatic glows).
- Dual-accent hierarchy pairing WCAG AA Signal Emerald (`#047857` light / `#34d399` dark) for primary actions and live signals with Protocol Indigo (`#4338ca` light / `#a5b4fc` dark) for architectural, Layer 1, and AI documentation highlights.
- Monospace contract voice strictly for code, version tags, module coordinates, and tabular measurements—never decorative kickers above headings.
- Full light/dark polarity parity with calibrated WCAG AA contrast (`>= 4.5:1` body/UI text, `>= 3:1` large text), browser-surface styling, and reduced-motion safety.
- Real interactive artifacts (WasmJS Storybook, all 8 real Compose Multiplatform PNG captures including `vertical-pay-phone.png`, and 12 architecture API cards) placed front and center.

## Colors

The palette pairs cool slate neutrals with WCAG AA calibrated Signal Emerald as the primary live-action voice, Protocol Indigo as the secondary architectural accent, and Nudge Amber for urgency and Layer 2 indicators (sourced from `docs/site/styles.css` CSS custom properties and `kmp/design-tokens/src/commonMain/kotlin/dev/abeta/kmp/tokens/DesignPalette.kt`).

### Primary
- **Signal Emerald** (`#047857` light / `#34d399` dark; hover `#065f46` light / `#6ee7b7` dark; soft `#ecfdf5` light / `#0b2822` dark): Reserved for solid primary CTAs (`#ffffff` foreground in light mode = `5.48:1`; `#022c22` foreground in dark mode = `7.88:1`), live signals, Layer 3 badges, and API reference links.

### Secondary
- **Protocol Indigo** (`#4338ca` light / `#a5b4fc` dark; hover `#3730a3` light / `#c7d2fe` dark; soft `#eef2ff` light / `#1e2246` dark): Used for solid architectural action buttons (`#4338ca` with `#ffffff` = `7.90:1`, hover `#4f46e5` in dark mode = `6.29:1`), Layer 1 module badges, global `:focus-visible` rings, and AI/CodeGraph links.

### Tertiary
- **Nudge Amber** (`#92400e` light / `#fbbf24` dark; soft `#fffbeb` light / `#2c1d07` dark): Reserved for urgency countdown badges, Layer 2 module badges, Docker/GHCR callouts, and clipboard error recovery notices.

### Neutral
- **Canvas Slate & Midnight Canvas** (`#f8fafc` light / `#080c14` dark): Clean page canvas backgrounds without chromatic noise.
- **Elevated Paper & Deep Slate Card** (`#ffffff` light / `#0f1624` dark): Primary card, panel, and secondary button container surfaces.
- **Subtle Surface & Muted Slate** (`#f1f5f9` light / `#151e30` dark; Layer 0 slate badge `#f1f5f9`/`#334155` light and `#1e293b`/`#cbd5e1` dark): Recessed tab bars, inline code chips, and media frame mats.
- **Code Inkwell** (`#0f172a` light / `#050810` dark) paired with **Code Ink** (`#e2e8f0`): Dedicated high-contrast surface for code blocks, v1 JSON protocol previews, and media lightbox stages.
- **Slate Ink Ramp** (`#0f172a` / `#475569` / `#526072` light; `#f1f5f9` / `#cbd5e1` / `#94a3b8` dark): Three-tier text hierarchy guaranteed `>= 5.85:1` across all canvas and subtle surfaces.

### Named Rules
**The Signal Discipline Rule.** Signal Emerald and Protocol Indigo carry interactive and semantic weight via solid WCAG AA fills; neutral slate owns at least 85% of every viewport so live actions and code signals register immediately.
**The Dual-Polarity Parity Rule.** Every semantic surface, border, and text role must resolve cleanly across both light (`#f8fafc`) and dark (`#080c14`) themes with WCAG AA contrast (`>= 4.5:1` normal text, `>= 3:1` large text and UI controls) using a single dark-mode token block without inline hex sprawl.

## Typography

**Display Font:** Native System Sans (`ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif`)
**Body Font:** Native System Sans (matching OS UI clarity with zero webfont layout shift)
**Label/Mono Font:** System Monospace (`ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono", "Courier New", monospace`)

**Character:** Crisp, high-legibility engineering typography locked strictly to a 7-step ramp (`0.75rem`, `0.875rem`, `1rem`, `1.125rem`, `1.5rem`, `2rem`, `3.25rem`) with `text-wrap: balance` on display/section headings and `font-variant-numeric: tabular-nums` on protocol counts and metrics. Mirrors `kmp/design-tokens/src/commonMain/kotlin/dev/abeta/kmp/tokens/TypographyTokens.kt`.

### Hierarchy
- **Display** (800 weight, `clamp(2rem, 4.2vw, 3.25rem)` / `36sp` KMP, `1.08` line-height, `-0.035em` tracking): Hero `<h1>` only; emphasis uses solid `--brand` color and weight, never gradient text.
- **Headline** (750 weight, `clamp(1.5rem, 2.8vw, 2rem)` / `24sp` KMP, `1.18` line-height, `-0.03em` tracking): Major section `<h2>` headings standing directly on their own with zero kickers or eyebrow labels above them.
- **Subhead** (750 weight, `1.5rem`, `1.24` line-height, `-0.025em` tracking): Spotlight titles and protocol metric values (`tabular-nums`).
- **Title** (700 weight, `1.125rem` / `18sp` KMP, `1.35` line-height, `-0.02em` tracking): Card titles, vertical headers, and module names.
- **Body** (400 weight, `1rem` / `16sp` KMP, `1.6` line-height, max measure `65–72ch`): Hero lead copy and section descriptions.
- **Body Small** (400–600 weight, `0.875rem` / `14sp` KMP, `1.55` line-height): Card descriptions, buttons, tab labels, navigation links, and code blocks.
- **Label / Mono** (600–700 weight, `0.75rem` / `12px` floor, `1.4` line-height, `0.02em` tracking): Version pills, layer badges, registry coordinates, and code headers.

### Named Rules
**The Contract Monospace Rule.** Every technical identifier—version tags, Gradle/Maven coordinates, module names, snippet types, and JSON keys—is rendered in monospace so engineers can scan architecture at a glance. Never use monospace kickers above headings.

## Layout

The web portal centers content in a fluid container (`min(1180px, calc(100% - 2rem))`) built on a 4px/4dp baseline spacing rhythm (`4px`, `8px`, `12px`, `16px`, `24px`, `32px`, `48px` matching `SpacingTokens.kt`). The hero uses an asymmetric 2-column workbench split (`minmax(0, 1.15fr) minmax(0, 0.85fr)`) pairing concise copy and 3 focused CTAs with a live `v1` JSON wire contract preview. Multi-column grids use `minmax(0, 1fr)` tracks with `min-width: 0` containment so layouts collapse cleanly at `980px` and `760px` with zero horizontal overflow at `390px` and `320px`. The sticky navigation bar holds a `68px` height with an accessible `#mobileNav` drawer below `760px`.

## Elevation & Depth

Abeta KMP Kit follows a **Neutral Layered** elevation philosophy: surfaces sit on 1px translucent slate borders at rest with subtle neutral grounding (`--shadow-sm`), while primary workbenches and showcase frames carry neutral directional depth (`--shadow-md`, `--shadow-lg`). Zero chromatic or glowing box-shadows are permitted on any button, brand mark, or card.

### Shadow Vocabulary
- **Subtle Grounding** (`0 1px 2px rgba(15, 23, 42, 0.06)` light / `0 1px 2px rgba(2, 6, 23, 0.45)` dark): Resting state for cards, repo chips, and secondary buttons.
- **Elevated Panel** (`0 12px 28px -12px rgba(15, 23, 42, 0.14), 0 4px 10px -4px rgba(15, 23, 42, 0.06)` light / `0 14px 32px -12px rgba(2, 6, 23, 0.60)` dark): Interactive install panel, workbench card, and hovered card lift.
- **Feature Stage** (`0 24px 50px -20px rgba(15, 23, 42, 0.22)` light / `0 28px 60px -20px rgba(2, 6, 23, 0.78)` dark): Desktop showcase frame, Abeta Pay spotlight, and `<dialog>` lightbox.

### Named Rules
**The Hairline-First Lift Rule.** Every elevated surface carries a 1px translucent border (`--border` / `--border-strong`) and neutral slate/obsidian shadow so geometry stays razor-sharp in dark mode without colored halos.

## Shapes

Corner radii are strictly locked to 5 tokens (`CornerRadiusTokens.kt` + `docs/site/styles.css`): `4px` (`--radius-xs` inline code tokens), `10px` (`--radius-sm` buttons, tabs, code stages, icon controls, copy buttons), `16px` (`--radius-md` cards, phone frames, lightbox), `22px` (`--radius-lg` top-level panels and showcase stages), and `999px` (`--radius-pill` status/layer pills and chips). No intermediate pixel radii are permitted.

## Components

Every component is keyboard-navigable, WCAG AA compliant, and built from semantic native HTML elements with consistent inline SVG iconography (`stroke-width="2"`, `aria-hidden="true"`).

### Buttons
- **Shape:** `--radius-sm` (`10px`), minimum height `44px` on touch/mobile (`38px–44px` desktop).
- **Primary:** Solid `--btn-primary-bg` (`#047857` light / `#34d399` dark) with `--btn-primary-fg` (`#ffffff` light / `#022c22` dark) and neutral `--shadow-sm`.
- **Secondary / Indigo / Icon:** Secondary uses `--bg-elevated` with `--border-strong`; Indigo uses solid `--btn-indigo-bg` (`#4338ca`) with `#ffffff` foreground; Icon buttons (`40px x 40px` desktop, `44px x 44px` touch) house theme toggle and mobile navigation controls with explicit `aria-label` and state attributes.

### Chips & Badges
- **Style:** Full pill (`--radius-pill`), monospace `0.75rem` bold text, solid WCAG AA tinted backgrounds: Emerald (`Layer 3`), Indigo (`Layer 1`), Amber (`Layer 2`), and Slate (`Layer 0`).

### Cards / Containers
- **Corner Style:** `--radius-md` (`16px`) for API and vertical cards; `--radius-lg` (`22px`) for top-level workbench panels and feature showcases.
- **Flattening Rule:** Never nest bordered rounded cards inside another bordered panel; separate sub-sections inside a panel with a clean `1px solid var(--border)` divider.

### Tabs & Code Blocks
- **Style:** WAI-ARIA APG `role="tablist"` with roving `tabindex="0"`/`"-1"`, `ArrowLeft`/`ArrowRight`/`Home`/`End` keyboard navigation, and `hidden` inactive `role="tabpanel"` elements.
- **Code Blocks:** Dark inkwell stage (`--bg-code` `#0f172a` / `#050810`, `--radius-sm`) with honest clipboard copy feedback (`Copied!` only on verified copy, `Press Cmd/Ctrl+C` selection fallback on failure) announced via `#liveStatus`.

### Navigation & Browser Surfaces
- **Style:** Single-row sticky header (`68px` height), skip-to-content link, desktop inline links, and accessible `#mobileNav` collapsible menu below `760px`.
- **Browser Surfaces:** Custom `::selection`, `caret-color`, `:focus-visible` (`2px solid var(--indigo)` / `#6ee7b7` in dark stages), `text-underline-offset: 0.2em`, subtle scrollbars, and `tabular-nums`.

### Signature Component: Multiplatform Showcase Gallery & Accessible `<dialog>` Lightbox
- **Description:** Pairs real Compose Multiplatform PNG captures (`vertical-fresh-desktop.png`, 6 phone verticals in a 3x2 grid, and a full-width horizontal `Abeta Pay` spotlight featuring real `vertical-pay-phone.png`) inside native `<button type="button" class="zoom-trigger">` controls that open a `<dialog class="lightbox">` with dynamic image loading, inline error fallback, and focus restoration.

## Do's and Don'ts

### Do:
- **Do** preserve 1px slate borders (`--border` / `--border-strong`) and neutral shadows (`rgba(15, 23, 42, ...)` / `rgba(2, 6, 23, ...)`) across both themes.
- **Do** restrict all portal `font-size` declarations to the 7-step ramp (`0.75rem`, `0.875rem`, `1rem`, `1.125rem`, `1.5rem`, `2rem`, `3.25rem`) and all `border-radius` values to the 5 tokens (`4px`, `10px`, `16px`, `22px`, `999px`).
- **Do** verify WCAG AA text contrast (`>= 4.5:1` body, `>= 3:1` large/UI) in both light and dark modes via `impeccable detect`.
- **Do** honor `prefers-reduced-motion: reduce` by removing motion/transforms while keeping state color feedback intact.
- **Do** ground showcase captures strictly in real Compose Multiplatform screenshots, live Storybook builds, and verified release artifacts.

### Don't:
- **Don't** place kickers or eyebrow labels above `<h1>` or `<h2>` headings, use gradient text, or apply colored glow box-shadows.
- **Don't** nest bordered cards inside other bordered panels, or use Unicode arrows/emojis as an icon system instead of consistent inline SVGs.
- **Don't** invent placeholder testimonials, fake customer logo strips, hand-coded HTML phone mocks, or fabricated benchmarks.
- **Don't** leave empty `<img src="">` attributes in initial HTML or report `"Copied!"` when clipboard access fails.
