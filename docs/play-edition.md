# The Google Play edition

Both apps have a `play` flavor next to the GitHub ones. It does calls and texts between your own two
phones and nothing else, so that it fits Google Play's rules. The GitHub edition keeps every feature.

| | GitHub | Google Play |
|---|---|---|
| Calls, texts, MMS, contact names, call list, blocked numbers, quiet hours | yes | yes |
| Pairing, encryption, setup guide, test call, checks | yes | yes |
| Shizuku | thedjchi's version, from GitHub | the official one, from Google Play |
| Permissions on the SIM phone | granted through Shizuku | asked in Android's own dialogs |
| Updates | from GitHub, by itself | from Google Play |
| Ad blocking, downloads and torrents, proxy | yes | no |
| Remote screen, remote switches, hotspot control, find my phone, USSD | yes | no |
| Call recording, voicemail, call translation | yes | no |
| Forwarding texts to other services, text commands, texts in a browser, photo backup | yes | no |
| Android's own SMS and call log on the main phone | yes | not touched |

- App IDs end in `.play`, so both editions can be installed side by side. They can't update each other.
- Code behind `if (!BuildConfig.PLAY)` is removed by R8 in release builds; its libraries, assets and
  permissions are only added to the other flavors. Look at the finished file, not only at the source,
  when something new is added: `aapt2 dump permissions` and a search in `classes.dex`.
- Build: `./gradlew :app:bundlePlayRelease :phone:bundlePlayRelease`.
