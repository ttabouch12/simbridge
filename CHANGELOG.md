# Changelog

## SimBridge 2.14.1

- First version for Google Play: calls and texts only, see [the Google Play edition](docs/play-edition.md).
  It has a demo for people with one phone.
- SimBridge Gateway has an icon like the main app's.
- The text of the license is now inside both apps.

## SimBridge 2.14.0

The main changes since 2.13.1. More about some of them is in the beta sections below. **Update both apps.**

**New interface, in both apps**
- The main app opens on *Messages*. Signal and battery of the SIM phone are at the top of every tab.
- *SIM phone* is one status card, four buttons and four rows. When something is wrong, the card says what it is
  and has the button that fixes it.
- *Settings* has six rows and a search. Rare settings are under *Advanced*.
- *Keypad* on every phone, with your SIMs by name.
- *SimBridge Gateway* starts with one switch and says in one sentence how it is doing. *Check* shows what needs a fix.
- Updates now download by themselves on Wi-Fi only.
- The main app should open faster: Android compiles its code earlier.

**Privacy and security** (everything is off until you turn it on, except the encryption)
- *App lock* with fingerprint or PIN, in both apps.
- Saved texts and call transcripts are always encrypted on the main phone. They are converted once. Going back to an
  older version shows an empty list.
- *Private mode, auto-delete, wipe PIN, hide the screen*, and *connect only through the VPN*.
- GitHub builds every release again from the source and compares it with the published APKs. You can
  [check this yourself](docs/verify.md).

**Setup**
- Both apps have a setup guide that takes you through every step, from Shizuku to a free test call.

**Our own and open code instead of Google's**
- The main app has no closed Google code any more, in any edition, so all of it can be read and checked. It went from 65 MB to about 10 MB.
- *Pairing code:* SimBridge reads it itself. It asks for the camera when you scan; pasting the link still works.
- *Offline translation* uses the open models of Firefox, for all 19 languages. You download a language once
  (15 to 40 MB for each direction) under *Call translation*. Languages downloaded before are not used any more.
- *Suggested replies* are made by simple rules on the phone, in the app's 8 languages. A tap now puts the reply
  in the text field and doesn't send it right away.
- The voice filter of call translation runs on SimBridge's own code instead of a 26 MB library.

**Calls**
- *Choose the SIM in your Phone app:* with two SIMs, each has its own entry, such as "Turkcell SB". You can change
  the names. Turn the second one on once under *Calling accounts*; SimBridge shows you where.
- Fixed: the SIMs in the Phone app turned themselves off after a restart, and the SIM choice on SimBridge's own
  keypad was ignored for calls.

**Link between the phones**
- *Bluetooth backup:* pair the two phones once and turn it on once. Without Wi-Fi, SimBridge then connects over
  Bluetooth by itself, for calls in HD, texts and controls (not internet).
