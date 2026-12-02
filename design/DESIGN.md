# Orbit design system ("Periwinkle")

Reference: `design/reference.png`. Every client (Mac SwiftUI, Android Compose, Windows Compose
Desktop) implements these same tokens and components so the apps read as one product.

The feel: calm, flat, airy. A lavender sidebar, a near-white page, black type with a strong
size hierarchy, and one periwinkle blue for the selected / primary thing. Thin line icons.
Generous whitespace instead of boxes. No box inside a box, no heavy shadows, no
glassmorphism or gradients-for-the-sake-of-it.

## Layout rules (these override anything below that contradicts them)

1. **One container level, at most.** The window has two planes: the sidebar (`canvas`) and the
   page (`surface`). On the page, content sits directly on the page, grouped into **sections**:
   a section title (`title2`), optional caption, then content. Sections are separated by
   whitespace (40) and full-width hairline dividers (`line`), not by cards. A filled or rounded
   container is never placed inside another one: no card-in-card, no tile-in-track, no
   pill-in-track, no "quick actions" band inside a hero, no sunken wells inside cards. The only
   floating surfaces are modals, toasts, banners and popovers (`surfaceRaised`, one level,
   flat inside).
2. **Segmented choices have no track.** Options are plain single-line labels; the selected one
   is the single filled `primary` pill (`ChoicePicker`). Labels are one line ("720p", "20").
   Put any explanation in a caption next to the group's label, never stacked inside the option.
3. **Button groups are plain.** Camera, Power, quick actions, built-in commands etc. are plain
   icon + label buttons (`ActionButton`) or list rows directly on the parent. No tile behind each
   button; hover shows a soft transient wash only. Filled buttons are reserved for the one
   primary action of a context (`pill(.primary)`, the play button) and destructive actions.
4. **Status is text, not chips.** A colored dot or icon plus a label (`Tag`): "● Wi-Fi",
   "✓ Granted". No filled chips.
5. **Stats are numbers, not tiles.** A row of `StatItem`s (label, big number, caption) split by
   vertical hairlines. Inline charts (mini bars, signal bars) sit next to the number.
6. **Lists are rows on the page.** `ListRow`s with a plain leading glyph / avatar, title, caption
   and trailing controls, separated by inset hairlines. Selection = one filled `primary` row.
7. **Nothing covers live content.** The phone stream is drawn as large as the page allows; its
   title, live indicator, stats and controls sit above it, in a plain rail beside it, or in a
   hideable side panel separated by a hairline. Never overlay chips or control bars on it.

## Tokens

### Color (light, the primary theme)

| Token | Hex | Use |
|---|---|---|
| `canvas` | `#E3E8F6` | sidebar and window background |
| `surface` | `#F7F8FD` | the page (everything right of the sidebar) |
| `surfaceRaised` | `#FFFFFF` | floating panels only: modals, toasts, popovers |
| `surfaceSunken` | `#ECEFF9` | legacy; do not use for wells (rule 1) |
| `line` | `#E2E6F2` (dark `#272B3B`) | hairline dividers |
| `lineStrong` | `#CDD3E5` (dark `#353A4E`) | outline of secondary buttons, dashed drop zones |
| `hover` | `#ECEFF9` (dark `#242838`) | transient hover wash on rows and plain buttons |
| `field` | `#EDF0F8` (dark `#232736`) | text input fill on the page |
| `primary` | `#5B7FDB` | the selected pill / row / sidebar item, primary button, progress |
| `primarySoft` | `#9DB2EC` | secondary chart series |
| `primaryInk` | `#FFFFFF` | text/icons on primary |
| `accent` | `#F4F3A6` | rare highlight (never a chip background on a card) |
| `accentInk` | `#1A1A1A` | text on accent |
| `ink` | `#16171C` | titles, primary text, line icons |
| `inkMuted` | `#8A90A6` | secondary text, captions |
| `inkFaint` | `#B9BED0` | disabled, separators, placeholder |
| `danger` | `#F0453A` | numeric badges, destructive, "live" dot |
| `success` | `#3CC48A` | connected dot |
| `chartRed` | `#E8473F` | secondary data series (like the BP chart) |
| `chartGrey` | `#C9CDDA` | tertiary data series |

### Color (dark)

| Token | Hex |
|---|---|
| `canvas` | `#12141C` |
| `surface` | `#1B1E2A` |
| `surfaceRaised` | `#252938` |
| `surfaceSunken` | `#161924` |
| `primary` | `#6E8FE6` |
| `primarySoft` | `#3E4F86` |
| `accent` | `#E8E69A` |
| `ink` | `#F1F2F7` |
| `inkMuted` | `#8C92A8` |
| `inkFaint` | `#4A5068` |

The rest are the same as light.

### Type

The font is **Outfit**, OFL licensed and stored in `design/fonts/`, with Regular 400, Medium 500, SemiBold 600 and Bold 700. Bundle it in every app.

