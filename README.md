# SimBridge

<p>
  <a href="https://ko-fi.com/ttabouch12"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Support me on Ko-fi" height="36"></a>
  <a href="docs/donate.md#binance"><img src="docs/images/donate/binance.svg" alt="Support me on Binance" height="36"></a>
  <a href="docs/donate.md#monero"><img src="docs/images/donate/monero.svg" alt="Support me with Monero" height="36"></a>
</p>

**Use your phone's SIM on another phone, over Wi-Fi. No root, no server, no cloud.**

SimBridge turns an Android phone that holds a SIM card (the **SIM phone**) into a pocket gateway for a
second Android phone without a SIM (the **main phone**). Calls and texts on the SIM's number are relayed
to the main phone, and the main phone makes calls and sends texts through the SIM, either over the SIM
phone's own hotspot or over any Wi-Fi network the two phones share.

On the main phone it feels native. Calls ring in the **system Phone app** in HD voice, with its call
screen, call history, contact names and keypad. Texts, picture messages and group chats appear in a
Google Messages-style app, and can optionally be copied into your **default Messages app** too. A
**Dashboard** tab shows the SIM phone live (signal, battery, data used, hotspot devices) and controls
it remotely: network mode, APN, USSD codes, mobile data, find my phone. Everything between the phones
is **encrypted** (TLS + SRTP) and locked to the phones you paired with a QR code.

It also works beyond one Android phone: **iPhones and computers** can use the SIM through Linphone or
any SIP app, texts open in a **browser on your computer**, several main phones can ring at once, and
a VPN (Tailscale, Headscale, WireGuard and others) makes it work **away from home**. Available in English, Arabic,
Chinese, Farsi, French, Russian, Spanish and Turkish.

Talking to someone in another language? **Live call translation** shows the caller's words in your
language in a floating window during the call, and can speak your words to them in theirs: 19
languages, free cloud engines or fully on-device.

