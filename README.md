# Clock

A small clock app for Android 16 and later. It has four tabs: Clock, Alarm, Timer and Stopwatch.
It looks like the Android Contacts app, and it uses only the standard Android APIs.

The alarm rings full screen when the phone is locked or its screen is off. When you use the
phone, the alarm shows a small card. All alarms and timers come back after a restart.

## Features

- **Clock**: your own time, plus a list of places in other time zones.
- **Alarm**: one alarm or a repeat alarm, with label, sound, vibration and snooze.
- **Timer**: several timers at the same time, and saved timers for the times you use often.
- **Stopwatch**: start, pause, lap and reset.
- **Search**: one field for alarms and timers.
- **Settings**: snooze length, silence after, time format and gradual alarm volume.
- Light and dark theme.

The app does not draw over other apps. Android decides how to show a ringing alarm, so the app
needs no special permission for that.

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

The workflow in `.github/workflows/release.yml` builds a signed release APK when you push a tag
that starts with `v`, or when you start it by hand. Add these secrets to the repository first:

| Secret | What it holds |
| --- | --- |
| `KEYSTORE_BASE64` | The keystore file, converted with `base64 -w 0 clock.jks` |
| `KEYSTORE_PASSWORD` | The store password |
| `KEY_ALIAS` | The key alias, here `clock` |
| `KEY_PASSWORD` | The key password |

The workflow builds the APK, runs the unit tests and checks the signature. The APK is then in
the run's artifacts. To make a release, push a tag such as `v0.1.1`:

```
git tag v0.1.1
git push clock v0.1.1
```

## Test the build on a phone

`RELEASE-TEST.md` has a list of checks for a real phone. The release build renames classes with
R8, so run the list before you ship a release.

## App icon

The clock face is the GrapheneOS Clock launcher icon (Apache-2.0), recolored white on deep pink
(`#C2185B`), drawn the same way as the Contacts and Dialtone icons. The same glyph is the
monochrome layer, so the icon follows the phone's themed icons. See `NOTICE`.

## License

Copyright 2026 jawsh207

Licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE) for the full text, and
[NOTICE](NOTICE) for the parts that come from others.
You may not use this project except in compliance with that license.
