# Browse Log

Saves the address of every page opened in Brave (Android) into a private, locked list
inside this app. Brave's own history can stay empty (use Private tabs).

## Setup

1. Install the APK.
2. Settings > Apps > Browse Log > ⋮ > **Allow restricted settings** (needed for sideloaded apps on Android 13+).
3. Open Browse Log, tap **Turn on logging**, open Browse Log in Accessibility and turn it on.
4. Browse in Brave. Open Browse Log (fingerprint or PIN) to see the log.

## How it works

An AccessibilityService that listens only to Brave reads the address bar (`url_bar`).
An address is saved after it stays the same for 1.5 seconds. The log is a SQLite file in the
app's private storage; nothing leaves the phone. The screen is FLAG_SECURE.

## Build

Codemagic, workflow "Browse Log APK" (`codemagic.yaml`), started manually.
`app/browselog.keystore` is a throwaway key so updates install over each other.
