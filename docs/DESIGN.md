# SimBridge design language

The main phone app follows Material 3 and the phone's own colours (Material You). This page is the
contract for new screens, so the app stays consistent.

## Places

Four places sit in the bottom navigation bar, in this order:

| Place | What it holds |
| --- | --- |
| **Messages** | Conversations: search, filters, swipe actions, multi-select. |
| **Calls** | The call list with filters (all, missed, voicemails). Call features are behind the gear, in Settings > Calls. |
| **SIM phone** | The SIM phone at a glance (battery ring, link, signal), six controls as tiles, then Connection, Phone and Tools. |
| **Settings** | The link state, then one row per section: Connection, Calls, Translation, Messages / Display and privacy, Backup, Updates, About. |

The app opens on **SIM phone**. Back from another place returns there.

Everything else is **one level down**: a page with a back arrow, opened from a list row. Back returns to
the page it was opened from, at the same scroll position. Each setting lives in one place; other pages link to it. No page
has its own tab bar. Pages swipe sideways between places, except Messages, where a sideways swipe
acts on a conversation.

## Building blocks (`ui/Design.kt`)

- **PageScaffold**: a small top bar (title, back arrow, actions) and a scrolling column with 16 dp
  margins. No large collapsing headers.
- **Group / GroupRow**: rows of one topic in one rounded container, 2 dp apart, with big corners at
  the ends of the group and small corners between rows, as in Android's own Settings. A row has a
  tinted round icon, a title, an optional summary, and a chevron when it opens a page.
- **Tile**: a switch the way Quick Settings shows one. It is filled with the primary container when
  on, plain when off, and shows a spinner while the SIM phone works on it. A long press opens the
  page with its details.
- **StatusPill**: a dot and a word for a state (connected, offline).
- **SwitchLine**: a switch with its text; the whole line can be tapped.
- **Card** (settings): heading, one line of text, controls. The text turns red when something is wrong.
- **ChipRow**: choices side by side that wrap.
- **Notice**: something to do now, with the button that does it.
- **Panel**: a rounded surface for free-form content (charts, maps, the dial pad).

## Colour

- Surfaces come from the colour scheme. Cards use `surfaceContainer`; the SIM phone card uses
  `surfaceContainerHigh`. Nothing uses elevation shadows.
- Colour means state, not decoration: `Status.ok` (green), `Status.warn` (amber) and `Status.bad`
  (error red) work in light and dark mode.
- Row icons use one tint per topic (`Tint`), at 14 % behind the icon. The tint is a hint only; the
  text always says the state.

## Spacing and type

- 16 dp page margins, 8 dp between items, 24 dp before a group label.
- Titles use `titleMedium`, summaries `bodyMedium` in `onSurfaceVariant`, group labels `labelLarge`
  in `primary`.

## Behaviour

- A switch on the SIM phone shows a spinner until the SIM phone confirms it. A failure shows a
  short message and the switch goes back.
- Changes that can cut the connection (mobile data, hotspot) ask first.
- With the fingerprint lock on, remote screen, USSD and switches ask for it (once per 2 minutes).

## The SIM phone app

Same look (`app/.../ui/Design.kt` has only the parts this app needs). It has no tabs.

- **First page:** one card with the one switch and one sentence that says what is true now, four rows
  (Main phones, Battery and quiet, Check, App and help) and *Pair a phone*.
- **When something needs the user** the card turns to the error colour, names the most important problem in one
  sentence and has the button that fixes it. `Needs.kt` decides what counts as a problem and in which order; it has
  tests. A phone that has just started is not an error.
- **Check** is the only page about status: every problem with its fix, then what is fine, folded away while there
  is a problem.
- **Icon colours:** one soft hue per group (`Tint`: main phones blue, battery teal, check green, help violet), turned a
  little towards the wallpaper's colour. Advanced rows have no hue. Red only when the user must act, never without words.
- Technical settings are under *Advanced* at the end of *App and help* and *Check*.
