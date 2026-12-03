# OurVerse ❤

A private universe for two people. Pair up once with an invite code, then:

- **Chat** — WhatsApp-style: text, photos (incl. 🔥 view-once), voice notes,
  reactions, read receipts, typing indicator, presence ("Active now")
- **Calls** — voice & video (WebRTC, peer-to-peer) with screen sharing
- **Us tab** — daily question (mutual reveal), mood check-in,
  special-date countdowns & milestones, memories timeline, shared to-dos
  with partner reminders
- **Instant notifications** via a foreground listener service (no paid
  push infrastructure)
- Stories, voice letters, time capsules, shared music, and couple rituals
- Themes (hand-tuned Material 3 palettes + Material You), in-app updates
  with release notes, Crashlytics, and account deletion

**Platforms:** Android app (this repo) + web/PWA companion for iPhone at
https://ourverse-98c44.web.app/app/ (source in `hosting/app/`).

## Stack

Kotlin + Jetpack Compose, WorkManager, WebRTC
(stream-webrtc-android), Firebase free tier (Auth, Firestore, Hosting,
Crashlytics). No custom server; call signaling goes through Firestore.

The web companion supports a subset of Android features. Widget and live
wallpaper implementations are absent from this checkout. Account cleanup
currently runs on the client; interrupted deletion and historic orphaned data
still require a server-side solution before claiming complete erasure.

See [the product and growth plan](docs/product/growth-and-quality-plan.md) for
the research, changes made during the review, pilot experiments, and release
blockers. Local builds and unit tests do not replace two-device flow testing.

## Build

```bash
export JAVA_HOME=~/.local/jdk ANDROID_HOME=~/Android/Sdk
./gradlew test            # unit tests
./gradlew assembleRelease # optimized APK (what users get)
```

### Call relay

Android voice and video calls use direct WebRTC connections by default. Set
`OURVERSE_TURN_ENDPOINT` at build time to support networks that require a relay.
This HTTPS endpoint should verify the Firebase ID token in the Authorization
header and return short-lived TURN credentials as
`{"iceServers":[{"urls":["turns:your-relay.example:443"],"username":"…","credential":"…"}]}`.
Keep the relay's credential-signing secret on the server.

## Release an update

```bash
# Increase versionCode and choose a new versionName in app/build.gradle.kts.
# Add release notes in app/src/main/java/com/lovenote/app/settings/Changelog.kt.
# Configure the original signing key as described in keystore/README.md.
npm ci
bash deploy-update.sh
```

The script verifies the APK uses the same signing certificate as the current
release, uploads it to `Arun125arun/ourverse`, and publishes the versioned
download URL to Firebase Hosting. It also deploys the website in `hosting/`.
OurVerse checks for updates on launch and when it returns to the foreground.
Users can download from the prompt or Settings → App update and confirm the
install through Android. The app shows release notes after installation.

## Admin

- `bash stats.sh` — usage counts (users, couples, messages/day; never content)
- Firebase console: https://console.firebase.google.com/project/ourverse-98c44

## One-time setup on a new machine

Use JDK 17, Android SDK command-line and build tools, Python 3, and Node.js.
Sign in to `gh` with release access and to the pinned `firebase-tools` CLI with Hosting deploy
access. Keep the original signing keystore backed up. Its signing certificate
must match the existing APK and its SHA-1 must be registered in Firebase.
