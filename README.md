# Trosic

<p align="center">
  <img src="./assets/banner.png" alt="Trosic" width="100%">
</p>

Trosic is an independent Android app for browsing and playing music from Deezer. It is based on
ReFreezer and is not affiliated with or endorsed by Deezer.

**Latest release:** [v1.10.79](https://github.com/chiok999/trosic/releases/tag/v1.10.79).
The current source build is v1.10.80 (version code 131) and is not released yet.

## Features

- Browse, search, and play Deezer music; manage a queue and view full-screen lyrics with animated gradients, 215 built-in palettes, and editable custom gradients.
- Use favourites, library, family profiles, and playback preferences.
- Check for app updates and install a downloaded update through Android.
- Save eligible tracks for offline playback inside Trosic's encrypted, app-private storage; play
  and manage saved tracks in Settings. They are not exported as portable audio files.

Music availability and offline eligibility depend on Deezer, your account, and your region. The
offline-save path is new in this source branch and has not yet been verified against a live account
or on a device.

## Sign-in

Sign-in uses an ARL session cookie from a Deezer account; password sign-in is not available in this
build. An ARL is sensitive and can expire. Only enter it in a build you trust, and never share or
commit it.

## Build

A JDK 17 and Android SDK are required. From the repository root:

```bash
cd android
./gradlew :app:assembleDebug
```

Run the JVM unit tests with `./gradlew test` from the `android` directory. Automated checks and
smoke testing do not verify successful sign-in or playback with a real Deezer account; see
[`docs/current-state.md`](./docs/current-state.md) for the current verification status and limits.

## Licence

Trosic is GPL-3.0 software derived from ReFreezer and Freezer. See [`LICENSE`](./LICENSE) and
[`NOTICE`](./NOTICE). Deezer's name and marks belong to Deezer; use of Deezer is subject to its
[terms](https://www.deezer.com/legal/cgu).
