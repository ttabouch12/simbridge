# Google Play Console: what to fill in

Checked against Google's help pages on 1 January 2027. The listing texts are in [play-listing.md](play-listing.md).
Answer truthfully: if a question in the Console says something else than here, the Console is right.

## 1. Create the two apps

| | Main phone | SIM phone |
|---|---|---|
| App name | SimBridge: SIM over Wi-Fi | SimBridge Gateway |
| App ID (from the file, can never be changed) | `io.github.simbridge.play` | `io.github.simbridge.gateway.play` |
| Language, type, price | English, app, free | English, app, free |
| File | `SimBridge-Play-2.14.1.aab` | `SimBridge-Gateway-Play-2.14.1.aab` |

App signing: let Google create the signing key. The key that signed these files is then only the upload key.

## 2. App content

| Page | Main phone | SIM phone |
|---|---|---|
| Privacy policy | https://github.com/ttabouch12/simbridge/blob/main/docs/privacy.md | the same |
| Ads | No | No |
| App access | Some parts are restricted: see the text below | the same |
| Content rating | Communication app. No violence, sex, drugs or gambling. Users can talk to others: yes, over normal calls and texts | the same |
| Target audience | 18 and over | 18 and over |
| News, government, finance, health | No | No |
| Data safety | see below | see below |

**App access, for the reviewer:**

```
With one phone: open the app and tap "Try the demo" in the setup guide. It shows the app with invented people. No account or password is needed.

The real use needs two Android phones. Phone A holds a SIM card and runs SimBridge Gateway and Shizuku (on Google Play). Phone B runs SimBridge. There is no account or password.
1. Phone A: open SimBridge Gateway and follow the setup guide (permissions, Shizuku, Wireless debugging).
2. Phone B: open SimBridge and scan the QR code that phone A shows under "Pair a phone".
3. Call or text the SIM in phone A. The call rings and the text arrives on phone B.
Both phones must be on the same Wi-Fi. The video shows every step: <video link>
```

**Data safety:** no data collected, no data shared. Calls, texts and contact names leave the phone, but only to the
user's own other phone and end-to-end encrypted. Google exempts that when nobody else, the developer included, can read
it. Encrypted in transit: yes. Deletion: the user deletes the data in the app or by removing it. There are no accounts.

## 3. Permission declarations

**SMS (SIM phone only).** Use case: *Cross-device synchronization or transfer of SMS or calls*. Permissions: `READ_SMS`,
`RECEIVE_SMS`, `SEND_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH`. No call log permission.

```
Passing on the texts of the SIM in this phone to the user's own second phone, and sending the replies, is the main purpose of SimBridge Gateway. It is the first thing the listing and the setup guide say. RECEIVE_SMS and RECEIVE_WAP_PUSH/RECEIVE_MMS are needed when a text arrives, SEND_SMS for a reply written on the other phone, READ_SMS to load older texts of a conversation the user opens. Android has no other way to do this. The texts go directly to phones the user paired with a QR code, encrypted. We never receive them and there is no server.
```

**Foreground services.** A video link is needed for each type.

| App | Type | Text |
|---|---|---|
| SIM phone | special use | Stays reachable for the user's own paired main phone, so that calls and texts of this SIM arrive there at any time. If it stopped, calls would be missed. The user turns it on and off with the switch on the first page; a notification is always shown. |
| Main phone | special use | Stays connected to the user's own SIM phone, to receive its calls and texts. If it stopped, calls would be missed. A notification is always shown. |
| Main phone | phone call | A call the user makes or answers in SimBridge. |
| Main phone | microphone | The user's voice during that call. |

**Full-screen intent:** yes, the core function is making and receiving calls.

## 4. Videos (one for each app, unlisted on YouTube)

Use invented contacts and numbers of your own phones. No real texts.

- **SIM phone:** open the app, show the page that explains the permissions, tap *Allow*, pair the phone, turn the switch
  on and show the notification. Then send a text to the SIM and show it arriving on the main phone, and reply.
- **Main phone:** open the app, scan the code, go to the home screen, let a call ring, answer it, speak, hang up. Show
  the notification that stays.

## 5. Closed test

- A new personal account needs at least 12 testers who stay in the closed test for 14 days in a row before it may ask
  for production. This is for each app. The same 12 people can test both.
- Testers with one phone can use *Try the demo* in both apps. The real thing needs two Android phones.
- Then *Apply for production access* and answer the questions about the test.

## 6. Risks

- The SMS use is a *temporary exception* that Google has to approve. It can say no. Then the SIM phone app can only go to
  Play without texts.
- Google may not like an app that needs Shizuku for call sound. Shizuku itself is on Play.
- Reviewers may only use the demo, so the videos matter.
- There is another SimBridge with a SimBridge Gateway, for iPhone (simbridge.app), not related to this project. That is why
  the main app's name has "SIM over Wi-Fi" in it.

## 7. Licence

- GPL-2.0-or-later allows publishing on Google Play. Nobody has to be asked, but every version needs its source: push the
  tag `v<version>` before the files go up.
- The original authors are named in the app (About) and in THIRD_PARTY_NOTICES.md. The licence text is inside both apps.