[**⬇ Download the latest release**](../../releases/latest) ·
[Get it with Obtainium](docs/stores/README.md#obtainium) ·
[Compatibility list](docs/COMPATIBILITY.md) ·
[How it works](#how-it-works) · [Setup](#setup) · [Changelog](CHANGELOG.md) · [Tablets](#tablets) · [Call translation](#call-translation) · [FAQ & troubleshooting](#troubleshooting) ·
[Disclaimer](DISCLAIMER.md)

<p align="center">
  <img src="docs/images/simbridge-messages.png" width="200" alt="Messages: the app opens here, with the SIM phone's signal and battery at the top">
  <img src="docs/images/simbridge-sim-phone.png" width="200" alt="SIM phone page: one status card, four buttons and four rows">
  <img src="docs/images/simbridge-calls.png" width="200" alt="Calls: all, missed, voicemail and recorded">
  <img src="docs/images/simbridge-settings-hub.png" width="200" alt="Settings: six rows and a search">
</p>
<p align="center">
  <img src="docs/images/simbridge-keypad.png" width="200" alt="Keypad with your SIMs by name">
  <img src="docs/images/simbridge-adblock.png" width="200" alt="Ad blocking on the hotspot: switch, pause, overview, query log, lists, domains">
  <img src="docs/images/simbridge-downloads.png" width="200" alt="Downloads: web and magnet links downloaded by the SIM phone">
  <img src="docs/images/simbridge-forward-texts.png" width="200" alt="Forward texts: send received SMS to Telegram, WhatsApp, Discord and more">
</p>
<p align="center">
  <img src="docs/images/simbridge-gateway.png" width="200" alt="SimBridge Gateway on the SIM phone: the setup guide">
  <img src="docs/images/simbridge-gateway-check.png" width="200" alt="SimBridge Gateway: Check shows what needs a fix, with the button for it">
</p>
<p align="center">
  <img src="docs/images/simbridge-locked.png" width="200" alt="App lock: SimBridge asks for a PIN or fingerprint">
  <img src="docs/images/simbridge-privacy.png" width="200" alt="Privacy and security: app lock, erase after 10 wrong PINs, hide the screen">
  <img src="docs/images/simbridge-wipe.png" width="200" alt="Auto-delete and the wipe PIN">
  <img src="docs/images/simbridge-gateway-lock.png" width="200" alt="The SIM phone's app has its own lock">
</p>

---

## Why?

Some people want to carry one phone but can't, or don't want to, put their SIM in it. For example:

- **Your main phone can't use your local mobile network.** It may be an imported or travel phone that
  isn't registered for use in your country, or one that lacks your carrier's bands. Keep the SIM in a
  cheap, compatible phone in your bag. That phone shares its mobile data as a hotspot and relays calls
  and texts. Your main phone uses only Wi-Fi.
- **Two numbers, one phone in hand.** Leave a second line (work, home country, a local tourist SIM) in
  a spare phone and still answer it from your main phone.
- **A home line that follows you around the house.** Leave the SIM phone on a charger where reception
  is best, and use the main phone anywhere on your home Wi-Fi.

> **The motivating setup:** a SIM phone (a Samsung Galaxy A56) lives in a bag, plugged into a power
> bank, with its hotspot on. A Pixel 9 with **no SIM** joins that hotspot for internet. SimBridge rings
> the Pixel's own Phone app for calls to the SIM's number, sends texts both ways, and the A56's screen
> never turns on.

SimBridge does **not** modify IMEIs, clone SIMs, or connect the main phone to any cellular network. The
main phone only ever uses Wi-Fi. See the [disclaimer](DISCLAIMER.md).

## Features

| | |
|---|---|
| 📞 **Calls in the system Phone app** | Incoming calls ring with the normal call screen, contact name and ringtone. Outgoing calls go from the Phone app's keypad or contacts. Calls appear in the call history. |
| 🎧 **HD voice** | 16 kHz wideband audio between the phones (L16), falling back to normal phone quality (G.711) when needed. |
| 🛡️ **App lock, wipe PIN, private mode** | Lock both apps with a fingerprint or PIN, hide them from screenshots, delete old texts by themselves, and erase SimBridge on both phones with a PIN or a text. Saved texts are encrypted. See [Privacy and security](#security--privacy). |
| 🔒 **Encrypted and paired** | Pair once by scanning a QR code. Signalling runs over **TLS** pinned to the SIM phone's key, audio over **SRTP**, and every call or text needs the paired password. Mobile-data and internet addresses are refused. |
| 💬 **Texts, pictures and group chats** | A Google Messages-style app: conversations, contact photos, bubbles, notifications with **Reply** and **Mark as read**, **Sent / Delivered** reports, picture messages (MMS) and **group texts**. |
| 📼 **Voicemail and call screening** | Unanswered calls leave a message that arrives written out; unknown callers can be asked who they are before your phone rings. |
| 🧹 **Rules, spam filter, quiet hours** | Choose who always alerts, stays silent, is archived or blocked; promotions go to Archived; quiet hours let only VIP contacts through. |
| 🔔 **App notifications from the SIM phone** | Your bank or carrier app on the SIM phone? Its notifications arrive as messages on the main phone. |
| 🛡️ **Watchdog, daily report, charge limit** | The gateway restarts itself after a crash, sends a morning health text, and can stop charging at 80–95 %. |
| 👆 **Swipe, select, pin, archive, search** | Swipe a conversation (you choose what each direction does), select several for one action, pin, archive, star, search inside messages, tap links and phone numbers, and **send later** by holding Send. |
| 📥 **System SMS integration (optional)** | Make SimBridge the **default SMS app**: "Message" buttons in Contacts and other apps open it, the Phone app's *Reply with message* sends through the SIM, and texts are saved to Android's SMS database. Or keep Google Messages as default and just copy relayed texts into it (read-only). |
| 📵 **Missed calls while offline** | Calls the SIM phone gets while the main phone is out of reach are added to the Phone app's history with a *Call back* notification. |
| 🚫 **Call blocking** | Block numbers (and hidden callers). The SIM phone rejects them before they ring. With SimBridge as the default SMS app, numbers blocked in the Phone app are included too. |
| 📶 **SIM phone dashboard** | The home screen (swipe between pages), with a live picture of the SIM phone: signal and network for every SIM, battery, **data used** today and this month, **devices on its hotspot**, **network mode** (5G/4G/3G/2G), **APN** list and new APNs, **USSD codes** with menu replies, **find my phone** (location on a map, or *Ring it*), and remote switches (battery saver, mobile data, hotspot, restart). |
| 🖥️ **Remote screen** | See and control the SIM phone from the main phone, scrcpy-style: live H.264 video, touch, keys, volume and power, optional sound, screenshots, full screen. Its own screen can stay dark. Encrypted and tamper-proof on the LAN. |
| 🏠 **Home and work Wi-Fi** | When the main phone sees a saved network, both phones move to it and the hotspot turns off; it comes back when you leave. |
| 🔑 **One-time codes** | Codes in incoming texts are copied for your keyboard, with a *Copy* button in the notification. |
| ⚡ **Speed test, widget, missed calls** | Ping and speed between the phones; a home-screen widget with link, battery and signal; recent missed calls with call back. |
| 🍏 **iPhone and computers** | Any SIP app can use the SIM phone too: Linphone (iPhone, Mac, Windows, Linux) sets itself up from a QR code; Acrobits or Zoiper by hand. Texts also work in a **browser on your computer** (served by the main phone). |
| 📼 **Carrier voicemail** | Unanswered calls are handed back to your carrier after 15, 25 or 40 seconds, so its voicemail or call forwarding takes them. |
| 🌍 **7 languages** | English, Arabic, Farsi, French, Russian, Spanish and Turkish (main phone app). |
| 🌍 **Live call translation** | Captions of the caller's words in your language, in a floating window over the call screen. Optionally your words are spoken to them in their language. 19 languages (Turkish, English, Arabic, Persian, Russian, French, German, Spanish…). Free engines: Groq, Cerebras, Google Gemini, or on-device (Google ML Kit). See [Call translation](#call-translation). |
| 🎙️ **Call recording** | A **Record** button in the call notification, or record every call. Recordings are saved on the main phone (Recordings/SimBridge). |
| 📱📱 **Dual SIM and several main phones** | With two SIMs, each has its own entry in your Phone app, such as *Turkcell SB*, and you can change the names; texts reply on the line they came in on. Pair up to four main phones: calls ring on all of them, the first to answer gets the call. |
| ⌚ **Watch and car friendly** | Conversation notifications work on Wear OS and Android Auto (read aloud, reply by voice). |
| 💾 **Backup** | Export texts, blocked numbers and settings to a file, and import them on a new phone. |
| 🔍 **Finds the SIM phone automatically** | mDNS/DNS-SD (`_simbridge._udp`), the last address that worked, and the hotspot's gateway address. No IP addresses to type. |
| 🌙 **Quiet SIM phone** | While the main phone is connected, the SIM phone shows no call screen, its screen stays off and its call audio is muted. |
| 🔋 **Ultimate power saver** | One switch on the SIM phone turns off Bluetooth, location and scanning, and puts every other app to sleep (in seconds). Optional extras: **no sounds**, **no vibration**, **keep the screen off** and an **OLED saver** (dark theme, 60 Hz). Turning it off restores every setting exactly. |
| 🔁 **Survives reboots** | Starts by itself. Status messages ("SIM phone restarted", "Shizuku stopped", "battery low", "unplugged") arrive as texts from "SimBridge Gateway". |
| ⬇️ **Download manager on the SIM phone** | Paste a web link or a magnet link on the main phone; the SIM phone downloads it (torrents via libtorrent), then save the files to the main phone over the local network. Wi-Fi only and charging-only options, speed limits, optional seeding. |
| 📨 **Forward texts to chat apps** | The SIM phone itself sends received texts to Telegram, WhatsApp (via CallMeBot), Discord, Slack, ntfy, Gotify, Pushbullet, Matrix or any webhook, with sender and keyword filters. Works even when the main phone is off. |
| 🚫 **No root, no server** | Everything runs on the two phones. Nothing goes through the internet unless you set that up yourself. |

## How it works

```
┌────────────────────────────┐        Wi-Fi / SIM phone's hotspot        ┌─────────────────────────────┐
│  SIM phone                 │ ◄──────────────────────────────────────► │  Main phone (no SIM)        │
│  "SimBridge Gateway"       │   SIP over TLS (port 5063, pinned key)    │  "SimBridge"                │
│                            │   SRTP audio (AES-128, 16 kHz L16 / G.711)│                             │
│  cellular call ◄──► call   │   mDNS: _simbridge._udp                   │  Telecom ConnectionService  │
│  audio tap (via Shizuku)   │   INVITE / BYE / RFC 4733 DTMF            │   → system Phone app UI     │
│  SMS/MMS in/out            │   SIP MESSAGE: texts + JSON control       │  Messages-style app         │
│  built-in SIP registrar    │   (status, USSD, switches, events)        │   (+ optional copy to the   │
│                            │                                           │    system SMS database)     │
└────────────────────────────┘                                           └─────────────────────────────┘
```

- **SimBridge Gateway** (SIM phone) is a fork of
  [voice-sip-agent](https://github.com/sparkcyf/android-voice-sip-agent) in its "device-in-itself"
  configuration ([selfhost fork](https://github.com/yyano/voice-sip-agent-selfhost)). It answers and
  places cellular calls, and bridges their audio to a built-in SIP server. Android 13+ lets a
  privileged process capture and inject call audio (`CALL_AUDIO_INTERCEPTION` /
  `CAPTURE_AUDIO_OUTPUT`). [Shizuku](https://github.com/RikkaApps/Shizuku) gives the app that
  privilege, **without root**.
- **SimBridge** (main phone) registers to the gateway with the same pure-Kotlin SIP stack. It
  registers a calling account with Android's Telecom framework, so the system Phone app handles the
  call UI. Audio goes through the main phone's microphone and earpiece, with echo cancellation.
- **Pairing:** the gateway makes an EC P-256 key in the Android Keystore and shows a QR code with its
  key fingerprint and a random password. The main phone keeps both encrypted with its own Keystore
  key, accepts only that key in the TLS handshake, and proves the password (digest) on every call and
  text. The SRTP keys for each call travel inside that TLS connection (SDES, RFC 4568).
- **Control channel:** dashboard, USSD, remote switches, block lists, delivery reports and missed-call
  events are small JSON messages (`application/vnd.simbridge+json`) on the same authenticated link.

## Requirements

**SIM phone (gateway)**
- Android **13 or newer**, with a SIM, **no root needed**.
- [Shizuku](#downloads) running (wireless debugging; set once).
- The phone's audio system must allow call audio capture. Many modern phones do. It works on a
  **Samsung Galaxy A56 (Exynos 1580, Android 17, One UI)**. The upstream projects report it working
  on a Google Pixel 11 Pro (Android 17), a Motorola (Android 16) and a Nubia NX769J (Android 16). If calls connect with no sound, see
  [troubleshooting](#troubleshooting).

**Main phone or tablet**
- Android **14 or newer**. Tested on a **Google Pixel 9 (Android 17)** and a **Lenovo Legion Tab
  (Android 16)**. On phones, calls ring in the system Phone app (it must support third-party calling
  accounts; Google Phone does). Tablets and other devices without a Phone app get SimBridge's own
  call screen and dialer.
- Up to **4 main phones or tablets** at once: scan the same pairing code on each.
- Same Wi-Fi network as the SIM phone, **or** connected to the SIM phone's hotspot.
- A camera to scan the pairing code (or paste the pairing link instead).

## Downloads

From the [latest release](../../releases/latest):

| File | Install on |
|---|---|
| `SimBridge-Gateway-<version>.apk` | the **SIM phone** |
| `SimBridge-<version>.apk` | the **main phone** |
| `SimBridge-FOSS-<version>.apk` | the **main phone**: the same app, but it never looks for updates by itself |

To get updates automatically, add the repository to [Obtainium](docs/stores/README.md#obtainium).

Also needed on the **SIM phone**: **Shizuku**, either of:
- [Shizuku by thedjchi](https://github.com/thedjchi/Shizuku/releases) (**recommended**: adds *start on
  boot*, a *watchdog* and TCP mode, so it restarts by itself after a reboot), or
- the official [Shizuku by RikkaApps](https://github.com/RikkaApps/Shizuku/releases) /
  [Google Play](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api).

Optional, for setup by cable: [Android platform-tools (adb)](https://developer.android.com/tools/releases/platform-tools).

## Setup

**From 2.14 both apps guide you.** Install SimBridge Gateway on the SIM phone, open it and follow the
steps: it installs Shizuku, shows a code that puts SimBridge on your main phone, and pairs the two. The
steps below are the same setup by hand.

### 1. SIM phone

1. **Enable Developer options:** Settings → About phone → Software information → tap *Build number*
   7 times.
2. **Install Shizuku** (tips per phone maker: [Shizuku setup](docs/shizuku-setup.md)) and start it with **Wireless debugging** (Shizuku shows the steps: Developer
   options → Wireless debugging → *Pair device with pairing code*, then type the code into Shizuku's
   notification). In thedjchi's Shizuku, also turn on **Start on boot** and **Watchdog**.
   - On Android 17, allow Shizuku's *notifications* and *nearby devices / local network* prompts, or
     pairing silently fails.
3. **Install `SimBridge-Gateway.apk`** and open it. Tap **Allow Shizuku access → Allow all the time**.
4. Allow every permission it asks for (phone, SMS, contacts, notifications).
5. **Make it the default phone app** when asked, or later in Settings → Apps → Default apps → Phone
   app → *SimBridge Gateway*. This lets it answer calls without the SIM phone's own call screen.
   While the main phone is not connected, it shows a simple call screen on the SIM phone.
6. On the first page tap **Pair a phone**. A QR code appears (you'll scan it in step 2).
7. Optional, for picture messages and group texts: under *Check* tap
   **Picture & group messages**. Android only delivers MMS to the default SMS app. Texts reach the main phone
   either way.
8. Leave the switch on the first page on, and **Keep this phone silent during calls** (*Battery and quiet*) too. Optional:
   **Save battery**, with its *No sounds*, *No vibration* and *Keep the screen off* options,
   for a phone that only bridges calls, texts and data.
9. Turn on **Mobile hotspot** if the main phone will use it for internet. If both phones are on the
   same Wi-Fi, you don't need the hotspot.

Recommended: Settings → Battery → set SimBridge Gateway and Shizuku to **Unrestricted**. On Samsung,
also add both to *Never sleeping apps*.

### 2. Main phone

1. **Install `SimBridge.apk`** and open it. Allow microphone, contacts, phone, notifications and
   *nearby devices / local network*.
2. Open **Settings**:
   - **Pair with SIM phone:** tap *Scan code* and scan the QR code from step 1.6, then confirm. (No
     camera? Tap *Paste link* and paste the `simbridge://pair?…` link, or open that link on
     the main phone.) The status changes to **Connected via Wi-Fi** or **Connected via hotspot**.
   - **Calls in the Phone app:** tap *Open calling accounts* and turn on **SimBridge**. In Google
     Phone this is Settings → Calling accounts → All calling accounts. If the main phone has no SIM of
     its own, set SimBridge as the account to **make calls with**.
   - **Stay connected in the background:** tap *Allow* (battery optimization exemption).
   - Allow the **call log** permission when asked, so missed calls from while you were offline show
     up in the Phone app.
3. That's it. Call from the Phone app as usual, and text from SimBridge.

To use **several main phones**, scan the same QR code on each (up to four). With two
SIMs, the Phone app has an entry for each, such as *Turkcell SB*: turn both on once under *Calling
accounts* to choose the SIM for each call. You can change the names in *Settings > Calls > SIM cards*.

> **Upgrading from 1.x?** The connection is now encrypted, so the old password setting is gone.
> Open *Pair a phone* on the SIM phone and scan the code once on the main phone.

#### Optional: make SimBridge the default SMS app (recommended)

Settings → Messages → **Default SMS app** → *Use*. Then:
- every "Message" / "Send SMS" button (Contacts, Phone app, other apps) opens SimBridge;
- the Phone app's **Reply with message** on an incoming call sends the text through your SIM;
- texts are saved to Android's SMS database, and Google Messages can still show them read-only.

Why not reply from Google Messages directly? On a phone without a SIM, Google Messages refuses to
send at all ("Could not start conversation"). Android offers no way for another app to send on its
behalf, so the default SMS app has to be SimBridge for replies to work everywhere.

#### Optional: keep Google Messages as default and copy texts into it

If you'd rather keep Google Messages as the default SMS app, SimBridge can still copy relayed texts
into it so you see them there (read-only). Android only lets the default SMS app write there, so run
this once from a computer with the main phone connected over USB:

```sh
adb shell appops set io.github.simbridge WRITE_SMS allow
```

Then turn on *Settings → Messages → Show texts in your Messages app*. Texts you
receive, and texts you send from SimBridge, then also appear in Google Messages or your default SMS
app. Deleting a conversation in SimBridge removes its copies too.

> **Replying from Google Messages doesn't work.** The main phone has no SIM, so the Messages app
> has nothing to send through. Reply from SimBridge, or from its notification.

#### Optional: set everything up over adb

Useful for scripting or headless setups. The receivers only accept broadcasts from adb (they require
the `DUMP` permission).

```sh
# SIM phone
G=io.github.simbridge.gateway/io.github.sparkcyf.voicesipagent.app.AdbControlReceiver
adb shell am broadcast -n $G --es op takeover --ez on true
adb shell cmd role add-role-holder android.app.role.DIALER io.github.simbridge.gateway 0
adb shell cmd role add-role-holder android.app.role.SMS io.github.simbridge.gateway 0   # optional: MMS
adb shell am broadcast -n $G --es op pair-link        # prints the simbridge://pair?… link
adb shell am broadcast -n $G --es op provision --ei audio_method 2   # only if calls have no audio (see below)
adb shell am broadcast -n $G --es op quiet --ei flags 7              # power-saver extras: 1 sound, 2 vibration, 4 screen
adb shell am broadcast -n $G --es op power --ez on true

# Main phone (put the link from pair-link in single quotes)
P=io.github.simbridge
adb shell "am broadcast -n $P/.ControlReceiver --es op pair --es link 'simbridge://pair?v=2&…'"
adb shell telecom set-phone-account-enabled $P/$P.GatewayConnectionService simbridge 0
adb shell telecom set-user-selected-outgoing-phone-account $P/$P.GatewayConnectionService simbridge 0
adb shell dumpsys deviceidle whitelist +$P
```

## Everyday use

- **Calls:** dial from the Phone app, contacts, or the call button in a SimBridge chat. Incoming
  calls ring like normal calls. Mute, speaker, Bluetooth and the keypad all work from the call
  screen.
- **Recording:** during a call, pull down the notification shade and tap **Record** on the
  SimBridge notification (or turn on *Settings → Calls → Record every call*). Files are in
  *Recordings/SimBridge* and under *Calls → Recorded*. Check your local law:
  many places require telling the other person.
- **Texts:** open SimBridge. *Start chat* picks a contact or takes a number; type several numbers
  separated by commas for a **group**. The + button adds pictures (they're resized to fit MMS
  limits) and sends a text later. With two SIMs, the name in the text field is the SIM it goes out on;
  tap it to use the other. Reply straight from notifications, your watch or your car.
- **SIM phone:** its page shows signal, battery and whether anything needs a look, and has the switches
  for its screen, mobile data and hotspot (*Ring it* plays a loud alarm on the SIM phone for a
  minute). **USSD codes** like `*100#` go into the keypad on the *Calls* page.
- **Blocking:** *Settings → Calls → Blocked numbers*. Blocked calls are rejected by the SIM phone and logged
  as blocked; texts from blocked numbers are dropped.
- **Backup:** *Settings → App and help → Save a backup* saves a `.json` file (texts and pictures) you can restore on another phone.
- **More on the SIM phone page:** *SIM cards and data* (network mode per SIM, data used, APNs), *Hotspot and
  Wi-Fi*, *Battery*, and *More* (its place on a map, downloads, ad blocking). Tap the card at the top to
  check everything and for *Does it work on my phone?* (an audio test call you can share to the
  [compatibility list](docs/COMPATIBILITY.md)).
- **Can't find a setting?** Search at the top of *Settings*.
- **Texts on your computer:** *Settings → Messages → Texts on your computer* → turn on, open the address shown
  in a browser on the same Wi-Fi, type the 6-digit code.
- **iPhone / computer calls:** on the SIM phone, *Security → Use another SIP app* → scan the code
  with Linphone (*Assistant → Fetch remote configuration*).
- **Away from home:** see [remote access](docs/remote-access.md) (Tailscale, Headscale, WireGuard, NetBird or ZeroTier).
- **Status:** the SIM phone's signal and battery are at the top of every page. The SIM phone texts you (as
  *SimBridge Gateway*) if it restarted, Shizuku stopped, the battery is low or it was unplugged.
- **After restarting or updating the main phone**, the first call shows *Your microphone is off for
  this call*: tap it once (Android only gives background microphone access to an app you've opened).
  Opening SimBridge once after a restart avoids it.
- **After restarting the SIM phone**, everything restarts by itself, including Shizuku with
  thedjchi's version (it needs Wi-Fi on once). You get a text when it's back.

## Tablets

SimBridge works on Android tablets without a SIM or a Phone app (2.9 and newer):

- **Calls** ring like WhatsApp: full screen when the tablet is locked, a pop-up with Answer and
  Decline while you use it (or notification only: Settings > Calls > How calls ring). The call screen has mute,
  speaker, keypad and live translation.
- **Dialer:** Calls > Keypad opens a full keypad like Google's Phone app, with contact matching. USSD
  codes such as `*123#` run on the SIM phone and the reply shows on the same page.
- **Big-screen layout:** a side rail instead of the bottom bar; in landscape every place is list +
  detail side by side.
- **Several main phones:** a phone and a tablet can both be paired. Calls ring on both, texts reach
  both, and a chat read on one stops notifying on the other.

<p align="center">
  <img src="docs/images/simbridge-tablet-landscape.png" width="560" alt="Tablet in landscape: the settings next to the open page">
</p>

## Limitations

- **No RCS**, and **no voicemail** relay. USSD menus that need replies (multi-step) aren't supported,
  only single codes.
- **MMS needs SimBridge Gateway as the SIM phone's default SMS app**, and mobile data on. Pictures
  and group texts aren't copied into the main phone's system SMS database (only plain texts are).
- **Google Messages can't send** without a SIM in the main phone. Reply from SimBridge (or make
  it the default SMS app).
- **No call waiting or hold** for relayed calls.
- **Local network only, unless you add a VPN.** The gateway refuses mobile-data and public addresses.
  For use away from home, follow [remote access](docs/remote-access.md).
- **iPhone SIP apps** only ring while open (iOS pauses apps without their own push service).
- **APN and hotspot switches** depend on the phone maker; some refuse them.
- The **SIM phone's own app** (SimBridge Gateway) is in English for now.
- **Hotspot remote switch is experimental**: some phones don't let apps turn the hotspot on.
- **Emergency calls** should be made from a phone with a SIM. Most phones can still place emergency
  calls without a SIM. SimBridge never handles emergency numbers.
- The SIM phone must stay **powered and in range**: it is the phone line.

## Call translation

*Main phone → Settings → Calls → Call translation.*

<p align="center">
  <img src="docs/images/simbridge-translation-popup.png" width="280" alt="Translation popup over the call screen: the caller's Turkish shown in English">
  &nbsp;&nbsp;
  <img src="docs/images/simbridge-translation-settings.png" width="280" alt="Call translation settings: languages and translation engine">
</p>

1. Pick **Caller speaks** and **I speak**.
2. Paste a free **Groq** key (https://console.groq.com/keys). Groq is used for speech recognition (Whisper) and, by default, for translation.
3. Choose what each call starts with: **Off**, **Captions** (you read the caller's words in your language) or **Captions + voice** (also, your words are spoken to the caller in their language, instead of your own voice).
4. During a call, tap the floating translate button (allow *Display over other apps*) or **Translate** in the call notification. You can change the mode during the call.

| Engine | Speed | Accuracy | Key |
|---|---|---|---|
| Groq GPT-OSS 120B (default) | fast | high | Groq |
| Groq GPT-OSS 20B | fastest | a bit lower | Groq |
| Cerebras GPT-OSS 120B | fast | high | free, https://cloud.cerebras.ai |
| Google Gemini 2.5 Flash-Lite | slower | most natural for less common languages | free, https://aistudio.google.com/apikey (Google may use free-tier data) |
| On this phone (Firefox's open models) | instant, offline | lowest | none; about 15-40 MB per language and direction |

Each line takes about 1–2 s after the speaker pauses. *On-device only* keeps all audio on the phone
(Android's offline recognizer + Firefox's translation models), with lower accuracy. For **Captions + voice**, install the
caller's language under *Settings → System → Languages → Text-to-speech*. Cloud engines receive the
call's audio and text: tell the caller where the law requires it.

## Troubleshooting

| Problem | Fix |
|---|---|
| Main phone says *Looking for your SIM phone…* | Both phones on the same Wi-Fi (or main phone on the hotspot)? Is SimBridge Gateway open, with its switch on (*Forwarding is on*)? Some routers block mDNS or isolate devices: use the hotspot, or turn off "AP/client isolation". |
| *The SIM phone rejected this phone* / *key changed* | Scan the SIM phone's code again (*Pair a phone*). This is expected after *Disconnect all phones* on the SIM phone. After 5 wrong tries the gateway ignores that device for 10 minutes. |
| **Hotspot is very slow** or stops until both phones restart | On the SIM phone open *Hotspot → Advanced* and turn off **Wi-Fi 6**. Some Samsung hotspots leave a Pixel's send rate stuck at a few Mbps on Wi-Fi 6 even with a strong signal. *Check everything* in SimBridge spots this. If it is still slow, run a speed test in the browser of both phones: if the SIM phone is much faster, your carrier slows tethering, so try *Carrier-friendly sharing*. |
| *Your microphone is off for this call* | Tap the notification once. It happens on the first call after the main phone restarted or SimBridge was updated. |
| Picture messages don't arrive | Make SimBridge Gateway the SIM phone's SMS app (*Picture & group messages*) and keep mobile data on. |
| Missed calls don't appear in the Phone app | Allow SimBridge's *call log* permission (Android settings → Apps → SimBridge → Permissions). |
| Calls connect but **no sound** | On the SIM phone: SimBridge Gateway → App and help → Calls and audio → **Audio method** → try *Direct telephony*, then *Call redirection*. Check that Shizuku is running. |
| Calls don't ring on the main phone | Turn on the **SimBridge** calling account (main phone Settings → Calls → How calls ring). |
| No microphone after a main-phone reboot | Open SimBridge once. |
| Shizuku isn't running after a SIM-phone reboot | Use thedjchi's Shizuku with *Start on boot* + *Watchdog*, and keep Wi-Fi on. Otherwise open Shizuku and tap *Start*. |
| SIM phone screen lights up during calls | Make SimBridge Gateway the **default phone app** on the SIM phone. |
| A faint voice is still audible from the SIM phone's earpiece | Android lets the gateway mute the call-volume channel, but some phones (e.g. Samsung on Android 17) keep a minimum earpiece level the modem still drives. It's very quiet and inaudible in a bag or pocket. For total silence, plug in a wired earphone or a USB-C audio adapter with an earphone: calls then route there instead of the earpiece. The catch is that a USB-C adapter blocks charging. |
| Turning the power saver on takes a few seconds | It puts every other app to sleep, eight at a time. Wait until the switch settles. |
| Texts don't show in Google Messages | Run the `appops` command above and turn the option on. Only new texts are copied. |

## Security & privacy

- All traffic stays on your local network. SimBridge has no servers, accounts, analytics or ads.
- **Pairing** is a QR code shown on the SIM phone: it carries the gateway's key fingerprint
  (SHA-256 of its public key) and a random 20-character password. The SIM phone's private key never
  leaves its Android Keystore. The main phone stores the pairing encrypted with a Keystore key.
- **Signalling** runs over TLS 1.3 to port 5063, and the main phone accepts only the paired key, so
  an impostor on the same Wi-Fi can't pose as your SIM phone. **Audio** is SRTP
  (AES_CM_128_HMAC_SHA1_80); unencrypted calls are refused.
- **Every** call and text from a main phone carries a fresh digest answer (single-use nonce), so
  a spoofed source address can't use the SIM. In-call requests are only accepted from the phone that
  owns the call. Repeated wrong passwords are blocked.
- The gateway only accepts private LAN addresses, and only when the route back is over Wi-Fi or the
  hotspot, never mobile data. Its mDNS name is generic (`SimBridge-xxxxxx`).
- *Main phones > Disconnect all phones* on the SIM phone unpairs every main phone at once (e.g. if one was lost).
- *Allow other SIP apps* (off by default) re-opens plain SIP/UDP on port 5062 for softphones like
  baresip. It's unencrypted: leave it off unless you need it.
- **Remote screen:** the SIM phone opens a socket only after a request over the paired TLS link,
  for one connection, with a fresh random key. The main phone proves the key, and every frame (video,
  sound, touches) is AES-GCM sealed with a counter nonce, so frames can't be read, altered or replayed
  on the Wi-Fi. The PIN for blind unlock is never stored.
- **Other SIP apps** linked with *Use another SIP app* each get their own account, never the pairing
  password, and can't send control messages (settings, remote screen). *Remove linked SIP apps*
  cuts them all off without re-pairing.
- Side services on the SIM phone (ad-block dashboard, file hand-over, hotspot proxy) only answer
  devices on the home Wi-Fi, the hotspot, Wi-Fi Direct or your VPN, never mobile data. The hotspot
  proxy only serves hotspot clients and can't reach the SIM phone itself or your LAN.
- Shizuku grants powerful system access to apps you approve. Only approve apps you trust.

**Saved texts are encrypted.** The main phone keeps texts and call transcripts encrypted (SQLCipher, AES-256),
with a key in Android's Keystore. Pictures in messages and call recordings are not covered.

**On the main phone, all optional** (*Settings > Privacy and security*):
- *App lock* with the fingerprint or a PIN, right away or after 1 or 30 minutes. Calls still ring. After 5
  wrong PINs you wait longer each time. SimBridge Gateway has its own lock (*App and help > App lock*).
- *Erase after 10 wrong PINs*: erases SimBridge on both phones.
- *Block screenshots* (on the same page as the lock): no screenshots, screen recording or preview in the recent apps.
- *Private mode*: one switch that turns off everything below on both phones.
- *Auto-delete* (*Old texts and calls*) for texts, call transcripts and recordings after a day, a week, a month or 3 months.
- *Wipe PIN* (*Erase*): typed on the lock screen, or sent as a text to the SIM phone, it erases SimBridge on both
  phones at once.
- *Connect only through the VPN* (*Settings > Connection > Away from home*): never directly over the Wi-Fi you are on.

**Want your SIM away from your main phone because of tracking?** Read
[Using SimBridge for privacy](docs/private-setup.md) first: SimBridge alone doesn't stop it.

**What leaves your phones, and only if you turn it on:**
- *Cloud call translation* (you enter a key for it): the call audio of both sides goes to Groq, and the
  text to Groq, Cerebras or Google, depending on the engine. *Live translate* and the natural voices send
  audio or text to Google. *On this phone only* keeps it all on the phone.
- *iPhone through Linphone:* calls and texts to the iPhone go through sip.linphone.org. The link to it
  is encrypted, but Linphone's servers relay the audio and texts and could read them.
- *SMS forwarding* to Telegram, Discord, Slack, WhatsApp (CallMeBot) and the like copies each text,
  including bank codes, to that company's servers.
- *Location of the SIM phone:* the map pictures come from OpenStreetMap, which sees the area you look at.
- *Ad blocking:* the block lists are downloaded from their publishers, and the DNS server you choose
  answers the lookups.

**On by default** (off in private mode):
- *Updates* are looked up and downloaded once a day from GitHub, and installed only if signed with the
  same key as the app. The FOSS app doesn't look by itself.
- *Internet check:* the SIM phone pings 1.1.1.1 (Cloudflare) or Google to show if it is online.

- *Offline translation languages* are downloaded once from Mozilla's server when you turn offline translation on,
  and checked against checksums inside the app. In private mode only when you tap *Download*.

All code in the apps is open source. There is no closed Google code, and no statistics or advertising library.

**Is the APK really built from this code?** GitHub builds each release again and compares it with the
published files: [how to check](docs/verify.md).

See [SECURITY.md](SECURITY.md) to report a vulnerability.
- Tests: `sip/src/test` checks SRTP against the RFC 3711 test vectors, tamper and replay rejection,
  pinned-TLS registration, refusal of wrong keys and passwords, forged UDP requests, HD voice and
  call forking to several phones.

## Building from source

Requirements: JDK 17, Android SDK (platform 37), and an internet connection for Gradle.

```sh
git clone https://github.com/ttabouch12/simbridge.git
cd simbridge
./gradlew :app:assembleGithubDebug :phone:assembleFullDebug :phone:assembleFossDebug   # debug APKs
./gradlew :app:assembleGithubRelease :phone:assembleFullRelease :phone:assembleFossRelease  # release APKs (unsigned unless configured)
```

Modules: `app` (SimBridge Gateway), `phone` (SimBridge), `sip` (pure-Kotlin SIP/RTP stack, shared),
`voice-api`, `opus` (call audio for the Bluetooth link), `telephony`, `privileged` (Shizuku user
service), `gateway`. Release signing reads a git-ignored `signing.properties` (`storeFile`,
`storePassword`, `keyAlias`, `keyPassword`) in the project root.

## Credits

SimBridge stands on the work of others. Thank you to:

- **[sparkcyf/android-voice-sip-agent](https://github.com/sparkcyf/android-voice-sip-agent)** (sparkcyf,
  csalinezh and contributors): the cellular ↔ SIP gateway, Shizuku privileged service, call-audio
  capture/injection, and the pure-Kotlin SIP stack used on both phones.
- **[yyano/voice-sip-agent-selfhost](https://github.com/yyano/voice-sip-agent-selfhost)** (YANO
  Yasuhiro, Hndcdr): the "device-in-itself" mode with a built-in SIP registrar, SMS relay, registrar
  authentication, and the 16 kHz/echo work.
- **[Shizuku](https://github.com/RikkaApps/Shizuku)** by RikkaApps, and the
  **[thedjchi fork](https://github.com/thedjchi/Shizuku)** (start on boot, watchdog). They're used
  through the Apache-2.0 [Shizuku-API](https://github.com/RikkaApps/Shizuku-API).
- **[baresip](https://github.com/baresip/baresip) / [baresip-studio](https://github.com/juha-h/baresip-studio)**:
  the softphone used while developing and testing the gateway.
- **[ZXing](https://github.com/zxing/zxing)** (Apache-2.0): shows the pairing QR code on the SIM phone and reads it on the main phone.
- **[Linphone](https://www.linphone.org/)** (Belledonne Communications): its remote-provisioning
  format is used to set up SIP apps from a QR code. Linphone isn't bundled.
- **[hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel)** by hev (MIT), with lwIP and libyaml:
  the tunnel that carries hotspot traffic through the on-phone ad blocker.
- **[Pi-hole](https://pi-hole.net/)**: the ad-blocking dashboard, options and API are modelled on it.
  No Pi-hole code is included.
- Block lists: **[StevenBlack hosts](https://github.com/StevenBlack/hosts)**,
  **[HaGeZi](https://github.com/hagezi/dns-blocklists)** and **[OISD](https://oisd.nl)**. They're downloaded
  by your phone and stay under their own licenses.
- **[Silero VAD](https://github.com/snakers4/silero-vad)** (MIT): the voice detection model for call
  translation. SimBridge runs it with its own small Kotlin code.
- **[libtorrent](https://github.com/arvidn/libtorrent)** (BSD-3-Clause) through
  **[libtorrent4j](https://github.com/aldenml/libtorrent4j)** (MIT): the torrent engine of the download manager.
- **[CallMeBot](https://www.callmebot.com/)**: free WhatsApp messages for SMS forwarding (personal use).
- **[OkHttp](https://github.com/square/okhttp)** (Apache-2.0).
- **[SQLCipher](https://github.com/sqlcipher/sqlcipher-android)** by Zetetic (BSD-3-Clause), with SQLite and
  LibTomCrypt: encrypts the saved texts.
- **[OpenStreetMap](https://www.openstreetmap.org/copyright)** map data, © OpenStreetMap contributors.
- Android Jetpack (Compose, Material 3, Material Icons) and Kotlin coroutines.

The full upstream commit history is kept in this repository. The upstream READMEs and docs are still in the
[2.13.1 source](https://github.com/ttabouch12/simbridge/tree/v2.13.1/docs). See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)
for licenses.

## When there is no shared Wi-Fi

The two phones find each other by themselves. Nothing to switch by hand after the first setup:

| Situation | What SimBridge uses | Good for |
|---|---|---|
| Both on the same Wi-Fi | That Wi-Fi | Everything |
| Your main phone is on another Wi-Fi, the SIM phone is near | **Bluetooth** first if it is set up, then **Wi-Fi Direct** | Wi-Fi Direct: everything; your main phone keeps its own internet |
| No Wi-Fi at all, the SIM phone is near | **Bluetooth** within seconds, then the SIM phone's **hotspot** if *Hotspot only when needed* is on | Bluetooth: calls and texts. Hotspot: also internet |
| You are somewhere else | Your **VPN** ([guide](docs/remote-access.md)) | Everything |

For Bluetooth, pair the two phones once in Android's settings, keep Bluetooth on, and turn on *Bluetooth
backup* in the main app under *Settings > Connection > Backup links*. The Google Play edition has no Bluetooth or Wi-Fi Direct link.

## Contact

Questions, ideas or feedback: **[simbridge.dev@gmail.com](mailto:simbridge.dev@gmail.com)**. For bugs, an
[issue](https://github.com/ttabouch12/simbridge/issues) is better, so others can find the answer too.
Security problems: see [SECURITY.md](SECURITY.md).

## AI use

Built with AI tools, reviewed and maintained by me.

## License

**GPL-2.0-or-later** with the upstream Apache-2.0 linking exception, the same as the project it's
forked from. See [`LICENSE`](LICENSE). The software comes with **no warranty**. Read the
[disclaimer](DISCLAIMER.md).

## ☕ Support

This project is free and always will be. If it saved you time, or gave an old device a second life,
you can buy me a coffee. It's completely optional: stars, bug reports and pull requests help just as much.

**Thank you to everyone who has donated!**

<p>
  <a href="https://ko-fi.com/ttabouch12"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Support me on Ko-fi" height="36"></a>
  <a href="docs/donate.md#binance"><img src="docs/images/donate/binance.svg" alt="Support me on Binance" height="36"></a>
  <a href="docs/donate.md#monero"><img src="docs/images/donate/monero.svg" alt="Support me with Monero" height="36"></a>
</p>
