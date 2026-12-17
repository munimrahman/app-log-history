# Browse Log

Saves the address of every page opened in Brave (Android) into a private, locked list
inside this app, as a link-preview card: picture (a play badge for videos), title and short description. Tap an entry to open it in a popup;
long-press for Copy, Open in browser and Delete. Brave's own history can stay empty (use Private tabs).

## Setup

1. Install the APK.
2. Settings > Apps > Browse Log > ⋮ > **Allow restricted settings** (needed for sideloaded apps on Android 13+).
3. Open Browse Log, tap **Turn on logging**, open Browse Log in Accessibility and turn it on.
4. Browse in Brave. Open Browse Log (fingerprint or PIN) to see the log.

## How it works

An AccessibilityService that listens only to Brave reads the address bar (`url_bar`).
An address is saved after it stays the same for 1.5 seconds. The log is a SQLite file in the
app's private storage and is never uploaded. The screen is FLAG_SECURE.

### Network use (INTERNET permission)

- **Previews:** after an address is saved, the app asks that site for its page over https (no cookies,
  first 128 KB only, no scripts) and reads the `og:` / `twitter:` tags: title, description, picture, video or not.
  It then downloads the picture (max 4 MB) from the address the page names, often a CDN, and keeps a small JPEG
  in the app's private storage. This happens outside Brave, so Brave's shields, VPN or Tor do not apply to it,
  and it also covers addresses from Private tabs. The sites see your phone's IP address.
  Plain IP addresses and local-network names are skipped.
- Pages behind a login (for example most Facebook or Instagram posts) do not give out a picture, so they show
  no preview. The video badge only means the page says it is a video; the thumbnail is the page's own picture.
- **Popup:** tapping an entry loads the page in an in-app WebView (cookies off, cache cleared on close).
  A small built-in list of well-known ad and tracker hosts is blocked there (`AdBlock` in
  `PagePopup.kt`). It is far smaller than Brave's blocker and is not Brave's engine.

## Development

`./gradlew assembleDebug` makes a build that opens **without** fingerprint or PIN (`SKIP_LOCK` in
`app/build.gradle.kts`). `assembleRelease` always keeps the lock. Both use the same key, so either
installs over the other, and the log is kept. Do not leave the debug build on the phone for daily use.

## Build

Codemagic, workflow "Browse Log APK" (`codemagic.yaml`), started manually.
`app/browselog.keystore` is a throwaway key so updates install over each other.
