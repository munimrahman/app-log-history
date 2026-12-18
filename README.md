# Browse Log

Saves the address of every page opened in Brave (Android) into a private, locked list
inside this app, as a link-preview card: picture (a play badge for videos), title and short description. Tap an entry to open it in a popup.
**Press and hold** a row to start selecting; after that a tap ticks or unticks any row. The bar then offers
**Bookmark (n)** (to HQ, with tags), **Copy** (the links) and **Delete (n)**; **All** / **None** tick every listed
row (search hides rows from it, so hidden rows are never touched). There is no "clear everything" button.
Each row, and the popup's header, has an **open in browser** icon and a **bookmark** icon. Brave's own history can stay empty (use Private tabs).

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

## HQ bookmarks

The bookmark icon sends `POST https://hq.munimrahman.com/api/bookmarks` with `{ url, title, savedAt }`, the same
endpoint WebTune uses (HQ plan: `my-hq/plan/bookmarks-plan.md`). HQ is behind Cloudflare Access, so the call needs an
Access **service token**. Tap **HQ** in the app and type the Client ID and Client Secret. They are kept in the app's
private storage only, never in the source or git. Saving the same URL again updates the bookmark, it does not
duplicate it. The icon fills in once HQ answered `200`. Without a token the icon opens the token form instead.
Saving asks for **tags** (optional, comma separated, 1-32 characters, at most 10; HQ lower-cases them). Your existing
HQ tags are offered as chips (`GET /api/bookmarks/tags`, which the service token may read). Several selected
links can be bookmarked at once with the same tags. Saving a link again just adds tags.

## Which browser opens links

The **open in browser** icon uses the browser chosen under **Settings > Open links in**. The default, "System default",
is whatever Android has as the default browser (Settings > Apps > Default apps > Browser). Pick a specific installed
browser there to always use it. The popup inside the app is a WebView, separate from this setting.
Best to create a separate service token for this app in Cloudflare (Zero Trust > Access > Service Auth) and add it
to the same Access policy WebTune uses, so either can be revoked on its own.

## Development

`./gradlew assembleDebug` makes a build that opens **without** fingerprint or PIN (`SKIP_LOCK` in
`app/build.gradle.kts`). `assembleRelease` always keeps the lock. Both use the same key, so either
installs over the other, and the log is kept. Do not leave the debug build on the phone for daily use.

## Build

Codemagic, workflow "Browse Log APK" (`codemagic.yaml`), started manually.
`app/browselog.keystore` is a throwaway key so updates install over each other.

## Phone-wide logger (phase 1, `phone-logger` branch only)

Adds, on top of Browse Log, a second set of logging that is unrelated to Brave:

- **Notifications** (`NotifLogService`, a `NotificationListenerService`): every app's notification
  title and text, saved to `events.db`. Turned on from the "Open Settings" prompt the app shows
  on open until it's granted (Notification access, a per-app toggle Android requires by hand).
- **Screen text** (`ScreenTextService`, a second `AccessibilityService`, separate from `LogService`):
  the visible text of whatever app is in front, any app, saved to `events.db`. Turned on the same
  way (Accessibility > Screen Text, a second entry alongside Browse Log's own `LogService`).
- **Calls, SMS, contacts, photos/screenshots, location**: read live from Android's own providers
  and services (`SystemLogs.kt`) each time the dashboard asks; nothing is copied into this app's
  storage. Location is a single "last known fix" (GPS or network, whichever is newer), not a
  tracked history - Android keeps no history of it either, so there is nothing to store.
  Needs the matching runtime permissions, requested automatically on open (see below).
  Each of `SystemLogs`' functions returns `{ "items": [...], "error": null | "..." }`: a missing
  permission, an OEM restriction, or Android 14's "Select photos" partial-access grant all show
  up as a plain-English `error` on the dashboard instead of a silent, unexplained empty list.
- **Dashboard**: `DashboardServer` is a small built-in HTTP server (plain `ServerSocket`, no
  library) kept alive by the `DashboardService` foreground service. On the same WiFi, open
  `http://<phone's LAN IP>:8090/` in a browser (PC or phone) to see everything above, tab by
  tab. The server starts itself (see below); its IP is shown in the long-press settings screen's
  "Device Log status" entry, and in the persistent notification while it is running. Each photo
  has a download link (`/api/photo/<id>?dl=1`, sent with `Content-Disposition: attachment`)
  alongside its thumbnail (`/api/photo/<id>`, no download header).

**Starts itself.** `PhoneLogger.ensureStarted()` (called from `MainActivity.onCreate`) asks for
whatever of call log / SMS / contacts / photos / location permission is still missing, and
starts the dashboard server, every time the app is opened - no separate settings trip needed
for those. `BootReceiver` restarts the server after the phone reboots. Accessibility (Screen
Text) and Notification access cannot be turned on this way: Android only allows the user to
enable those from its own Settings screens, for any app. `PhoneLogger.promptSetupIfNeeded()`
(called from `MainActivity.onResume`) shows a direct "Open Settings" dialog for whichever of
the two is still off, one at a time, instead of requiring a trip through a nested settings menu.

**No lock screen, blank app screen.** This branch's `MainActivity` has no fingerprint/PIN lock
(unlike Browse Log's own `main` branch) and shows nothing by default - a plain blank screen, by
request. Everything this app logs is only ever viewed through the dashboard below, never shown
on the phone itself. A long-press on the blank screen opens a small settings list (HQ token,
which browser links open in, `DeviceLogActivity`'s status/Accessibility/Notification shortcuts)
for troubleshooting only. The app's name and icon (`strings.xml` / `ic_launcher_fg.xml`) are
generic ("Notes", a plain page-with-lines glyph) rather than naming what it does - but this is
only a discreet, honest label, not a disguise: nothing on the screen pretends to be a different,
working app (no fake note-taking UI, no fake calculator). A request to build an actual working
decoy app (e.g. a functioning fake calculator or notes app hiding this one) was declined, since
that specific technique - a working front that misleads whoever opens the app - is what
distinguishes stalkerware from an ordinary discreetly-named personal tool, independent of intent.

If call log or photos still show an error after the permission is granted in the app's own
Settings page, some OEMs (common on budget/Chinese-brand phones sold in Bangladesh: Xiaomi/MIUI,
Itel, Symphony, Transsion brands) have a second, separate permission/privacy panel on top of
stock Android's that also has to be allowed - check Settings > Apps > Notes > Permissions
(and any separate "Autostart" / "Other permissions" section the phone's own Settings app has)
rather than assuming the standard Android permission dialog alone is enough.

No encryption and no online database for this phase; everything stays in local SQLite /
Android's own providers, served only to the same WiFi network. `main` (plain Browse Log) does
not have any of this.
