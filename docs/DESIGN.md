# Mishmish Design System

Mishmish uses a warm, tactile Material 3 palette paired with Figtree typography, Phosphor icons, and low-clutter layouts. Both light and dark themes are first-class.

## Brand Assets

Pure two-path SVG icons live in [docs/brand/](brand/):
- [mishmish-icon-light.svg](brand/mishmish-icon-light.svg): Sunlit apricot and sage leaf on warm cream (`#FAF5ED`)
- [mishmish-icon-dark.svg](brand/mishmish-icon-dark.svg): Sunlit apricot and sage leaf on deep espresso (`#1C1714`)

Android adaptive launcher drawables mirror these in `android/app/src/main/res/drawable/` and `drawable-night/`, plus an Android 13+ monochrome layer.

## Color Palette

| Token | Light | Dark | Usage |
| :--- | :--- | :--- | :--- |
| Canvas background | `#F4EFE8` | `#141210` | Root screen background |
| Card surface | `#FCF9F5` | `#201C19` | Dialogs, sheets, elevated controls |
| Subtle surface | `#EDE5DA` | `#26221E` | Tonal search wells, composer pill, resting chips |
| Hairline border | `#E6DDD1` | `#302A25` | Subtle `0.5dp` to `1dp` inset dividers and floating chrome rims |
| Primary ink | `#241F1C` | `#F5F0E9` | Headings, room titles, primary body text |
| Secondary ink | `#635B54` | `#9F968D` | Timestamps, previews, subtitles |
| Outgoing bubble | `#27221E` | `#3B2E26` | Outgoing chat bubbles (never accent coral) |
| Accent (Persimmon) | `#C4411B` | `#C4411B` | Active dock pill, unread badges, primary CTAs, Send button |
| Accent ink | `#B53814` | `#F2734B` | Accent labels, unread timestamps, read ticks |
| Online / Call sage | `#27724E` | `#52B788` | Active calls, voice-call controls, verified status |
| Destructive | `#B93022` | `#E05A47` | Sign out, delete, error banners |

Contact avatars draw deterministically from 6 warm swatches per theme (terracotta, marigold, sage, coastal slate, plum fig, espresso/umber).

## Typography & Iconography

- **Font:** Figtree (`Regular`, `Medium`, `SemiBold`, `Bold`), with system monospace for inline code and recovery keys.
- **Tabular numerals:** Timestamps, unread badges, call counts, and voice durations use `fontFeatureSettings = "tnum"` (`TextStyle.tabular()`).
- **Icons:** Phosphor Icons (`Regular`, `Bold`, `Fill`) across navigation, headers, composer, and call controls.

## Layout & Surfaces

- **Full-bleed lists, lifted floating chrome:** Conversation, call, and directory rows run edge-to-edge on the canvas separated by `0.5dp` inset hairlines aligned to titles, with unboxed empty states. Elevation and soft directional shadows are reserved for floating chrome (bottom dock, expression tray dock, jump-to-latest pill, primary CTAs).
- **Centered typography & tonal inputs:** `ChatTypography` disables legacy Android font padding (`includeFontPadding = false`) and centers line height (`LineHeightStyle.Alignment.Center`) so single-line inputs, search pills, and the composer align cleanly with leading/trailing icons.
- **Bottom navigation dock:** Crisp white (light) / warm espresso (dark) floating pill centered at the bottom on compact screens (`< 600dp`) with a persimmon-coral active tab capsule. Switches to a Material 3 `NavigationRail` and two-pane split on wide screens (`>= 600dp`).
- **Compose action:** Circular `+` button anchored in the top-right header beside "Chats".
- **Filter tabs:** Compact unboxed pill chips (`All`, `Direct`, `Groups`, `Unread`) with high-contrast dark espresso (light) / warm cream (dark) active state.
- **Touch targets:** All interactive controls enforce at least a `48dp` touch target.

## Motion & Copy Principles

- **Motion:** GPU-friendly draw-phase press scaling (`tactileClickable`) with `EaseOutQuint` transitions and semantic Android haptics. Every animation respects `LocalReducedMotion`.
- **Voice:** Short, plain English. Avoid protocol jargon (Sliding Sync, MatrixRTC, SFrame, Megolm) and repetitive encryption badges in everyday UI.
