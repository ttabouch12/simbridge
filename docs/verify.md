# Check that an APK comes from this source code

From version 2.14.0-beta2 on, GitHub builds every release again from the public source, on its own
computers, and compares the result with the APKs on the release page. All files must be the same; only
the signature differs, because the signing key never leaves the developer's computer. If they match,
GitHub signs a statement for those exact files.

## Quick check

With the [GitHub CLI](https://cli.github.com):

```
gh attestation verify SimBridge-2.14.0-beta3.apk --repo ttabouch12/simbridge
```

It fails for any file that didn't pass. The runs are public under
[Actions > Verify release](https://github.com/ttabouch12/simbridge/actions/workflows/verify-release.yml).

## Build it yourself

```
git clone --recurse-submodules -b v2.14.0-beta3 https://github.com/ttabouch12/simbridge && cd simbridge
./gradlew :app:assembleGithubRelease :phone:assembleFullRelease :phone:assembleFossRelease
python3 tools/compare_apk.py SimBridge-2.14.0-beta3.apk phone/build/outputs/apk/full/release/phone-full-release-unsigned.apk
```

You need JDK 17 and the Android SDK (Gradle fetches the NDK and CMake). The other two APKs are in `phone/build/outputs/apk/foss/release`
and `app/build/outputs/apk/github/release`.

## Is it signed by the same person?

Android checks this for you: an update installs only if it has the same signature as the app you
already have. `SHA256SUMS.txt` on each release page lists the checksums.

For the first install you can compare the SHA-256 fingerprint of the certificate yourself,
with an app such as AppVerifier or with `apksigner verify --print-certs SimBridge-*.apk`:

```
CA:31:BA:04:A7:22:56:F4:B7:78:63:30:89:0B:D6:C9:AB:00:B7:2E:AE:66:06:BC:2A:E7:AE:1E:05:46:BD:57
```