| Style | Size / weight / tracking | Example |
|---|---|---|
| `display` | 34 / SemiBold / -0.5 | "170/80", big stat numbers |
| `title1` | 26 / SemiBold / -0.3 | hero card title "Dr. Camilo Tauregi" |
| `title2` | 20 / SemiBold / -0.2 | card titles "General Blood Test" |
| `headline` | 16 / SemiBold | list row title, screen title in top bar |
| `body` | 15 / Regular | |
| `label` | 13 / Medium | chip text, button text |
| `caption` | 12 / Regular, `inkMuted` | "32 years", "1 capsule, with meal" |

Desktop windows are larger, so the Mac and Windows apps may scale every size by 1.0 to 1.1. Never go below 11.

### Shape and spacing

- Page: side padding 40, page title `display` at the top, 28 below the header. Sections are
  40 apart; a full-width hairline with 32 above and below separates major groups.
- Radii: `xl` 32 (modals), `lg` 26 (dashed drop zones), `md` 18; rows and hover washes 12–14;
  pills = height/2.
- Elevation: the page is flat. Only floating panels get a shadow (one soft layer) plus a 1 px
  `line` outline.
- Icons: thin line icons with a 1.6 to 1.8 stroke and rounded caps. SF Symbols on Mac, Material
  Symbols *Rounded/Outlined* on Android and Windows. Filled only for the selected state and
  media transport.
- Type hierarchy: page title 34 / section title 20 / row title 15 Medium / label 13 Medium /
  caption 12. Hero device name 40 SemiBold.

## Components (same names in every app)

- **Page** is the standard screen: `PageHeader` (optional back chevron, `display` title, caption,
  trailing actions) and content on the page plane.
- **FlatSection** is a `title2` section title with optional caption and trailing link/control,
  then its content. No container.
- **Hairline** is a 1 px `line` divider (horizontal between groups, vertical between columns).
- **ChoicePicker** is a segmented choice without a track: plain labels (optionally with an
  icon), the selected one a filled `primary` pill.
- **ActionButton** is a plain icon with a label underneath (or inline), no tile; hover wash.
- **CircleButton** is a round icon button with no fill (hover wash). `primary` / `danger`
  variants are filled and used for one main control (play, send).
- **Pill buttons**: `primary` (filled), `secondary` (hairline outline), `plain` (tinted text),
  `danger` (filled red).
- **Tag** is inline status: colored dot or icon + label, no fill.
- **StatItem / StatRow**: label, big number (26 SemiBold), caption; items split by vertical
  hairlines. Optional inline `MiniBars` / `SignalBars`.
- **ListRow / RowStack**: rows on the page with plain leading glyph / avatar, title, caption and
  trailing controls, separated by inset hairlines.
- **ControlRow** is a muted fixed-width label on the left and a control on the right (phone
  controls).
- **SearchField / PillField** are pill-shaped `field` inputs directly on the page.
- **FlatSlider** is a 4 px `line` track with a `primary` fill and a small white knob.
- **Sidebar** is a slim `canvas` column of plain icons with labels; the selected one sits in a
  filled `primary` circle.

## Screen recipes

1. **Home**: greeting + this Mac's name, search and icon buttons on the right. Then a flat
   device header (link tag, platform, 40 pt device name, status line, Details / Send files; the
   header is a drop target), a `StatRow` (battery with mini bars, signal, transfers, last seen),
   a row of plain quick actions, a hairline, two columns of sections (Now playing,
   Notifications, Messages | Phone controls, Clipboard, Transfers), a hairline and the Devices
   list. With nothing paired the header becomes "Pair your phone" with the QR / Discover buttons.
2. **Device detail**: back chevron + device name as page title, tags, `StatRow`, then two
   columns of sections (Controls, Now playing, Shortcuts | System info, Addresses,
   Capabilities, Transfers).
3. **Lists** (notifications, messages, transfers, files, commands) are `RowStack`s directly on
   the page. Messages is a conversation list and the thread split by a vertical hairline.
4. **Choices** (appearance, ringer, stream resolution / frame rate, grid/list) use
   `ChoicePicker`.
5. **Live screen**: a bar above the stream (device name, "● LIVE 00:15", resolution and measured
   fps, screenshot, Start/Stop, panel toggle), the stream as large as possible on the page in a
   dark rounded frame, a plain rail of nav keys beside it, and a hideable side panel (hairline
   separated) with Stream settings (resolution, frame rate, quality slider; applied live) and
   Phone controls.
6. **Settings** is a form: each group has its title + description in a left column and its rows,
   separated by hairlines, on the right.
7. **Pairing**: a modal with the QR (white quiet zone), steps as plain numbered lines; the
   6-digit code as large numerals over short `primary` underlines.

## Motion

Use springs with damping around 0.8 and a 0.35 s response. Buttons scale to about 0.95 on press; the selected pill slides between options. Content crossfades and slides 8 to 12 px on screen change. Stat bars animate in with a staggered grow. Keep the motion subtle.
