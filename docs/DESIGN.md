# SimBridge design language

The main phone app follows Material 3 and the phone's own colours (Material You). This page is the
contract for new screens, so the app stays consistent.

## Places

Four places sit in the bottom navigation bar, in this order:

| Place | What it holds |
| --- | --- |
| **Messages** | Conversations: search, All and Unread, swipe actions, multi-select. Archived and starred are in the menu. |
| **Calls** | The call list, missed calls, voicemails, and what was recorded. A row opens a sheet (call with each SIM, message, block). |
| **SIM phone** | What the other phone does: one status card, four tiles, four rows. |
| **Settings** | How SimBridge behaves: search, then six rows (Connection, Calls, Messages, Notifications, Privacy, App and help). |

The app opens on **Messages** (on the setup guide until that is done). Back from another place returns there.
The **status chip** (signal and battery) is at the top of the other three places, so nobody has to go and look.

Everything else is a page with a back arrow, opened from a row. Back returns to the page it was opened from, at
the same scroll position. **Each setting has one home**; the search finds it also by older names (`SettingsSearch`:
add new settings there). Pages swipe sideways between places, except Messages, where a sideways swipe
acts on a conversation.

Rare things are behind one **Advanced** row at the end of a page, and only where there are any.

## Building blocks (`ui/Design.kt`)

- **PageScaffold**: a small top bar (title, back arrow, actions) and a scrolling column with 16 dp
  margins. No large collapsing headers. `onRefresh` adds pull to refresh; there are no refresh buttons.
- **Group / GroupRow**: the one list pattern. Rows of one topic in one rounded container, 2 dp apart. A row has an
  icon, a title, one short line, and an arrow when it opens a page. The line says **how it is set now**, not what
  the page is about.
- **GroupSwitch**: the same row with a switch; all of it can be tapped. **Choice**: one of several, with a round
  button. **GroupChoice**: a title with chips or fields under it. **Fold**: a row that opens what is under it.
- **Tile**: a switch the way Quick Settings shows one. It is filled with the primary container when
  on, plain when off, and shows a spinner while the SIM phone works on it. A long press opens the
  page with its details.
- **Notice**: something to do now, with the button that does it.
- **Panel**: a rounded surface for free-form content (a map, a chart).
- **StatusCard / StatusChip / LinkBanner** (`ui/SimStatus.kt`): the state of the SIM phone.

Two or three short choices are chips or `Choice` rows; more open a menu. Everything is saved at once, except
passwords, addresses and forms.

## Colour

- Material 3 with the phone's own colours. Surfaces come from the scheme; nothing uses elevation shadows.
- Strong colour only for what is selected, what is switched on, and the main button.
- **A dash of colour** (`ui/Hue.kt`): icons sit on a soft disc in one of five fixed hues, one per topic: connection
  blue, calls green, messages violet, privacy amber, battery and the app teal. They are always equally soft, move up
  to 15° towards the phone's own colour, and have a contrast of at least 4.5:1 on their disc (tested). Avatars use
  the same tones, one per person. No coloured cards or text.
- **Red only when the user must act** (`Status.bad`): the link is gone, calls can't ring, the battery is nearly empty.
  Amber (`Status.warn`) is "worth a look". When all is fine nothing is green, it is quiet.
- State is never shown by colour alone: there is always a word or another icon.

## Words

- The label comes first and is short. An explanation only when something costs money, can cut the link or deletes.
- Nothing says "On" or "Ready" when there is nothing to do. Checks that pass are folded away.

## Spacing and type

- 16 dp page margins, 8 dp between items, 24 dp before a group label.
- Page titles `titleLarge`, the status card `headlineSmall`, row titles `bodyLarge`, the second line `bodyMedium` in
  `onSurfaceVariant`, group labels `labelLarge` in `primary`.

## For everyone

- Touch targets are at least 48 dp. Icon buttons have a description; whole rows are one target for TalkBack.
- Text at 200 % wraps. Only the names under the tabs and the keypad stop at 130 %, because their size is fixed.
- Right to left: arrows flip; phone numbers (`numberText`), the keypad and the signal bars don't. A message reads in
  its own direction.
- From 600 dp wide there is a rail, from 840 dp two panes (`WideHome`).

## Behaviour

- A switch on the SIM phone shows a spinner until the SIM phone confirms it. A failure shows a
  short message and the switch goes back.
- Only what can cut the connection asks first: turning off mobile data, or the hotspot this phone is on.
- With the fingerprint lock on, remote screen, USSD and switches ask for it (once per 2 minutes).
- Android's own Phone app is where calls ring and where the SIM is chosen. The keypad in SimBridge is an extra.
- What is checked over and over uses `rememberTick`, which stops when the app is in the background.

## Looking at the screens without a SIM phone

Debug builds have a demo with invented data: `adb shell am start -n io.github.simbridge/.DemoActivity --es state ok`
(or `lost`, `battery`, `look`). It is in `phone/src/debug` and not in any release.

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
