# Trosic

<p align="center">
  <img src="./assets/banner.png" alt="Trosic" width="100%">
</p>

Trosic is an independent Android app for browsing and playing music from Deezer. It is based on
ReFreezer and is not affiliated with or endorsed by Deezer.

**Latest release:** [v1.10.64](https://github.com/chiok999/trosic/releases/tag/v1.10.64). The current
source build is v1.10.65 and has not been released yet.

## Features

- Browse, search, and play Deezer music; manage a queue and view lyrics.
- Use favourites, library, family profiles, and playback preferences.
- Check for app updates and install a downloaded update through Android.

Music availability depends on Deezer, your account, and your region. Trosic does not provide a
user-managed music download library or promise offline playback.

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
