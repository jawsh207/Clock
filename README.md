# Clock

A small clock app for Android 16 and later. It has four tabs: Clock, Alarm, Timer and Stopwatch.
It looks like the Android Contacts app, in your wallpaper's colours, and it uses only the
standard Android APIs: no Google services and no internet.

The alarm rings full screen when the phone is locked or its screen is off. When you use the
phone, the alarm shows a small card. All alarms and timers come back after a restart.

## Screenshots

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="The time here and at home, and your places"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Alarms"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Timers">

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Timers and the stopwatch in the notification shade"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="A finished timer"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="200" alt="The screen saver">

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" width="200" alt="Stopwatch"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" width="200" alt="Alarms in dark mode"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" width="200" alt="Settings">

Taken on an emulator by the Screenshots workflow (`.github/workflows/screenshots.yml`).

## Features

- **Clock**: your own time, plus a list of places in other time zones. Away from home, your home
  time shows too.
- **Alarm**: one alarm or a repeat alarm, with label, sound, vibration and snooze. Two hours
  before an alarm, a quiet note offers **Dismiss now**; a repeating alarm can skip its next ring.
- **Timer**: several timers at the same time, saved timers, and **+1 min**.
- **Stopwatch**: start, pause, lap and reset.
- **Notifications** for a running timer and the stopwatch, ticking on their own, with buttons to
  pause, add a minute, lap or reset.
- **Screen saver**: a bedside clock in seven-segment digits while the phone charges.
- **Widgets**: digital clock, analog clock, next alarm and world clocks.
- **Search**: one field for alarms and timers.
- **Settings**: snooze length, silence after, time format, gradual alarm volume, what the volume
  buttons do on a ringing alarm, the timer sound, and the home time zone.
- Light and dark theme, in the wallpaper's colours.
- **Voice assistants and other apps** can set an alarm or a timer, turn alarms off, and dismiss
  or snooze a ring, through Android's standard clock requests.

The app does not draw over other apps. Android decides how to show a ringing alarm, so the app
needs no special permission for that.

## Voice assistants and other apps

The app answers Android's standard clock requests, the same ones the system's clock app answers.
Only apps that hold Android's `SET_ALARM` permission, such as voice assistants, can send them.

| Request | What the app does |
| --- | --- |
| Set an alarm | Adds the alarm with its time, days, label, vibration and sound, or turns on the same alarm if it is already there. With no time, the new-alarm screen opens. |
| Set a timer | Starts the timer with its length and name. With no length, the Timer tab opens with the wheels out. |
| Dismiss an alarm | Stops the alarm that rings. A request that names alarms by time, by label, the next one or all of them turns those off. |
| Snooze an alarm | Snoozes the alarm that rings, for the length asked or the one in Settings. |
| Dismiss a timer | Stops the timer that rings. |
| Show alarms or timers | Opens the Alarm or Timer tab. |

Unless the request asks to skip the app, setting an alarm or a timer also opens its tab. The app
has no silent alarm, so a request for a silent alarm uses the phone's default sound.

## Permissions

| Permission | Why |
| --- | --- |
| Exact alarms | Alarms and timers ring at the exact minute, also in sleep |
| Run at startup | Alarms, timers and the stopwatch come back after a restart |
| Notifications | The ring, the running timer and stopwatch, and the upcoming-alarm note; asked for on the first start |
| Full screen notifications | A ring covers the lock screen; asked for on the first start |
| Foreground service (media playback) | The ring keeps sounding with the app closed |
| Vibrate, wake lock | The ring buzzes, and the phone stays awake while it sounds |

The app has no internet permission.

## Requirements

- Android 16 or later on the phone. The app does not run on older Android versions.
- Android Studio or a command line build. The build needs JDK 17 or later.

## Build

Build a debug APK:

```
./gradlew :app:assembleDebug
```

Build a release APK:

```
./gradlew :app:assembleRelease
```

The release APK is in `app/build/outputs/apk/release/`. It is shrunk and optimized with R8.

## Sign a release build

Make a keystore, then make a file named `keystore.properties` in the project root:

```
storeFile=release-signing/clock.jks
storePassword=your-store-password
keyAlias=clock
keyPassword=your-key-password
```

