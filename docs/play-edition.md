# The Google Play edition

Both apps have a `play` flavor next to the GitHub ones. It does calls and texts between your own two
phones and nothing else, so that it fits Google Play's rules. The GitHub edition keeps every feature.

| | GitHub | Google Play |
|---|---|---|
| Calls, texts, MMS, contact names, call list, blocked numbers, quiet hours | yes | yes |
| Pairing, encryption, setup guide, test call, checks | yes | yes |
| Suggested replies, made on the phone | yes | yes |
| A demo for people with one phone | no | yes |
| Shizuku | thedjchi's version, from GitHub | the official one, from Google Play |
| Permissions on the SIM phone | granted through Shizuku | asked in Android's own dialogs |
| Updates | from GitHub, by itself | from Google Play |
| Ad blocking, downloads and torrents, proxy | yes | no |
| Remote screen, remote switches, hotspot control, find my phone, USSD | yes | no |
| Call recording, voicemail, call translation | yes | no |
| Forwarding texts to other services, text commands, texts in a browser | yes | no |
| Android's own SMS and call log on the main phone | yes | not touched |
| App lock, hide the screen, auto-delete, wipe PIN, encrypted texts, VPN only | yes | yes |
| Private mode, wipe by text | yes | no (it has none of the services private mode turns off) |

## Source code

Both apps are free software under the GPL, version 2 or later. The complete source of each version is this
repository at the tag of the same name: `git clone -b v<version> https://github.com/ttabouch12/simbridge`.
Licenses of the parts it uses: [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).

## For developers

- The apps' links open this page and not the start page of the repository, which has donation links: Google
  Play doesn't allow links to payments outside its own system.
- App IDs end in `.play`, so both editions can be installed side by side. They can't update each other.
- Code behind `if (!BuildConfig.PLAY)` is removed by R8 in release builds; its libraries, assets and
  permissions are only added to the other flavors. Look at the finished file, not only at the source,
  when something new is added: `aapt2 dump permissions` and a search in `classes.dex`.
- Build: `./gradlew :app:bundlePlayRelease :phone:bundlePlayRelease`.