- *Wi-Fi Direct* is faster, and SimBridge leaves it when both phones are back on the same Wi-Fi.
- Fixed: changing the hotspot band failed (#35).

**More**
- *Never use 2G:* a switch for each SIM under *SIM phone > Mobile network and data*. Fake cell towers use 2G to
  listen in. Off by default: calls and texts can fail where only 2G reaches.
- *App notifications from the SIM phone* can now cover all apps at once, not only the ones you pick (*SIM phone >
  App notifications*). Calls, texts, system messages and silent notifications are left out.
- *About* has donation buttons again, now with Binance and Monero too. Thank you to everyone who has donated!
- *SIM without service:* the main phone gets a message when a SIM has had no service for 10 minutes. It can mean
  that someone moved your number to another SIM. You can turn it off with the other SIM phone notifications.
- *Hotspot only when needed* now also turns the hotspot off when the SIM phone is back on your home Wi-Fi and only
  your main phone uses the hotspot. If your main phone doesn't know that Wi-Fi, the hotspot comes back after 2 to 3 minutes (#34).
- After a restart or an update, SimBridge no longer asks you to open it once if your phone allows the microphone during
  calls without that. The warning that the microphone is off now only shows when it really is.
- *Check* says when your phone treats the SIM phone's hotspot like home Wi-Fi, so apps would sync over the SIM's data,
  and opens the setting to change it (#35).
- Fixed: the chosen network mode (5G, 4G...) wasn't shown on phones that list the network types by name, such as
  the Galaxy A56.

**Changed since the betas**
- Calls over Bluetooth use Opus, which needs about a third of the data, and the small gaps in them are gone.
- On another Wi-Fi than the SIM phone, Bluetooth takes over after about 25 seconds instead of 50.

**Removed**
- *Photo and file backup.* Copies you already have stay in the "SimBridge Backup" folder on the SIM phone.
- *Internet speed test* with fast.com. The speed test between the two phones stays.

**Good to know**
- On some tablets with a custom ROM, Android still refuses SimBridge's calls (#32).

## SimBridge 2.14.0-beta2

**Privacy and security** (new page in the main app's settings; everything is off until you turn it on)
- *App lock:* fingerprint or a SimBridge PIN, right away or after 1 or 30 minutes. Calls still ring and can
  be answered. Notifications can hide who wrote and what. After 5 wrong PINs you wait, and changing the
  phone's date doesn't skip it.
- *App lock for the SIM phone:* SimBridge Gateway has the same lock (*Advanced > App lock*). Calls and texts
  go on while it is locked.
- *Encrypted texts:* saved texts and call transcripts are now always encrypted on the main phone. Your texts
  are converted once, the first time you open this version. Going back to an older version shows an empty list.
- *Hide the screen:* blocks screenshots, screen recording and the preview in the recent apps.
- *Private mode:* one switch for both phones that turns off cloud translation, text forwarding, the iPhone
  link, update checks, block list updates, the internet check and the map.
- *Auto-delete:* texts, call transcripts and recordings older than a day, a week, a month or 3 months.
  Starred texts stay.
- *Wipe PIN:* typed on the lock screen, it erases SimBridge on both phones at once. It can also be sent as
  a text to the SIM phone: `SB <wipe PIN> wipe`. It also works during the wait after wrong PINs.
- *Erase after 10 wrong PINs:* off by default.
- *Connect only through the VPN:* SimBridge never talks to the SIM phone directly over the Wi-Fi you are on.
  The [remote access guide](docs/remote-access.md) now covers Headscale, NetBird and ZeroTier too.
- The README now lists everything that can leave your phones, cloud translation included, and there is a
  guide to [using SimBridge for privacy](docs/private-setup.md).

**Bluetooth and Wi-Fi Direct, by themselves**
- *Bluetooth backup is new and automatic.* Pair the two phones once, turn on *Bluetooth backup* once and leave
  Bluetooth on. When there is no
  Wi-Fi, SimBridge connects over Bluetooth in a few seconds and goes back when Wi-Fi returns. No more
  "Internet access" switch in the Bluetooth settings. It carries calls (in HD), texts and controls, not
  internet: Bluetooth only manages about 1 Mbit/s.
- *Wi-Fi Direct* opens on the same channel as the main phone's Wi-Fi when it can, which cuts delay and makes it
  faster. SimBridge now leaves it again when both phones are back on the same Wi-Fi.
- *Hotspot only when needed* and Wi-Fi Direct work again after a device left the hotspot. It used to stay
  listed as connected, so the hotspot never turned off.
- Fixed: changing the hotspot band failed with "Package android does not belong to 2000" (#35).
- With the screen on, the main phone notices within about 30 seconds that the SIM phone left the Wi-Fi. It
  could take minutes before.
- *Captions + voice* on a call without internet: the other person now hears your own voice, not silence.

**Proof of origin**
- GitHub now builds every release again from the source and compares it with the published APKs. Anyone can
  [check this](docs/verify.md). The fingerprint of the signing key is on that page too.

**Contact**
- *About* has a button to email the developer. The donation button is gone from the app.

**Removed**
- *Photo and file backup.* SimBridge Gateway no longer asks for access to all files. Copies you already have
  stay in the "SimBridge Backup" folder on the SIM phone: move or delete them yourself, a wipe doesn't.
- *Internet speed test* with fast.com. The speed test between the two phones stays.

Update both apps: the SIM phone needs this version for private mode and the wipe PIN.

## SimBridge 2.14.0-beta1

**First-time setup guide in both apps**
- SIM phone: one screen takes you through Wi-Fi, installing Shizuku, Wireless debugging, pairing and
  starting Shizuku, start after a restart, the app for your main phone, and pairing. Each step ticks
  itself. Open it again from *Setup guide* on the home screen.
- The guide downloads [thedjchi's Shizuku](https://github.com/thedjchi/Shizuku) for you, checks that it
  is signed by its developer, and links to the project. A Shizuku you already have keeps working.
- Main phone: the guide shows a code that installs the SIM phone's app, explains the permissions before
  asking for them, pairs the phones, sets up calls and battery, and ends with a free test call.
- Phones that are already paired don't see the guide after the update.

**Beta versions**
- The SIM phone has its own *Beta versions* switch on its home screen.
- The switch in the main app (*Settings > Updates*) now counts for both phones, also when it is turned
  off. If the SIM phone is away, it gets the change when it is back.

## SimBridge 2.13.1

- Fixed: the *Scan code* button closed the main app instead of opening the scanner (#35). Offline
  translation and suggested replies had the same problem.
- *Hotspot only when needed* now also turns the SIM phone's hotspot on when Wi-Fi is gone if you
  haven't saved a home or work Wi-Fi (#34).

## SimBridge 2.13.0

The main changes since 2.12.0. Details are in the beta sections below. Update both apps.

**Link between the phones**
- Switching between Wi-Fi and hotspot was rebuilt. Old connections no longer block new ones, and
  the main phone finds the SIM phone again faster.
- The main phone reconnects right away when the link drops while it sleeps.

**Calls**
- A call that comes in while the main phone is reconnecting rings there as soon as it is back. If
  it stays away, you get a missed call notification later (#29).
- A call answered on the SIM phone stops ringing on the main phone and stays on the SIM phone (#33).
- Calls that ring longer than 32 seconds are no longer cut off.
- New audio method *Direct + in-call stream* for Snapdragon phones where the other person can't
  hear you (#29).
- *SimBridge's own call screen* in Settings > Calls, for tablets and ROMs that don't list SimBridge
  under calling accounts (#32).

**New layout for both apps**
- One look for every page, fewer switches on the home screens, and settings grouped by topic.
- The SIM phone app says what is wrong and shows the button that fixes it.
- Better translations, above all Arabic, Persian and Russian.

**Remote screen**
- Pinch, rotation, live typing, screen recording, view-only mode, and less delay.

**Good to know**
- The main app's download is about twice as large, because it no longer unpacks libraries during
  the install. That failed on some ROMs (#32).
- If the first call after a quiet period doesn't arrive, turn off *Sleep between calls* on the SIM phone.
- On some tablet ROMs Android still refuses SimBridge's calls (#32).

## SimBridge 2.13.0-beta4

- An incoming call answered on the SIM phone itself now stops ringing on the main phone and stays
  on the SIM phone. Before, SimBridge took such a call over or ended it (#33).

## SimBridge 2.13.0-beta3

- The main app installs on ROMs that failed with "Failed to extract native libraries" (#32). The
  download is larger, the installed size is not.
- A call that arrives while the main phone is reconnecting now rings there as soon as it is back.
  Before, that call was lost and only the next one came through (#29). If the main phone stays
  away, it gets a missed call notification when it is back.
- The main phone reconnects right away when the link drops while it sleeps, instead of waiting for
  the next wake-up a few minutes later. A dead link is also noticed sooner.

## SimBridge 2.13.0-beta2

- Tablets and ROMs that don't list SimBridge under calling accounts: turn on *SimBridge's own call
  screen* in Settings > Calls. Calls then ring in SimBridge, without the Phone app (#32).
- Calls that ring longer than 32 seconds are no longer cut off. Before, the other phone could also
  keep ringing and refuse the next call as busy.
- A call that rang on the main phone is no longer reported as missed a second time.
- Calls on SimBridge's own screen are listed under Calls, and missed ones show a notification.
- SIM phone: a call it placed is still recognized when Android reports it before the SIM is known.
  If it can't be recognized, the call is ended instead of staying open, and the main phone says
  which setting to change (#29).

## SimBridge 2.13.0-beta1

**Switching between Wi-Fi and hotspot**
- Fixed the main reason the link got stuck: when an app reconnected, the old connection often
  stayed open, kept the port and the old key, and blocked the new one until a restart. This also
  broke the first pairing on some phones.
- The SIM phone checks every step of a switch. It joins the saved Wi-Fi first and only then turns
  the hotspot off. If your phone can't do both at once, it tries without the hotspot. If joining
  fails, the hotspot comes back and it tries again later instead of over and over.
- Saved networks that only accept WPA3 work too.
- The main phone notices within a few seconds that the SIM phone moved, asks every known address at
  the same time, and connects to the one that answers. Before, this could take minutes.
- Looking for a Wi-Fi Direct group no longer blocks a normal reconnect for 20 seconds.
- IPv6 address changes no longer cut a working link.
- Old Wi-Fi scan results and very weak signals no longer send the phones back to a place you left.
- The app shows when the SIM phone is moving to another Wi-Fi.

**New layout, main phone**
- SIM phone: battery ring, internet and signal at the top, six controls, then everything else
  grouped as Connection, Phone and Tools. New phones see the steps to pair instead of dead switches.
- Everything about the link between the phones is on one page, *Hotspot and Wi-Fi*. SIMs, data use
  and access points are on *Mobile network and data*.
- Calls opens on your calls, with filters for missed calls and voicemails. Call features moved
  behind the gear.
- Settings has separate pages for translation, backup, updates, and display and privacy.
- Back returns to the page you came from, at the place you had scrolled to.

**New layout, SIM phone**
- One status card says what is wrong, with the button that fixes it.
- Battery options and the technical settings have their own pages.
- Status bar icons are visible in light mode.

**Both**
- One look for every page: the same cards, switches and rows. Whole rows can be tapped, and choices
  wrap instead of breaking words.
- SIM phone app: stray quotation marks around about 150 texts are gone in Turkish, Spanish, French,
  Arabic, Persian and Russian. Arabic is corrected and Persian is complete.

## SimBridge 2.12.1-beta1

**Remote screen**
- New look: dark frame around the picture, a live status with delay and frame rate, large Back /
  Home / Recents keys, and everything else in a *More* sheet.
- Pinch with two or more fingers, mouse wheel, and right click for Back.
- Turns with the SIM phone's apps. Full screen turns this phone too, and the controls hide
  themselves after a few seconds.
- Type live: letters appear on the SIM phone as you type, including ğ, ş, Arabic and emoji.
- Record the screen to a video, open notifications or quick settings, or only watch.
- Less delay: the picture was always one change behind. Reconnecting is cleaner, and this phone
  stays awake while the remote screen is open.
- Both apps need this version for pinch, rotation, recording and the status bar buttons.

**Main phone**
- The same text sent twice within 15 minutes is no longer dropped as a copy.
- Texts cut off while sending are marked as failed, so they can be sent again.
- Scheduled texts wake the phone when they are due.
- Loading older texts no longer changes the preview or brings back archived chats.
- "The SIM phone's key changed" no longer stays after one mismatch.
- The lock for remote controls was missing a permission.
- Connection messages are translated; brand names are no longer translated.

**SIM phone**
- New audio method *Direct + in-call stream* for Snapdragon phones where the other person can't
  hear you (#29). Experimental.
- Picture messages that fail to download are tried again after 1, 5 and 30 minutes; if that fails
  too, the main phone is told.
- Android 11: sending texts, picking the SIM, and vibration for *Find my phone*.

## SimBridge 2.12.0-beta9

- SIM phone: with battery use set to *Restricted*, Android refuses to run SimBridge Gateway in the
  background, and the app crashed and restarted every half minute (seen on Evolution X, #29). It
  now stays quiet and shows a notification that opens the setting to choose *Unrestricted*.

## SimBridge 2.12.0-beta8

**SIM phone updates**
- The SIM phone could download an update, show "Installing" for ever and never install it, then
  download it again every hour when the main phone asked. The Shizuku install now waits for
  Android's answer, so a failure is caught: the reason goes to the main phones and the package
  installer is tried instead.
- If Android needs one tap on the SIM phone to allow the update, the main phones are told.
- If the update still isn't installed after 2 minutes, the "Installing" notice is replaced by the
  reason, and after 3 failed attempts at the same version the SIM phone waits a day before trying
  again instead of downloading it over and over.

## SimBridge 2.12.0-beta7

**Main phone updates**
- The self-update could stay on "Installing" for ever on some phones: Android never answered the
  install, or asked for a confirmation without showing it. After 60 seconds without an answer the
  app now opens Android's own "Update this app?" screen with the downloaded update (also from a
  "Tap to install" notification). A failed install now shows Android's reason and error code.
- Updating from beta6 or older still uses the old updater: install this version once by hand from
  the release page.

## SimBridge 2.12.0-beta6

**Security**
- iPhone link: calls on the Linphone account are only accepted from your own iPhone's full
  address. Before, a caller on another SIP service with the same username could have called out
  through your SIM.
- Other SIP apps now get their own account each, instead of the pairing password, and can't use
  control messages. *Remove linked SIP apps* cuts them all off. Apps linked before this version
  keep working until you choose *New key*.
- The ad-block dashboard and the file hand-over only answer the home Wi-Fi, hotspot, Wi-Fi Direct
  and VPN, never mobile data or a public address.
- Hotspot proxy: only hotspot clients can use it (not other devices on a Wi-Fi the SIM phone
  joined), and it can't reach the SIM phone itself or the local network.
- Texts in the browser: the login code works once, and changes after 20 wrong tries in total.
- A pairing link that would replace your current SIM phone now says so in red.
- New SECURITY.md with how to report a problem, and a privacy section in the README.

## SimBridge 2.12.0-beta5

**No call audio on Snapdragon Galaxy SIM phones (A52, M52, #21)**
- Some Snapdragon Galaxies sometimes fail to build the call's own audio route when a call is
  answered. Both sides then hear nothing and some networks hang up after about 16 seconds.
  If the caller's side is still silent 3 seconds after the call starts, the SIM phone now moves
  the call to the speaker and back, which rebuilds the route. If that doesn't help, the call
  stays on the speaker (the SIM phone's own output stays muted).
- The SIM phone no longer plays the caller out loud on Qualcomm phones where One UI ignores the
  normal mute: the earpiece is silenced in the audio hardware itself while a call is bridged.

## SimBridge 2.12.0-beta4

**Setup without a computer**
- SIM phone: when Shizuku isn't running, *Start Shizuku without a computer* walks through Wi-Fi,
  Developer options, the thedjchi Shizuku (starts by itself after a restart), pairing with the
  phone's own wireless debugging, Start, Allow and Start on boot. Each step ticks itself.

**Bluetooth backup, guided**
- Settings > Backup links shows the three Bluetooth steps (SIM phone sharing, paired, Internet
  access) with live ticks, one-tap pairing with the SIM phone, and a shortcut to the setting
  Android only lets you turn on yourself.

**Also**
- iPhone testers wanted: see the pinned issue. The iPhone app is the same as in beta3.

## SimBridge 2.12.0-beta3

**iPhone**
- Calls on an iPhone with the free Linphone app: the SIM phone also signs in to a free
  sip.linphone.org account and rings your iPhone, which Linphone wakes with a push even when it
  is closed, at home or away. Calls from the iPhone go out through the SIM. Texts can arrive as
  Linphone chats. Set it up on the SIM phone: home screen, iPhone.
- First version of a SimBridge iPhone app (texts and SIM phone controls), built unsigned for
  AltStore / SideStore. Calls stay in Linphone for now: ringing a closed app on iPhone needs
  Apple's paid push service.

**Reliability**
- The SIM phone now tells you when it restarted and is waiting for its PIN (Samsung's and
  Google's 72-hour inactivity restart does this to a phone left alone): one alert through your
  Forward texts destinations, before anything else can run.
- Check everything shows locked restarts, whether Shizuku starts by itself after a restart,
  battery restrictions and Wi-Fi calling on the SIM phone, each with a button that opens the
  right page on the SIM phone.

**Battery**
- Battery-saving 4G/5G (Hotspot page): 4G while idle, 5G only while hotspot devices or
  downloads use the data. 5G costs about 6-11 % more battery.

**Calls and texts**
- Reply with message: decline an incoming call from the Phone app with a text, sent through the
  SIM phone.
- Settings: how to use WhatsApp with the SIM number on the main phone (companion device).

## SimBridge 2.12.0-beta2

**Wi-Fi Direct backup link (new, on by default)**
- When the two phones end up on different Wi-Fi networks (the main phone joined another Wi-Fi,
  the SIM phone is elsewhere), they now connect to each other directly over Wi-Fi Direct. The
  main phone keeps its own Wi-Fi for internet. Tested at over 400 Mbit/s between the phones.
- No pairing or popups: both phones derive the link's name and password from the pairing.
- The SIM phone only runs it while a main phone is missing, in short windows with a growing
  pause, and stops it a minute after the phones meet on normal Wi-Fi again. The main phone moves
  back to normal Wi-Fi by itself.
- Most phones can't run Wi-Fi Direct and the hotspot at the same time. When SimBridge runs the
  hotspot (Places) and nobody is on it, it pauses it for a short try and turns it back on if no
  main phone joins.

**Settings → Connection → Backup links**
- Switches for Wi-Fi Direct and Bluetooth backup, with what each one is for.
- Bluetooth backup is now labelled for calls and texts only: Bluetooth tops out around
  1-2 Mbit/s.

## SimBridge 2.12.0-beta1

**Calls reach the main phone more reliably**
- The main phone keeps its link to the SIM phone alive while it sleeps (a light alarm and every
  screen-on refresh it). Before, a long sleep could leave it unregistered and calls rang only on
  the SIM phone.
- The SIM phone keeps a main phone registered while its connection is alive, even if a refresh
  is late.
- Includes the 2.11.1 fix: the SIM phone's answering machine can no longer pick up a call that
  never showed on the main phone.

**Battery**
- The SIM phone can sleep between calls (new tile, on by default). It used to keep its CPU awake
  all the time. Calls, texts and the main phone still wake it.

**Bluetooth backup link**
- New tile on the SIM phone page. The SIM phone shares its connection over Bluetooth; pair the
  phones once and turn on "Internet access" for the SIM phone. When Wi-Fi is down, calls, texts
  and controls keep working over Bluetooth (slower, about 1-2 Mbit/s).

**Forward texts**
- Also forward missed calls (new switch).
- Commands by text: control the SIM phone by SMS when Wi-Fi is down ("SB PIN status",
  "hotspot on", "where" and more). Off by default, protected by a PIN.

**SIM phone app**
- New home screen in the same design as the main phone app. Settings for other SIP apps and the
  inherited gateway options are under Advanced.
- Updates show download and install progress in a notification, and the SIM phone now follows
  the main phone: it updates when the main phone runs a newer version.

## SimBridge 2.11.1

- Fixed: an incoming call could be answered by the SIM phone's answering machine without ever
  ringing on the main phone. The main phone told the SIM phone it was ringing as soon as the call
  arrived, before Android had shown it. Now it does so only once Android has had time to check the call
  (spam filter, blocked numbers) and the call is really ringing on the main phone.
- The SIM phone keeps its log in a file (up to 2 MB) so missed calls can be traced afterwards.

## SimBridge 2.11.0

**Ad blocking for every device on the SIM phone's hotspot**
- Runs on the SIM phone using Shizuku (no root required) and covers every device on its hotspot, SimBridge or not.
- Native dashboard in the SIM phone tab: switch, live status, pause for 1, 5 or 30 minutes, overview with a 24-hour chart, top sites, devices and DNS servers, live query log with search; tap a site to allow or block it.
- Block lists (StevenBlack by default, suggested HaGeZi and OISD lists, your own lists), allow/deny rules (exact, wildcard, regex), deep CNAME inspection, local DNS and CNAME records, upstream DNS choice and blocking modes.
- Pi-hole compatible API and a browser dashboard at `http://pi.hole:8080`.
- Falls back to the normal hotspot if anything goes wrong. Uses more battery while on.
- Or use your own Pi-hole server (v6, e.g. over Tailscale): status, daily numbers, pause, and recently blocked sites with an allow button.

**Download manager on the SIM phone**
- Web links, magnet links and .torrent files (libtorrent). Web downloads resume after a dropped connection.
- Progress, speed, time left and peers; pause, resume, retry and remove.
- Save the files to Downloads/SimBridge on the main phone over the hotspot or the same Wi-Fi.
- Settings: Wi-Fi only (default), only while charging, speed limits, how many at once, keep sharing finished torrents (off by default).

**Forward texts to chat apps**
- The SIM phone sends received texts to Telegram, WhatsApp (free through CallMeBot), Discord, Slack, ntfy, Gotify, Pushbullet, Matrix or any webhook, even when the main phone is off or away.
- Filters by sender and words in the text, a test button per destination, and retries for a day.

**Photo and file backup to the SIM phone**
- Backs up chosen folders to "SimBridge Backup" on the SIM phone's storage or SD card, on Wi-Fi while charging or by hand, sending only new or changed files.
- Every file is checked with SHA-256 by the SIM phone; optionally free space on the main phone after the first backup, removing only confirmed files.

**Call audio on Qualcomm/Samsung phones (Galaxy A05s, A52 and similar)**
- Automatic notices when the SIM phone's audio system refuses the uplink or delivers a silent downlink, and switches method in the same call.
- Echo canceller on the SIM phone removes your own voice when the phone loops it back into the call. It only turns on when it measures that echo and switches itself off if it would slow the audio down.

**Texts on the SIM phone**
- Keep all texts on the main phone or only the last year, 3 months or month; the SIM phone keeps everything and *Load older* in a chat fetches history.

**Updates like an app store**
- Stable or beta channel, downloads only on Wi-Fi, skip a version, changelog in the notification with install/skip buttons. The update's signature must match the installed app.

**Also**
- SIM phone app in 8 languages (English, Turkish, Spanish, French, Russian, Arabic, Persian, Chinese), following the phone or the per-app language.
- About page (Settings > About): credits and licenses, source code, Ko-fi, and a hidden surprise.
- The default texting app check sees SimBridge correctly.
- Fixed text wrapping on the ad-blocking pause buttons and the speed test results.

## SimBridge 2.11.0-beta6

- Fixed: on some phones (Galaxy A52) beta5 made call audio silent in both directions and the call
  dropped after a few seconds. The new echo canceller could hold up the audio threads. It now
  never blocks them, does its heavy checks far less often, and switches itself off for the call
  if it would slow the audio down (`echo=off(slow)` in the levels log).

## SimBridge 2.11.0-beta5

**Call audio on Qualcomm/Samsung phones (Galaxy A05s, A52 and similar)**
- Automatic now notices when the SIM phone's audio system refuses the uplink, also on builds whose
  log tag carries the module name ("AHAL: AudioStream"), and switches to hybrid in the same call.
  Before, the check saw nothing there and the other person couldn't hear you.
- New echo canceller on the SIM phone: when the phone loops your own voice back into the call's
  downlink (you hear yourself in the main phone), the gateway now removes it. It only kicks in
  when it measures that echo, so other phones are untouched. The audio levels log shows its state
  (`echo=removing delay=… erle=…`).

## SimBridge 2.11.0-beta4

**Download manager on the SIM phone** (SIM phone tab > Downloads)
- Paste a web link or a magnet link (or a link to a .torrent file). The SIM phone downloads it;
  torrents use libtorrent. Web downloads resume after a dropped connection.
- Progress, speed, time left and peers, with pause, resume, retry and remove.
- Save the files to this phone (Downloads/SimBridge) over the hotspot or the same Wi-Fi.
- Settings: Wi-Fi only (on by default), only while charging, speed limits, how many at once,
  and whether to keep sharing finished torrents (off by default).

**Forward texts to chat apps** (SIM phone tab > Forward texts)
- The SIM phone itself sends received texts to Telegram, WhatsApp (free through CallMeBot),
  Discord, Slack, ntfy, Gotify, Pushbullet, Matrix or any webhook. They arrive even when the main
  phone is off or away.
- Filters by sender and by words in the text (for example only one-time codes). Test button for
  each destination. Failed sends are retried for a day.

**Also**
- New About page (Settings > About): credits and licenses, source code, Ko-fi, and a hidden surprise.
- The default texting app check sees SimBridge correctly.
- Fixed text wrapping on the ad-blocking pause buttons and the speed test results.

## SimBridge 2.11.0-beta3

**Ad blocking dashboard built into the app** (SIM phone tab > Ad blocking on the hotspot)
- Native screen instead of a web page: switch, live status, pause for 1, 5 or 30 minutes.
- Overview with animated numbers, a 24-hour chart, query types and top sites, devices and DNS servers.
- Live query log with search and filters; tap a site to allow or block it.
- Lists: one-switch protection levels (Pi-hole default, HaGeZi Light / Pro, OISD, threat intelligence,
  Samsung and Xiaomi trackers), add any list, live update progress.
- Domains: allow or block exact names, wildcards and regexes. Devices on the hotspot with names.
  Local DNS and CNAME records. All DNS settings. Search, backup and restore, clear the log.
- Faster forwarding for hotspot traffic.

## SimBridge 2.11.0-beta2

**Ad blocking for every device on the SIM phone's hotspot** (main phone: Settings > Ad blocking on the hotspot)
- Works like Pi-hole, but runs on the SIM phone itself: nothing to install or set up on the devices,
  any phone, tablet or laptop on the hotspot is covered. No root: it uses Shizuku.
- Block lists (StevenBlack by default, plus suggested HaGeZi and OISD lists), allow and deny rules
  (exact, wildcard, regex), deep CNAME inspection, local DNS records, `pi.hole`, choice of upstream
  DNS, blocking modes, query log, 24-hour statistics, pause.
- Full dashboard in the browser: `http://pi.hole:8080` from the hotspot, or "Open dashboard" on the
  main phone. Pi-hole compatible API.
- Uses noticeably more battery on the SIM phone while the hotspot is on: all hotspot traffic passes
  through SimBridge. Off by default; if anything goes wrong the hotspot falls back to normal by itself.

## SimBridge 2.11.0-beta1

**Photo and file backup to the SIM phone** (Settings > Photo and file backup)
- Pick any folders: photos, videos, any files. Backups run on Wi-Fi while charging (or Back up now),
  sending only new or changed files to "SimBridge Backup" on the SIM phone's storage or SD card.
- Every file is checked: the SIM phone answers with the SHA-256 of what it wrote.
- After the first backup you're asked once whether to free space; *Free up space* stays in settings
  and only removes files the SIM phone confirms it has.

**Texts on the SIM phone** (Settings > Texts on this phone)
- Keep all texts, or only the last year, 3 months or month on this phone. The SIM phone keeps them
  all; in a chat, *Load older* brings older ones back.

**Ad blocking with your Pi-hole, anywhere** (Settings > Ad blocking)
- Shows whether this phone is protected right now, today's numbers, pause for 5 minutes, and
  recently blocked sites with *Allow*. Works with Pi-hole v6 reached through Tailscale.

**Updates like an app store**
- Stable or beta channel, downloads only on Wi-Fi, skip a version, a notification with what's new
  and Install / Skip buttons, download progress, and a check that the update is signed with the
  same key as the installed app.

**SIM phone app in 8 languages**
- All its texts now follow the phone's language (or the one picked for the app in Android's
  settings): English, Turkish, Spanish, French, Russian, Arabic, Persian, Chinese.

## SimBridge 2.10.0

The call translation update, plus operator messages before answer. Details per test build below
(2.10.0-beta1 to 2.10.0-rc1).

**Translation**
- **Natural voices:** translations can be read by free Gemini voices (your Gemini key) instead of the
  robotic phone voice, matched to each speaker (male or female). Speech starts with the first
  finished sentence.
- **Gemini Live Translate** (experimental, free tier): speech-to-speech in a voice like the speaker's.
- **Faster:** 250 ms pause by default, nonstop talkers translated in ~3 s chunks, smaller (AAC)
  uploads, Groq gpt-oss-20b as the default translator, faster speech when translations pile up.
- **Ignore background voices** (on by default): a speech detector (Silero VAD) instead of loudness,
  quiet background speech skipped, unsure Whisper pieces dropped, junk lines skipped.
- **No translation loop:** the translation in your ear no longer leaks back into your mic and gets
  translated again; it goes quiet when you talk over it.
- **Translate button** now appears even when call audio arrives a moment after the call connects.
- **Readable transcripts** with full-contrast colors.

**Calls**
- **Operator messages before answer** ("the number you called can't be reached") now reach the main
  phone, with captions when translation is on.
- **Gateway:** phones whose official call-audio streams are silent (seen on a Galaxy A52) switch to
  Direct telephony automatically (#21).

**App**
- APKs about half the size (native libraries stored compressed).
- Unit tests for the translation logic and early media, no build warnings, CI retries on Maven rate limits.

## SimBridge 2.10.0-rc1

Release candidate for 2.10.0.

- **Operator messages before answer reach the main phone.** When you call out and the network plays
  a message before anyone picks up ("the number you called can't be reached"), the SIM phone now
  passes it on (SIP early media, 183 Session Progress) and the main phone plays it. With translation
  on, captions start right away and translate the message; nothing is spoken over it.
- **Smaller downloads:** native libraries are stored compressed, so the APKs are about half the
  size (Android unpacks them at install).
- Fixed: voice-matched translation could take a high voice for a low one (an octave error in the
  pitch detection), picking a male voice for a female caller.
- Unit tests for the translation logic (noise filter, echo guard, chunking, pitch), a gateway test
  for early media, fewer build warnings, and CI retries when Maven Central rate-limits downloads.

## SimBridge 2.10.0-beta4

- **Gateway: no audio at all on some phones (#21).** With *Cellular audio* on *Automatic*, some
  audio HALs accept the official call-redirection streams but deliver pure silence, so neither side
  hears anything. The gateway now checks the caller's audio 4 seconds into the call; if it is
  digitally silent, it moves the whole call to *Direct telephony* in the same call and remembers it
  for that phone (until the next system update). The log says `switched the call to direct telephony`.

## SimBridge 2.10.0-beta3

Faster translation in real calls.

- **Shorter wait after someone stops talking:** 250 ms instead of 450 ms by default (the new speech
  detector makes a short wait safe). The *Fast / Normal / Patient* choices are now 250, 450 and 800 ms.
- **Smaller chunks for nonstop talkers:** about 3 seconds (at most 6) instead of 5 (at most 8), so
  you hear them sooner.
- **Smaller uploads:** speech is sent to Groq as compressed AAC, about 8 times smaller than before,
  so it arrives sooner on mobile data or weak Wi-Fi.
- **Faster default translator:** new installs use Groq gpt-oss-20b, about twice as fast as 120b.
  If you picked 120b yourself, it stays; switch in Settings > Translation.

## SimBridge 2.10.0-beta2

Second beta of the new call translation, from the first test calls.

- **No more translation loop:** the translation played into your ear could reach the microphone
  and be translated back to the caller. SimBridge now learns how loud that leak is and only
  translates your mic when you are clearly the one talking. Lines your mic "heard" that repeat a
  translation just played to you are dropped too.
- **Talk over a nonstop caller:** when you start talking, the translation in your ear drops to a
  low volume, and your own words still get through.
- **Faster with people who don't pause:** speech is translated in chunks of about 5 seconds (at
  most 8) cut at a breath, instead of waiting for a pause that never comes. When translations pile
  up, they are spoken faster to catch up.
- **Translate button missing in some calls:** when the call audio arrived a moment after the call
  connected, translation (and its floating button) never started. It now starts as soon as the
  audio is there.
- **Free services only:** ElevenLabs (paid) is removed. Gemini voices and Gemini Live Translate
  use the free tier of your Gemini key; the phone's own voice stays as the offline choice.
- **Readable call transcripts:** text in saved transcripts now uses full-contrast colors, and the
  translation is as large as the original.

## SimBridge 2.10.0-beta1

Beta for testing the new call translation. It is a pre-release, so apps don't update to it by
themselves: install it from the release page.

- **Natural voices** (Settings > Translation > Voice for translated speech): translations can now be
  read by **Gemini** voices (your Gemini key) or **ElevenLabs** (its own key) instead of the robotic
  phone voice. The voice follows each speaker: a male or female voice picked from how they sound.
  Speech starts with the first finished sentence while the rest is still being translated.
- **Your own voice in Turkish**: with ElevenLabs you can record about 30 seconds of your voice once
  (*Record my voice*); the caller then hears your translated words in a clone of your voice. Cloning
  needs a paid ElevenLabs plan; only record your own voice.
- **Gemini Live Translate** (experimental switch): speech-to-speech translation in a voice like the
  speaker's, for both sides of the call, translating while people talk. It runs a couple of seconds
  behind and the voice match can vary.
- **Ignore background voices** (on by default): a speech detector (Silero VAD) replaces the loudness
  threshold, speech much quieter than the main talker on each side (TV, people nearby) is skipped,
  pieces that Whisper itself is unsure about are dropped, and the translator leaves out words that
  weren't meant for the call.
- Fixed a CI test that failed now and then when a network port was released late.

## SimBridge 2.9.4

Both apps update themselves from 2.9.3 on (Settings > App > Updates).

- **One-way calls on some Qualcomm SIM phones** (#9, e.g. Galaxy A05s): the phone's audio chip
  refused the official call-audio stream, so the other side heard nothing, and *Direct telephony*
  worked but echoed your own voice back. With *Cellular audio* on *Automatic*, SimBridge Gateway
  now checks the audio chip's errors right after a call starts. If it refused the stream, it sends
  your voice the direct way and keeps the clean caller audio ("hybrid"), within the same call, and
  remembers it for that phone. If you switched to *Direct telephony*, switch back to *Automatic*.
  Thanks to @xii69 for the detailed logs.
- **Tailscale over mobile data** (#15, by @shayu123654): with Wi-Fi off, the main phone connects to
  the configured remote address when your VPN routes it.
- **Choose which SIM phone alerts notify you** (#16, by @shayu123654): in the SimBridge Gateway
  chat, turn off kinds of alerts (unplugged, low battery, restarts, Shizuku, data limit, updates,
  other). They still appear in the chat.
- Release checksums are read even when the file has no line breaks.

## SimBridge 2.9.3

Update both apps by hand once more: from this version on, both update themselves.

- **Updates install by themselves.** SimBridge downloads new releases from GitHub, checks them
  against `SHA256SUMS.txt`, and installs them with Android's package installer, never during a
  call. Android asks once to allow updates from SimBridge; after that they install silently.
  Settings > App > Updates shows progress and has an *Install update* button.
- **The SIM phone updates itself too.** SimBridge Gateway checks once a day and installs silently
  through Shizuku (or with one tap the first time without it). The main phone shows the SIM
  phone's version and an *Update SIM phone now* button.
- **Hide from Recents** (#12): Settings > App keeps SimBridge off the Recents screen; the icon,
  notifications and connection stay.
- **Simplified Chinese** for both apps, thanks to @shayu123654 (#11). Its new strings and 37 older
  ones (translation settings, display modes) are now translated into every language.

## SimBridge 2.9.2

Update SimBridge on the main phone (the gateway only gets a new version number).

- **Microphone on Samsung phones** (#9): some phones, such as recent Galaxy models with Galaxy AI
  call features, give other apps silence on the voice-call microphone. When the microphone stays
  silent, SimBridge now tries the plain microphone and then the voice-recognition source, keeps
  echo cancelling on, and remembers the source that works for the next call.
- **"The other side can't hear you" warning:** if every microphone source stays silent during a
  call, a notification says what usually blocks it and opens the privacy settings.
- **Microphone test** in *Check everything*: tap Test to check that SimBridge gets sound and from
  which source.

## SimBridge 2.9.1

Update both apps. Pairing is kept.

- **Light, dark and AMOLED black:** Settings > App > Display: follow the system, always light,
  always dark, or pure black for OLED screens. Changes apply at once on every screen.
- **Call transcripts:** every translated call is saved with what each side said and its
  translation. Read, share or delete them in Calls > Call transcripts (can be turned off there).
- **Microphone fix:** on some calls the other side couldn't hear you. SimBridge now asks Android
  for the microphone before opening it, and reopens it when Android silences it, when it returns
  pure silence for 3 s, or when the audio system drops it.
- **Translation on the lock screen:** answering from the lock screen with translation on now opens
  the captions page over the lock screen, and the call notification shows the newest line (the
  floating bubble can't draw over the lock screen).
- **Test call:** Calls > Test call. The SIM phone calls you after 10 s and repeats your voice, so
  you can test calls, the lock screen and translation without a second phone. Needs the 2.9.1
  SimBridge Gateway.

## SimBridge 2.9.0

Update both apps. Pairing is kept.

- **Tablets as main phones (Android 14+):** on a tablet or any device without Google's Phone
  app, SimBridge now rings with its own full-screen call screen (answer, decline, mute, speaker,
  keypad, translation) and has its own dial pad in the Calls tab. Texts work without being the
  default texting app; the settings that need one are hidden there. The app no longer asks the
  store for phone hardware.
- **Read on one, quiet on all:** with several main phones paired, opening or marking a chat read on
  one phone marks it read on the others and clears their notification. Needs the 2.9 SimBridge
  Gateway on the SIM phone.
- **Big-screen layout:** on tablets, foldables and landscape phones a side rail replaces the
  bottom bar. From 840 dp wide every place is list + detail side by side: conversations and the
  open chat, the SIM phone's controls and the selected tool, calls and voicemail, settings
  sections and the open section.
- **Full screen or notification only:** on tablets, choose how calls ring (Settings > Calls).
  *Check everything* asks for the full-screen permission when it's needed.
- **Every contact:** main phones also get the SIM phone's contacts (all its accounts and the SIM
  card) for names and the new-message picker, on top of their own Google contacts.
- **Dialer like Google's Phone app** (tablets): a full keypad page with letters on the keys,
  matching contacts as you type, a big green call button and SIM choice on dual-SIM phones.
  **USSD codes** (`*123#`) typed there run on the SIM phone and their reply (and menus) show on the
  same page.
- **Calls ring like WhatsApp** on tablets: full screen when the tablet is locked, a pop-up with
  Answer and Decline while you use it (or notification only, if you choose). Answering from the
  pop-up opens the call screen; bigger buttons on the call and translation screens.
- **Internet status:** next to *Connected*, the SIM phone tab shows whether the SIM phone has
  internet and its ping to 1.1.1.1 (or Google).
- **Speed test with fast.com:** both the main phone's and the SIM phone's internet tests now use
  Netflix's fast.com servers (parallel streams, like the site) and show where the servers are;
  latency is a real ping to 1.1.1.1.
- **Battery estimate from the battery's meters:** time left and time to full come from the SIM
  phone's charge counter and average current, so they show at once, follow real use and survive
  app restarts. "Fully charged" at 100 %.
- **Remote screen:** the SIM phone stays upright while controlled (touch didn't line up in
  landscape) and the clipboard is shared both ways; the paste button types the main phone's
  clipboard on the SIM phone.
- **Motion:** rows and tiles spring when pressed, tiles square their corners as you touch them,
  pages use Material shared-axis and fade-through transitions.
- Fixes: the internet check no longer holds up USSD or texts; tablets drop calling accounts left
  by older versions; the call screen stays open while an outgoing call starts.
- Wi-Fi details work on newer Android without location access.
- Test call for developers: `adb shell am broadcast -n io.github.simbridge.gateway/io.github.sparkcyf.voicesipagent.app.AdbControlReceiver --es op test-call`
  rings every main phone and echoes your voice back.
- Up to 4 phones and tablets can be paired at once (scan the same pairing code on each); calls
  ring on all of them and texts reach all of them.

## SimBridge 2.8.0

Update both apps. Pairing is kept. This release includes the 2.7 redesign, which was not released on its own.

### Why the hotspot was slow: Wi-Fi 6
On a Galaxy A56 hotspot with **Wi-Fi 6** turned on, a Pixel 9 joined with a very strong signal
(−32 dBm) but its send rate was stuck at **8 Mbps** (it can do 1200). A direct test between the two
phones, with no internet involved, moved only about **1 Mbps** from the Pixel to the SIM phone.
Every download needs small replies sent back, so browsing, speed tests and calls were all slow,
and only a reboot of both phones sometimes cleared it. The 2.4 / 5 / 6 GHz band made no difference.

After turning off **Wi-Fi 6** in the SIM phone's hotspot settings (Hotspot > Advanced), the same
link came up as Wi-Fi 5 at **702 / 866 Mbps**.

- **Fix:** on the SIM phone open *Hotspot > Advanced* and turn off *Wi-Fi 6*.
- *Check everything* now spots this: when the link is Wi-Fi 6 with a strong signal but a send rate
  under 30 Mbps, it tells you to turn Wi-Fi 6 off.
- Other things this ruled out: the carrier (the hotspot does not use a separate tethering APN) and
  the band. If your carrier does slow down tethered traffic, use *Carrier-friendly sharing* below.

### New look (2.7)
- A bottom bar with **Messages, Calls, SIM phone and Settings**. Each tool on the SIM phone has its
  own page, and settings are a short list of sections instead of tabs.
- Quick-Settings-style tiles for mobile data, hotspot, battery saver, remote screen, ring and restart.
- A design system (`docs/DESIGN.md`): Material 3 with your wallpaper colours, rounded grouped
  lists and clear on/off states.

### Calls
- Fewer gaps and less delay: Wi-Fi low-latency locks on both phones during a call, a gentler
  jitter buffer that catches up without big jumps, and no more Wi-Fi scans during a call.
- **Last call card:** how much audio went missing and how good the link was, with a tip.

### SIM phone and hotspot
- **Check everything:** one page that finds what is wrong and links to the fix.
- **Wi-Fi links:** signal, band and speed of both phones' Wi-Fi.
- **Hotspot band** (5 / 2.4 GHz / auto) and hardware acceleration switch.
- **Smart hotspot:** turns off when both phones share a Wi-Fi and nobody uses it, back on when
  Wi-Fi is gone.
- **Carrier-friendly sharing:** an optional web proxy on the SIM phone (port 8118) for carriers
  that slow down hotspot traffic. *SIM phone's own internet* speed test shows whether you need it.
- **Night mode:** mobile data off and battery saver on at night on the SIM phone.
- **Monthly data limit:** a text at 80 % and 100 %.
- **Main phones:** see how many phones and tablets are connected.

### Main phone
- **Quick Settings tiles** for the SIM phone's hotspot, mobile data and battery saver.
- **Voice notes:** hold the mic in a chat to record and send one.
- **Reactions:** select a message and react with an emoji.

## SimBridge 2.6.0

Update both apps. Pairing is kept.

- **SimBridge voicemail:** when you don't answer, the SIM phone takes the call, plays your greeting
  and a tone, and records the message (up to 2 minutes). It arrives as a message from the caller
  with the recording (play it in the chat) and its words written out (cloud or on-device speech,
  as set for call translation). Turn it on in Dashboard > Controls > Calls; it rings for the
  no-answer time first (25 s if that is off).
- **Call screening:** for unknown or hidden numbers the SIM phone answers, asks who is calling and
  why, and shows you what they said in a notification just before your phone rings. The caller
  hears a waiting tone meanwhile. Note: a screened call counts as answered for the caller.
- Both spoken texts can be changed (Dashboard > Controls > Calls > Edit what callers hear).

## SimBridge 2.5.0

Update both apps. Pairing is kept.

### Main phone
- **No more doubled texts:** every text from the SIM phone carries an id, and a resend of one that
  already arrived is dropped (ideas from SMS Gateway for Android's message ids).
- **Rules and spam filter** (Settings > Messages): per sender, keyword or SIM choose *always alert*,
  *silent*, *archive* or *block*. Unknown promotions with links go to Archived.
- **Quiet hours with VIP contacts** (Settings > Calls): texts stay silent and calls don't ring at
  night, except for the people you pick.
- **App notifications from the SIM phone** (Dashboard > Controls): pick apps such as your bank;
  their notifications arrive as messages.
- **Suggested replies** in a chat (full build, made on the phone).
- **Fingerprint lock** for remote screen, USSD and switches, and a **history** of what was changed
  on the SIM phone (Settings > App).
- **Encrypted backups:** set a password when exporting (AES-256-GCM); rules, quiet hours, VIP list
  and swipe choices are included now.
- **Charge limit** (80–95 %) and **daily report** switches on the dashboard.

### SIM phone (gateway)
- Resends can't run twice when the main phone registers twice in a row.
- **Hotspot works while on Wi-Fi:** it leaves Wi-Fi and tries again.
- **Watchdog:** restarts itself after a crash or when the system stops it, and tells the main phone.
- **Daily report** at 9:00: battery, signal, data used, anything waiting.
- **Audit log** of remote changes, and **app notification forwarding** (notification access is
  granted through Shizuku).

## SimBridge 2.4.0

Update both apps. Pairing is kept.

### Main phone
- **Messages work like Google Messages / Gmail:**
  - **Swipe** a conversation: read / unread, archive, delete or pin. Choose what each direction does
    in Settings > Messages. Delete shows **Undo**.
  - **Select several** (long-press, then tap): pin, archive, read / unread, delete, block, select all.
  - **Pinned** conversations stay on top; **Archived** ones leave the list until a new text arrives.
  - **Filters:** All, Unread, Archived, Starred. **Search** also looks inside messages; a
    conversation has its own search too.
  - **Links, e-mail addresses and phone numbers** in texts open when tapped; one-time codes copy.
  - **Long-press a message:** copy, star, forward, details, delete (several at once).
  - **Send later:** hold Send and pick a time. Waiting texts show above the keyboard and can be
    cancelled; they go out when the SIM phone is reachable.
- **Faster call translation:**
  - Words appear **while they are spoken** (cloud speech), and the translation is written out as it
    arrives instead of all at once.
  - The next sentence is recognized while the previous one is translated.
  - Long sentences end on a shorter pause; the default pause is now "Fast".
- **Battery time left** for the SIM phone on the dashboard, from its real drain (or time to full).

### SIM phone (gateway)
- **Hotspot comes on by itself when Wi-Fi is lost** (with home/work Wi-Fi set up and its switch on),
  also after a restart away from home, so the main phone can always reach it.
- Time-left estimate from the measured drain of the current discharge.
- The 20 % low-battery alert was sent twice; now once at 20 % and once at 10 %.

## SimBridge 2.3.0

Update both apps. Pairing is kept.

### Main phone
- **Dashboard is the home screen.** Swipe between Messages, Overview, Controls, USSD, Data, Places
  and Speed; the tabs sit at the bottom, within thumb reach. Settings also swipes between its tabs.
- **Control the SIM phone's screen**, scrcpy-style: hardware H.264 video and direct touch input over
  one encrypted, tamper-proof (AES-GCM) connection on the LAN.
  - The SIM phone's screen can stay dark while you control it.
  - Quality presets (Fast / Balanced / Sharp), optional sound, screenshots, full screen.
  - Buttons for back, home, recent apps, volume, power and typing.
  - Blind PIN unlock: the lock screen is hidden from screen capture, so the PIN is typed for you.
- **USSD like the phone's own dialer:** the network's answer appears in a popup-style card, and menus
  can be answered (Reply / Cancel). Works on networks that refuse background USSD ("-1").
- **Home and work Wi-Fi:** pick networks saved on the SIM phone or nearby, edit them, hidden password.
  When the main phone sees one, the SIM phone joins it and turns its hotspot off; when it leaves, the
  hotspot comes back.
- **Speed test:** ping, download and upload between the phones, and to the internet.
- **Missed calls** on the Overview with call back; **home-screen widget** with link state, battery
  and signal.
- **One-time codes** in texts are copied for your keyboard to paste, with a *Copy* button in the
  notification.
- **Mobile data details:** 30 days per day and the apps that used most.
- Switches show a spinner and confirm at once; colored on/off badges.
- Fixed: the same text could arrive twice after a reconnect.

### SIM phone (gateway)
- **Remote hotspot fixed** (it was refused as "no permission"); a clear message when the phone can't
  host a hotspot while it is on Wi-Fi.
- **Low-battery alerts** at 20 % and 10 %, sent to the main phone.
- New control operations for the features above (screen stream, USSD menus, saved Wi-Fi networks,
  data detail, speed test).

## SimBridge 2.2.0

### Main phone
- **Live call translation** for relayed calls (Settings > Call translation):
  - **Captions:** the caller's words appear translated in a floating window over the call screen
    (or tap Translate in the call notification for full screen).
  - **Captions + voice:** your words are also spoken to the caller in their language.
  - 19 languages (Turkish, English, Arabic, Persian, Russian, Ukrainian, French, German, Spanish and more).
  - Free engines: Groq GPT-OSS 120B / 20B, Cerebras GPT-OSS 120B, Google Gemini 2.5 Flash-Lite,
    or on-device (ML Kit, full build only). Speech recognition: Groq Whisper or on-device.
  - Options: pause length, read the caller's translation to you, large text, on-device only.

## SimBridge 2.1.0

Updating from 2.0 keeps the pairing. Coming from 1.x? Pair once with the QR code (see 2.0.0 below,
which 2.1 includes).

### Main phone
- **New layout:** Messages, Dashboard and Settings tabs.
- **Dashboard** with a live picture of the SIM phone: every SIM (number, carrier, eSIM, signal),
  data used today / this month, devices on its hotspot, **network mode** per SIM (5G / 4G / 3G / 2G),
  **APN** list, choice and new APNs (experimental), **find my SIM phone** (location → Maps).
- **Carrier voicemail:** unanswered calls go back to the carrier after 15 / 25 / 40 s.
- **"Does it work on my phone?"** audio test call, with a one-tap compatibility report.
- **Texts in a browser** on your computer (HTTPS on the LAN, 6-digit code, session cookie).
- **Caller names on the SIM phone** (contact names sent from the main phone; can be turned off).
- **Away from home:** optional VPN address of the SIM phone (Tailscale / WireGuard).
- **Update check** once a day (off in the FOSS build).
- **Languages:** Arabic, Farsi, French, Russian, Spanish, Turkish (and English), with right-to-left
  layout and a per-app language setting (Android settings → Apps → SimBridge → Language).
- **FOSS build** (`SimBridge-FOSS`) without Google code, for F-Droid: pair by scanning the code with the
  camera app or by pasting the link.
- **Contacts & remote access** and **Updates** cards in Settings.
- Backups now include pictures.

### SIM phone (gateway)
- **Any SIP app** (Linphone on iPhone/Mac/Windows/Linux, Acrobits, Zoiper): QR setup for Linphone,
  account details for others. Calls ring on every registered app and phone.
- **OLED saver** in the power saver: dark theme and 60 Hz.
- Remote network mode, APN, location and hotspot-device list for the dashboard.
- Usage access and location are granted through Shizuku automatically.
- Shows caller names from the main phone's contacts in its own alerts.

### Docs and distribution
- Guides: [Shizuku setup by phone maker](docs/shizuku-setup.md), [remote access](docs/remote-access.md),
  [compatibility list](docs/COMPATIBILITY.md) with a GitHub report template.
- Store listings (fastlane) and [store guide](docs/stores/README.md): Obtainium, IzzyOnDroid,
  F-Droid, Yuki, Orion Store.

### Fixes
- Texts and missed-call alerts are no longer lost while the main phone is away: anything a phone
  didn't confirm is kept and resent when it reconnects.
- A phone that disconnects is dropped at once instead of up to 20 minutes later.
- Connections that don't log in within 30 s are closed, and large messages are only accepted after
  login (a device on the Wi-Fi could block the phones before).
- Old SIP stack, transport and SRTP settings that no longer did anything were removed; the unused
  native pjsua2 module was deleted.
- Replies (status, USSD) go only to the phone that asked.
- OLED saver: early test builds also switched to black & white and a lower resolution, which could
  leave the screen unreadable. It is now dark theme and 60 Hz only, and turning it off undoes the
  older changes.
- Tests for the MMS encoder/decoder, phone-number matching, keep-alives and dropped connections.


## SimBridge 2.0.0

### Security (breaking: pair the phones again once)
- **QR pairing.** The SIM phone shows a code with its key fingerprint and a random password; the main
  phone scans it (Google code scanner, or paste the `simbridge://pair` link). The password field is gone.
- **SIP over TLS** (port 5063, TLS 1.3) with the gateway's EC key **pinned** on the main phone. The
  gateway key lives in the Android Keystore; the main phone keeps its pairing encrypted with its own
  Keystore key.
- **SRTP** (AES_CM_128_HMAC_SHA1_80, SDES keying) on every call; unencrypted audio is refused.
- **Digest on every call and text** with single-use nonces. In-call requests are only accepted from the
  phone that owns the call. Forged UDP requests are challenged, not executed.
- **LAN only:** the gateway refuses public addresses and anything arriving over mobile data.
  Plain SIP/UDP (port 5062) is off unless *Allow other SIP apps* is turned on.
- Generic mDNS name (`SimBridge-xxxxxx`); *New key* unpairs every phone at once.

### New
- **HD voice:** 16 kHz linear PCM (L16) between the phones, resampled to the cellular call; G.711 fallback.
- **Picture messages and group texts (MMS)**, with SimBridge Gateway as the SIM phone's default SMS app.
  Pictures are resized to fit carrier limits; group chats show who said what.
- **Delivery reports:** *Sent* and *Delivered* under each text.
- **Missed calls while offline** are added to the Phone app's call history, with a *Call back* notification.
- **Call blocking** at the SIM phone, plus hidden numbers; blocked calls are logged as blocked.
- **SIM phone dashboard:** signal, network, battery, data, hotspot, uptime.
- **USSD codes** (balance, data left) from the main phone.
- **Remote control:** battery saver, mobile data, hotspot (experimental), *Ring it* (find the SIM
  phone), *Restart link*.
- **Call recording** on the main phone: a *Record* button in the call notification and an *always
  record* option. AAC files in Recordings/SimBridge.
- **Dual SIM:** per-SIM calling accounts (*SIM 1*, *SIM 2*), SIM labels on texts, replies on the
  line a conversation came in on.
- **Several main phones** (up to four): calls ring on all of them, the first to answer wins and the
  others show *answered elsewhere*; texts reach every phone.
- **Wear OS / Android Auto:** conversation notifications (long-lived shortcuts) and car messaging
  support.
- **Backup:** export / import texts, blocked numbers and settings as JSON.

### Faster and lighter
- Registration every 10 minutes over TLS, with a CRLF keep-alive every 2 minutes (was every
  2 minutes over UDP). Fixed keep-alive answers being held back, which made the link reconnect every
  few minutes.
- The power saver restricts apps in one batched shell run, eight at a time (seconds instead of a
  minute).
- Startup tries the last working address before the router, and gives up on a refused address at
  once instead of waiting.
- First call after a restart or update: if Android kept the microphone from SimBridge, a
  notification turns it on with one tap.


## SimBridge 1.1.0

- **SimBridge can be the default SMS app** on the main phone: "Message" buttons in other apps open
  it (with the text pre-filled), the Phone app's *Reply with message* sends through the SIM, and texts
  are stored in the system SMS database with no adb step. (Google Messages can't send on a SIM-less
  phone, so it can't be used to reply.)
- **Ultimate power saver** options on the SIM phone: *No sounds*, *No vibration*, *Keep the screen
  off*. Each setting is restored exactly when the power saver is turned off.
- **Quieter calls on the SIM phone**: local keypad beeps for your key presses are silenced during
  bridged calls. Where Android allows it, the modem's voice volume is set to 0 too.
- **Instant reconnection after a gateway restart**: a call or text from a phone the gateway doesn't
  know yet gets a password challenge instead of being refused, so there's no wait for the next
  check-in.
- Deleting a conversation in SimBridge also deletes its copies in the system SMS database.

## SimBridge 1.0.0

First release of SimBridge, based on voice-sip-agent-selfhost (see [`docs/upstream/CHANGELOG.selfhost.md`](docs/upstream/CHANGELOG.selfhost.md)
for earlier history).

### New: SimBridge app for the main phone (`phone` module)
- Calls ring in the **system Phone app** through a Telecom calling account (incoming and outgoing,
  call history, contact names, keypad DTMF, mute/speaker/Bluetooth).
- **Messages-style texting**: conversations, contact photos, bubbles, notifications with Reply and
  Mark as read, send status with retry, new chat from contacts.
- Optional copy of relayed texts into the **system SMS database**, so they show in Google Messages or
  the default SMS app (needs one `adb shell appops set io.github.simbridge WRITE_SMS allow`).
- **Automatic discovery** of the gateway over mDNS (`_simbridge._udp`), with a fallback to the
  hotspot's gateway address and the last address that worked. Reconnects after network changes.

### Gateway (SIM phone)
- Advertises itself over mDNS. No IP addresses needed.
- **Fixed silent calls over the SIM phone's hotspot**: SDP/Contact now use the local address on the
  main phone's network instead of the default route's.
- SIP `MESSAGE` relay of texts from the main phone, with contact names on incoming texts and calls.
- Status alerts as texts: reboot, Shizuku down/back, battery low, unplugged.
- No call screen and no full-screen wake-ups while the main phone is connected (as default phone app).
- Companion power-saver profile, new Material 3 interface, registrar password editor.
- New app ID `io.github.simbridge.gateway`, so it installs alongside upstream builds.
