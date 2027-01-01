# SimBridge privacy policy

Last updated: 31 December 2026. This policy covers the Google Play editions of **SimBridge** (main phone)
and **SimBridge Gateway** (SIM phone).

**In short: your calls, texts and contacts go only between your own two phones. The developer doesn't
receive them and runs no server.** There are no ads, no analytics, no accounts and no tracking.

## What the apps use, and why

| Data | Where | Why |
|---|---|---|
| Call audio, phone numbers, call state | both phones | to carry calls between your SIM phone and your main phone |
| Text and picture messages (SMS, MMS), also older ones of a conversation you open | both phones | to show and send texts on your main phone |
| Contact names and numbers | both phones | to show who is calling or writing |
| Microphone | main phone | your voice during a call |
| Camera | main phone | only while you scan the pairing code. The picture is read on the phone and never saved or sent. You can paste the pairing link instead |
| Battery level, signal, network names and Wi-Fi speed of the SIM phone | both phones | to show the state of the SIM phone |

SimBridge Gateway does this while it is closed or not in use, because calls and texts can arrive at any
time.

## Where the data goes

- It goes directly from phone to phone, over your Wi-Fi, hotspot or your own VPN. It is encrypted (TLS and
  SRTP) with keys that only your two phones have, exchanged when you scan the pairing code.
- It isn't sent to the developer, sold, or shared with anyone.
- To check that the SIM phone is online, the app contacts 1.1.1.1 (Cloudflare) or Google. This carries none
  of your data, only your IP address, as with any connection.

## How long it is kept

Messages and the call list are stored on your phones, texts on the main phone in encrypted form, until you delete them, choose a shorter period in the
settings, or remove the app. Removing the apps deletes everything they
stored. Texts that Android itself saved on the SIM phone stay there.

## App lock

If you turn on the app lock, Android checks your fingerprint and only tells the app if it matched. The app
never gets the fingerprint. A PIN you set is stored on your phone as a salted hash, not as the PIN itself. The
wipe PIN's hash is also stored on the SIM phone, so that it works there.

## Shizuku

SimBridge Gateway works together with Shizuku, a separate app by RikkaApps. You install it and give the
permission yourself. SimBridge Gateway uses it to carry call audio. Shizuku has its own terms.

## Children

The apps aren't made for children.

## Contact

simbridge.dev@gmail.com, or an issue on
[GitHub](https://github.com/ttabouch12/simbridge/issues). Changes to this policy are published on this page.
