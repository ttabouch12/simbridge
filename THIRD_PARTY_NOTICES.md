# Third-party notices

## SimBridge

SimBridge is a fork of **Voice SIP Agent** ([sparkcyf/android-voice-sip-agent](https://github.com/sparkcyf/android-voice-sip-agent))
via its "selfhost" fork ([yyano/voice-sip-agent-selfhost](https://github.com/yyano/voice-sip-agent-selfhost)), and is
distributed under the same license: **GPL-2.0-or-later with an Apache-2.0 linking exception**. The upstream git
history, authorship and copyright notices are preserved in this repository.

SimBridge's own additions: the `phone` module (main-phone app: Telecom calling account, call audio,
mDNS discovery, Messages-style UI, system SMS copy), the gateway's mDNS advertiser, client-side SIP
MESSAGE support, contact lookup, status alerts, power-saver profile, the new gateway UI, and
interface-aware SDP addressing, and in 2.0 the TLS/SRTP transport and pairing, HD voice, MMS codec,
control channel, call forking, call recording and backup. These are licensed under the same terms.

The upstream native pjsua2 module was removed from this repository in 2.1.0; SimBridge has never
shipped it. Its notices remain below for the history this repository carries.

SimBridge release APKs include: Kotlin standard library and kotlinx.coroutines (Apache-2.0), AndroidX
core / activity / Compose UI / Material 3 / Material Icons (Apache-2.0), the Shizuku API/provider
libraries (Apache-2.0, gateway only) and ZXing core 3.5.3 (Apache-2.0, makes and reads the pairing and
download QR codes).

**Shizuku itself is not bundled.** Install it separately from
[RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) (Apache-2.0) or
[thedjchi/Shizuku](https://github.com/thedjchi/Shizuku).

---

## Upstream notices (Voice SIP Agent)

Voice SIP Agent is licensed under the GNU General Public License v2 or later with an Apache-2.0 linking
exception.
Release APKs include the following third-party software.

## Native code (statically linked into `libpjsua2.so`)

| Component | Version | License | Source |
|---|---|---|---|
| pjproject (pjsip, pjmedia, pjlib, pjsua2 SWIG binding) | 2.17 | GPL-2.0-or-later | https://github.com/pjsip/pjproject |
| Third-party code bundled with pjproject (e.g. libsrtp) | as shipped with pjproject 2.17 | see each component's license in pjproject's `third_party/` directory (libsrtp: BSD-3-Clause) | https://github.com/pjsip/pjproject/tree/2.17/third_party |
| OpenSSL | 3.5.8 | Apache-2.0 | https://github.com/openssl/openssl |
| libopus | 1.6.1 | BSD-3-Clause (see upstream COPYING for patent notices) | https://opus-codec.org/ |
| LLVM libc++ (`libc++_shared.so`, from the Android NDK) | NDK r28c | Apache-2.0 WITH LLVM-exception | https://github.com/llvm/llvm-project |

pjproject is built by [`sip-pjsua2/native/build-pjsua2.sh`](sip-pjsua2/native/build-pjsua2.sh) from the
SHA-256-pinned upstream release tarballs, with the modifications in [`sip-pjsua2/native/`](sip-pjsua2/native/)
(`config_site.h`, `pjsua2-java-ext.i`, `pjsip-tls-wildcard.patch`). The [pjsip third-party license notice](https://docs.pjsip.org/en/latest/overview/license_3rd_party.html)
gives explicit permission to link pjproject with OpenSSL.

## Java / Kotlin libraries

| Component | License | Source |
|---|---|---|
| Shizuku API / provider (`dev.rikka.shizuku`) | Apache-2.0 | https://github.com/RikkaApps/Shizuku-API |
| Kotlin standard library, kotlinx.coroutines | Apache-2.0 | https://github.com/JetBrains/kotlin, https://github.com/Kotlin/kotlinx.coroutines |
| AndroidX (core, activity, Compose UI, Material 3) | Apache-2.0 | https://android.googlesource.com/platform/frameworks/support |
| ZXing core | Apache-2.0 | https://github.com/zxing/zxing |
| Material Icons Extended (`androidx.compose.material:material-icons-extended`) | Apache-2.0 | https://android.googlesource.com/platform/frameworks/support |
| OkHttp (`com.squareup.okhttp3`, SimBridge) | Apache-2.0 | https://github.com/square/okhttp |
| libtorrent4j (`org.libtorrent4j`, SimBridge Gateway download manager) | MIT | https://github.com/aldenml/libtorrent4j |
| libtorrent, bundled inside libtorrent4j's native library | BSD-3-Clause | https://github.com/arvidn/libtorrent |

## Offline translation (main phone app, full and FOSS editions)

Statically linked into `libsimbridge_translate.so`, from the submodule `phone/third_party/slimt`:

| Component | License | Source |
|---|---|---|
| slimt, by Jerin Philip and George Tom, with changes by David Ventura | GPL-2.0-or-later; parts from bergamot-translator and marian-dev MPL-2.0, from ssplit Apache-2.0 | https://github.com/DavidVentura/slimt |
| ruy | Apache-2.0 | https://github.com/google/ruy |
| cpuinfo | BSD-2-Clause | https://github.com/pytorch/cpuinfo |
| SentencePiece, with its copies of protobuf-lite (BSD-3-Clause), Darts-clone (BSD-2-Clause), esaxx (MIT) and Abseil (Apache-2.0) | Apache-2.0 | https://github.com/browsermt/sentencepiece |
| LLVM libc++, from the Android NDK | Apache-2.0 WITH LLVM-exception | https://github.com/llvm/llvm-project |

The license files are in the submodule's folders. The translation models are not in the app: the phone downloads
them from Mozilla. They are made by the [Firefox Translations](https://github.com/mozilla/translations) project
and licensed under the MPL-2.0. `phone/src/translate/assets/translate_models.json` lists every file with its
checksum.

## Bundled model

| Component | License | Source |
|---|---|---|
| Silero VAD 6.3, voice activity detection: the 16 kHz weights in `phone/src/translate/assets/silero_vad_16k.bin`, written by `tools/export_silero_vad.py` | MIT, below | https://github.com/snakers4/silero-vad |

The full text of the Apache License 2.0 is available at https://www.apache.org/licenses/LICENSE-2.0 and the
GNU GPL at https://www.gnu.org/licenses/.

## hev-socks5-tunnel (gateway app, ad blocking)

The SIM phone app bundles [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) by hev
(MIT License) with its submodules hev-task-system (MIT), lwIP (BSD 3-Clause) and libyaml (MIT),
under `app/src/main/jni/hev-socks5-tunnel`. Their license files are kept alongside the sources.

## Data, lists and services (not bundled)

These are fetched at run time or only used as references. They're not part of the APKs.

| Item | Terms | Source |
|---|---|---|
| Pi-hole: the ad-blocking dashboard and API were modelled on it. No Pi-hole code is included. | EUPL-1.2 | https://github.com/pi-hole/pi-hole |
| StevenBlack unified hosts (default block list) | MIT | https://github.com/StevenBlack/hosts |
| HaGeZi DNS block lists (suggested lists) | GPL-3.0 | https://github.com/hagezi/dns-blocklists |
| OISD block lists (suggested lists) | see site | https://oisd.nl |
| OpenStreetMap map tiles (location view) | ODbL; © OpenStreetMap contributors | https://www.openstreetmap.org/copyright |
| SMS forwarding services the user configures (Telegram Bot API, CallMeBot for WhatsApp, Discord, Slack, ntfy, Gotify, Pushbullet, Matrix) | each service's own terms | their websites |

Block lists are downloaded by the user's own phone from their publishers and stay under their
publishers' licenses.

## Corresponding source

For each release, the corresponding source is the tagged commit of this repository together with the upstream
tarballs listed above (exact versions and SHA-256 sums are in `build-pjsua2.sh`).

## Silero VAD (main phone app, full and FOSS editions)

```
MIT License

Copyright (c) 2020-present Silero Team

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## SQLCipher (main phone app, all editions)

The saved texts are encrypted with [SQLCipher for Android](https://github.com/sqlcipher/sqlcipher-android) 4.18.0,
Community Edition (BSD-3-Clause, below). Its library contains [SQLite](https://www.sqlite.org/copyright.html)
(public domain) and [LibTomCrypt](https://github.com/libtom/libtomcrypt) (public domain).

```
Copyright (c) 2025, ZETETIC LLC
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:
    * Redistributions of source code must retain the above copyright
      notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above copyright
      notice, this list of conditions and the following disclaimer in the
      documentation and/or other materials provided with the distribution.
    * Neither the name of the ZETETIC LLC nor the
      names of its contributors may be used to endorse or promote products
      derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY ZETETIC LLC ''AS IS'' AND ANY
EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL ZETETIC LLC BE LIABLE FOR ANY
DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
(INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```
