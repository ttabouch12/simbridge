# Using SimBridge for privacy

A phone with a SIM tells the mobile network where it is, all day. With SimBridge the SIM can stay in a
second phone, so your main phone doesn't need one. This page says how to set that up, and what it does
**not** do.

## What SimBridge can't do

- **The SIM phone is still tracked.** The network always knows roughly where the phone with the SIM is.
  If you carry both phones, the network knows where you are, exactly as before.
- **A phone without a SIM still talks to cell towers.** It shows them its IMEI (for emergency calls).
  Only airplane mode stops that.
- **Your carrier still sees your calls and texts.** Numbers, times and the texts themselves go over the
  normal mobile network. SimBridge encrypts only the part between your two phones. For private
  conversations, use an app with end-to-end encryption such as Signal.
- **Anyone who holds the unlocked SIM phone can use your number.** Give it a good screen lock.

## A setup that helps

1. **Leave the SIM phone at home**, on a charger and on your home Wi-Fi. The network then sees a phone
   that never leaves the house.
2. **Put the main phone in airplane mode, then turn Wi-Fi back on.** Bluetooth can stay on too.
3. **Connect the two with your own VPN** (Headscale, WireGuard or Tailscale) when you are out: see
   [Use SimBridge away from home](remote-access.md). WireGuard on your own router involves no other
   company. Tailscale sees which of your devices talk to each other and from which addresses, but not
   what they say.
4. **You need Wi-Fi where you are.** Your own mobile hotspot has a SIM in it, so the network can follow
   that instead.
5. In *Settings > Privacy and security* on the main phone:
   - turn on **Private mode**: nothing goes to an outside service;
   - turn on **App lock**, then turn off *Show texts in notifications* under *Settings > Notifications*;
   - choose how long to keep things under **Old texts and calls**;
   - set a **wipe PIN** under **Erase** if someone could make you unlock the app.
6. Install the **FOSS** main app if SimBridge should never look for updates by itself. Private mode turns that off
   in the normal app too. Both are fully open source.

## The wipe PIN

- Type it on SimBridge's lock screen instead of your PIN: SimBridge is erased on both phones at once.
- It also works while SimBridge makes you wait after wrong PINs, and on the lock screen of SimBridge Gateway
  if you turned on its app lock.
- *Erase after 10 wrong PINs* (off by default) does the same without the wipe PIN.
- With *Wipe by text* on, send `SB <wipe PIN> wipe` to the SIM phone's number from any phone.
- What is erased: SimBridge's texts, transcripts, recordings, settings, pairing keys and downloads.
  If SimBridge is the default SMS app on a phone, all texts on that phone are erased.
- What isn't: other apps, a "SimBridge Backup" folder made by the photo backup of older versions, texts that Android or another SMS app keeps, files you exported yourself, and
  what your carrier has.
- A phone that can't be reached is not erased. The answer to your text says if the main phone was.
- Erasing a phone on purpose can be a crime in some countries, for example while the police want to
  search it. Know your local law before you rely on this.

If you need the whole phone erased, use a system that offers it, such as
[GrapheneOS and its duress PIN](https://grapheneos.org/features#duress).
