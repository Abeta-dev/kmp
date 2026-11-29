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

<!-- impeccable:design-map -->
Name: Abeta KMP Kit
Colors: primary: signal-emerald #047857; secondary: protocol-indigo #4338ca; tertiary: nudge-amber #92400e; neutral: canvas-slate #f8fafc; primary: signal-emerald-dark #34d399 (+1 more in the sidecar)
Fonts: ui-sans-serif (display, headline, subhead, title, body, body-sm); ui-monospace (label)
Spacing: xs 4px, sm 8px, md 12px, lg 16px, xl 24px, xxl 32px, xxxl 48px
Radius: xs 4px, sm 10px, md 16px, lg 22px, pill 999px
North Star: "The Protocol Workbench"
Rules:
- The Signal Discipline Rule. Signal Emerald and Protocol Indigo carry interactive and semantic weight via solid WCAG AA fills; neutral slate owns at least 85% of every viewport so live actions and code signals register immediately.
- The Dual-Polarity Parity Rule. Every semantic surface, border, and text role must resolve cleanly across both light (`#f8fafc`) and dark (`#080c14`) themes with WCAG AA contrast (`>= 4.5:1` normal text, `>= 3:1` large text and UI controls) using a single dark-mode token bloc...
- The Contract Monospace Rule. Every technical identifier—version tags, Gradle/Maven coordinates, module names, snippet types, and JSON keys—is rendered in monospace so engineers can scan architecture at a glance.
- (+1 more)
Elevation:
- Subtle Grounding: 0 1px 2px rgba(15, 23, 42, 0.06)
- Elevated Panel: 0 12px 28px -12px rgba(15, 23, 42, 0.14), 0 4px 10px -4px rgba(15, 23, 42, 0.06)
- Feature Stage: 0 24px 50px -20px rgba(15, 23, 42, 0.22)
Don't:
- Don't place kickers or eyebrow labels above `<h1>` or `<h2>` headings, use gradient text, or apply colored glow box-shadows.
- Don't nest bordered cards inside other bordered panels, or use Unicode arrows/emojis as an icon system instead of consistent inline SVGs.
- Don't invent placeholder testimonials, fake customer logo strips, hand-coded HTML phone mocks, or fabricated benchmarks.
- Don't leave empty `<img src="">` attributes in initial HTML or report `"Copied!"` when clipboard access fails.
Map: docs/site/index.html
Map: docs/site/styles.css
Map: docs/site/app.js
Map: kmp/design-tokens/src/commonMain/kotlin/dev/abeta/kmp/tokens/
Map: kmp/design-tokens/src/commonMain/kotlin/dev/abeta/kmp/tokens/DesignPalette.kt
Map: kmp/design-tokens/src/commonMain/kotlin/dev/abeta/kmp/tokens/TypographyTokens.kt
Full: .impeccable/design-full.md (read a section when you need its detail)