Keep the keystore and this file out of git. `.gitignore` already does that. With no
`keystore.properties` file, the release build uses the debug key, so you can still test it.

## GitHub build

Every push to `main` builds a signed release APK on GitHub Actions and runs the unit tests. The
APK is in the run's artifacts, and it installs as an update: each build has a higher version
code. Add these secrets to the repository first:

| Secret | What it holds |
| --- | --- |
| `KEYSTORE_BASE64` | The keystore file, converted with `base64 -w 0 clock.jks` |
| `KEYSTORE_PASSWORD` | The store password |
| `KEY_ALIAS` | The key alias, here `clock` |
| `KEY_PASSWORD` | The key password |

## Make a release

A release builds the signed APK, tags the commit `vX.Y.Z`, and publishes a GitHub Release named
"Clock X.Y.Z" with `clock-X.Y.Z.apk`, the notes, a list of every change since the last release,
and the APK's SHA-256. Any one of these starts it:

- **From the browser:** open the repository's **Actions** tab, pick **Build release**, tap
  **Run workflow**, and choose a patch, minor or major bump, or type an exact version. A one-line
  summary is optional.
- **With written notes:** add `release-notes/vX.Y.Z.md` (for a version not released yet) and
  push it to `main`. That build makes the release, with the file at the top of its notes.
- **From GitHub's Releases page:** draft a new release with a new `vX.Y.Z` tag on `main`. The
  build attaches the APK, and fills in the notes if you left them empty.

The version name comes from the tag; a local build without one is version 0.2.0.

## Other workflows

- **Zapstore publish** (`zapstore-publish.yml`) and **Zapstore claim** (`zapstore-claim.yml`):
  see Zapstore below.
- **Screenshots** (`screenshots.yml`): run by hand. Opens the app on an emulator, sets up alarms
  and timers, saves each main screen, and pushes the pictures to the `screenshots` branch to be
  looked over before they replace those in `fastlane/metadata/android/en-US/images/phoneScreenshots`.

## Test the build on a phone

`RELEASE-TEST.md` has a list of checks for a real phone. The release build renames classes with
R8, so run the list before you ship a release.

## App icon

The clock face is the GrapheneOS Clock launcher icon (Apache-2.0), recolored white on deep pink
(`#C2185B`), drawn the same way as the Contacts and Dialtone icons. The same glyph is the
monochrome layer, so the icon follows the phone's themed icons. See `NOTICE`.

## Zapstore

Clock is set up for [Zapstore](https://zapstore.dev), the Nostr app store. `zapstore.yaml` is
the listing: where releases come from (each GitHub release's signed `clock-X.Y.Z.apk` and its notes)
and the text the store shows.

Releases reach Zapstore through **Actions › Zapstore publish**, run from a phone after each
release. It needs a signer app that holds your Nostr key, such as Amber or nsec.app:

1. In the signer, make a bunker connection and copy its `bunker://` link.
2. Here, under **Settings › Secrets and variables › Actions**, add it as a secret named
   `SIGN_WITH`. The same link works for every app and every run.
3. Open **Actions › Zapstore publish › Run workflow**, give your `npub` and run it. Keep the
   signer open: it asks you to approve the connection, within three minutes, then each
   signature.

The first run also claims the app for your key, signing Zapstore's claim with the release key
from this repository's secrets; the key never leaves the run. A claim lasts about two years.
The run builds Zapstore's own publishing tool, zsp, with one added file that signs the claim and a
small patch that keeps a relay that is down from blocking the request to your signer (both in
`scripts/ci/zapstore`). The listing shows on zapstore.dev a few minutes after a run. **Dry run** checks everything
(listing, APK, claim) without a signer and sends nothing.

**Zapstore claim** does the claim alone, for the **Claim this app** button on zapstore.dev:
paste the message it asks you to sign into **Actions › Zapstore claim › Run workflow**, then
copy the `signature:` and `cert:` lines from the run's summary back into the claim dialog.

## License

Copyright 2026 jawsh207

Licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE) for the full text, and
[NOTICE](NOTICE) for the parts that come from others.
You may not use this project except in compliance with that license.

The app carries these texts too, in `app/src/main/assets/licenses/`. When `LICENSE` or `NOTICE`
changes, copy it there as `LICENSE.txt` or `NOTICE.txt`.
