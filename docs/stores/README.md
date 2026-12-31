# Getting SimBridge into app stores

Each release on GitHub has three APKs: `SimBridge-Gateway-<v>.apk` (SIM phone), `SimBridge-<v>.apk`
(main phone, with Google's QR scanner) and `SimBridge-FOSS-<v>.apk` (main phone, no Google code:
scan the pairing code with the camera app). Store listings come from `app/fastlane` and
`phone/fastlane`.

## Obtainium
Users add `https://github.com/ttabouch12/simbridge`. Two apps share one repo, so each needs an APK
filter (Obtainium → Additional options → *Filter APKs by regular expression*):
- SimBridge: `^SimBridge-\d` (or `^SimBridge-FOSS-` for the Google-free build)
- SimBridge Gateway: `^SimBridge-Gateway-`

One-tap links for the README: `obtainium://add/https://github.com/ttabouch12/simbridge`.

## IzzyOnDroid: not possible
Its [rules](https://izzyondroid.org/docs/general/AppInclusionPolicy/) don't allow apps with AI-generated code, and
each APK has to stay under 30 MB.

## F-Droid (not submitted yet)
Still to do: the recipes below are for old versions, and the gateway needs a build without its own updater.

Submit a merge request to https://gitlab.com/fdroid/fdroiddata adding the two files in
[`fdroid/`](fdroid). F-Droid builds the `foss` flavor (no Google code, no update check) and the
gateway. Builds must be reproducible from the tag, so tag each release (`v2.1.0`).

## Yuki (Shizuku app catalog)
Nothing to submit: Yuki indexes GitHub repos that declare `rikka.shizuku.ShizukuProvider` (the
gateway does) and ship an APK in releases. Add the GitHub topic **`shizuku`** to the repo (and
`android`, `sip`, `sms`) so it ranks well; it uses the fastlane icon and README screenshots.

## iPhone: AltStore / SideStore (free, no Apple developer account)
The iPhone app (`SimBridge-iOS-<v>-unsigned.ipa`) is built on GitHub's macOS runners. The current one is in
[2.12.0-beta4](https://github.com/ttabouch12/simbridge/releases/tag/v2.12.0-beta4). Users add this
source in AltStore or SideStore, which sign the app with their own Apple ID (refresh every 7 days):
`https://raw.githubusercontent.com/ttabouch12/simbridge/main/docs/stores/altstore/source.json`
Calls on the iPhone ring through Linphone (SIM phone home screen → iPhone); the app itself does
texts and controls, because ringing a closed app needs Apple's paid push service.
