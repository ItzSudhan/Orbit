# Orbit design system ("Periwinkle")

Reference: `design/reference.png`. Every client (Mac SwiftUI, Android Compose, Windows Compose
Desktop) implements these same tokens and components so the apps read as one product.

The feel: soft, friendly, airy. A lavender canvas, white "pillow" cards with very large
corner radii, one strong periwinkle blue used for hero cards, black type, and a pale yellow
accent used sparingly for chips and highlights. Circular white icon buttons with thin
line icons. Generous padding. No hard borders, no heavy shadows, no glassmorphism or
gradients-for-the-sake-of-it.

## Tokens

### Color (light, the primary theme)

| Token | Hex | Use |
|---|---|---|
| `canvas` | `#E3E8F6` | window / screen background |
| `surface` | `#F7F8FD` | cards, list containers |
| `surfaceRaised` | `#FFFFFF` | circular icon buttons, chips on cards, search field |
| `surfaceSunken` | `#ECEFF9` | inner wells inside a card (e.g. day pills, segmented track) |
| `primary` | `#5B7FDB` | hero cards, selected pill, progress, active states |
| `primarySoft` | `#9DB2EC` | inner strip on a hero card (the "Slots" band), secondary bars |
| `primaryInk` | `#FFFFFF` | text/icons on primary |
| `accent` | `#F4F3A6` | yellow chip/badge background (rating chip, status chip) |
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

- Radii: `xl` 32 (hero and screen-level cards), `lg` 26 (normal cards), `md` 18 (inner wells, list rows), `pill` = height/2 (chips, day pills, segmented control, search).
- Circle buttons are 44 to 52 dp in diameter, `surfaceRaised` fill, with a 20 to 22 line icon in `ink`. On a primary card the fill is white and the icon is ink.
- Spacing scale: 4, 8, 12, 16, 20, 24, 32. Card inner padding is 20 (mobile) or 24 (desktop). The gap between cards is 12 (mobile) or 16 (desktop).
- Elevation: practically flat. At most a 1-layer shadow `rgba(40,55,110,0.06)`, 20 blur, y 8, used on cards only. No borders.
- Icons: thin line icons with a 1.6 to 1.8 stroke and rounded caps. SF Symbols on Mac, Material Symbols *Rounded/Outlined* on Android and Windows. Don't use filled icons, except for a selected state.

## Components (same names in every app)

- **OrbitCard** is a `surface` card with radius `lg`. It takes optional `tone = primary | surface | accent`, and `primary` flips the text to `primaryInk`.
- **HeroCard** is a primary card with radius `xl`. Top left: a small yellow `StatusChip`. Then a caption-style eyebrow ("Connected via Wi-Fi"), a `title1` device name and a stat line ("82% · charging"). Top right: a white `CircleButton` with ↗. It can hold a device illustration or glyph on the right side. Optional bottom band: a `primarySoft` rounded strip (the "Slots" band) holding a row of pills, for example quick actions.
- **CircleButton** is round, white or `surfaceRaised`, with a line icon. It can carry an optional `danger` count badge at its top right.
- **IconTile** is a circle button with a label underneath, like the Cardiologist/Dentist row. It's used for feature shortcuts in a horizontally scrolling row or in a grid.
- **StatusChip / Pill** is a pill with `accent` background and `accentInk` text, or `surfaceRaised` + ink. Selected = `primary` fill + white.
- **DayPill / SegmentPill** is a tall rounded pill with a small caption on top and a number or label below. Selected = `primary`. Use it for the segmented choices (transport: Auto / Wi-Fi / BT / Relay), for time pickers like the shutdown delay, and for tabs inside a screen.
- **StatTile** is a small square-ish `surface` card. Top left: an icon in a sunken circle. Top right: a value ("170/80" style, `headline`). Bottom: a label. Optionally it shows a mini bar chart of thin rounded vertical bars in `primary`/`chartRed`/`chartGrey`, like the blood pressure tile. Use it for battery history, signal strength, transfer speed and network. Badge variant: a danger count circle at top right ("Lab Results 2").
- **ProgressRing** is a thin arc ring with "2/4"-style text inside, like the "Today's Progress" card. Use it for transfers and battery.
- **ListRow** is a row inside a card with a leading checkbox or icon circle, a `headline` title, a `caption` subtitle and a trailing element. Separate rows with a hairline `surfaceSunken` divider and inset the divider.
- **SearchField** is a pill-shaped `surfaceRaised` field with a leading magnifier and `inkFaint` placeholder.
- **TopBar** has a back CircleButton on the left, a centered `headline` title and an action CircleButton on the right. Its background is transparent over `canvas`.
- **Greeting header** shows an avatar circle (device glyph), a "Welcome back 👋" caption and a `title2` name. On the right is a bell CircleButton with a red dot when there are unread notifications.
- **Floating segmented switch** is a dark/grey pill holding two circles where the selected one is white, as at the bottom of the medication screen. Use it as a view toggle.
- **BottomNav (mobile)** is a floating pill bar of `surfaceRaised` circles, and the selected item is a filled `primary` circle. The desktop apps use a **Sidebar**, a slim column on `canvas` of circle buttons with labels, with the selected one filled `primary`.

## Screen recipes

The layout patterns come straight from the reference:

1. **Home / Dashboard** (reference: middle phone + "Personal Card").
   - Greeting header: "Welcome back" + this device's name, and a bell.
   - SearchField ("Search actions, files, devices…"). It filters the actions.
   - IconTile row of the main features: Files, Clipboard, Remote, Screen, Media, Messages…
   - HeroCard for the active paired device. It shows the name, the platform, the link type chip ("Wi-Fi"/"Tailscale"/"Bluetooth"/"Relay") and the battery. Its bottom band holds quick-action pills: Ping, Find, Send file, Clipboard, Lock.
   - A masonry/bento grid of tiles. The Battery StatTile has a mini bars chart. The Transfers tile has a ProgressRing. The Notifications tile has a count badge. The "Now playing" tile is a `primary` hero-ish tile with a large ↗ CircleButton. The Clipboard tile shows the last text. The Screen tile has a yellow accent chip.
   - Other paired devices appear as further smaller hero-like cards below, like the "Cardiologist Dr. John" card.
2. **Device detail** (reference: "Personal Card" phone) has a TopBar, an identity card row, and a bento grid of every capability as StatTiles with icon circles.
3. **Lists** (notifications, messages, transfers, files, commands) use the reference medication-list pattern: a white rounded container, ListRows with leading round check/icon, a caption line and a trailing visual.
4. **Schedules/choices** use DayPill rows (power delay, transport preference, quality presets).
5. **Live screen / video** uses the reference video-call screen. The stream fills a large rounded card on a `primary` frame. There's a "● 11:45"-style live chip top left, the TopBar is over the primary, and a floating controls bar sits at the bottom.
6. **Pairing** shows a big hero card with the QR code and the 6-digit code in DayPill-style digit boxes.

## Motion

Use springs with damping around 0.8 and a 0.35 s response. Cards scale to 0.97 on press. Content crossfades and slides 8 to 12 px on screen change. Stat bars animate in with a staggered grow. Keep the motion subtle.
