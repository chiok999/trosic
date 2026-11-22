# Trosic

<p align="center">
  <img src="./assets/banner.png" alt="Trosic" width="100%">
</p>

**Trosic** is an independent, open-source music streaming & downloading client for Android —
a Deezer client you run yourself, built in Flutter/Dart.

It descends from [ReFreezer](https://github.com/DJDoubleD/refreezer), which in turn descends from
Freezer. The full lineage, licenses and per-file provenance are recorded in
[`VENDORING.md`](./VENDORING.md) and [`NOTICE`](./NOTICE); the original upstream README is kept
verbatim at [`docs/upstream-README.md`](./docs/upstream-README.md).

| | |
|---|---|
| **App name** | Trosic (`music, unfrozen`) |
| **Package** | `app.trosic` (debug: `app.trosic.debug`) |
| **Platform** | Android — Flutter 3.32.2 / Dart 3.8.1, target SDK 35 |
| **License** | GPL-3.0 ([`LICENSE`](./LICENSE)) — derivative of ReFreezer, © the ReFreezer & Freezer contributors |

## What's ours

- **Logo & brand assets** — the mark (a *T* whose stem is a stack of equalizer bars), the indigo /
  coral / violet palette, launcher icons and banner. Source mark:
  [`assets/brand/trosic_mark_source.png`](./assets/brand/trosic_mark_source.png); every derived asset
  is generated from it by [`tools/brand/build_icons.py`](./tools/brand/build_icons.py):

  ```bash
  python3 -m pip install pillow
  python3 tools/brand/build_icons.py     # rewrites all icons, in-app logos, banner
  ```

- **Three launcher-icon styles**, switchable in *Settings → App icon*:
  `Default` (gradient mark on indigo), `Aurora` (white mark on the brand gradient),
  `Ink` (dark mark on paper). Each ships as a legacy PNG per density, an adaptive icon
  (background + 108dp foreground + monochrome layer) and a picker preview.
- **Rebranded internals** — Dart package `trosic`, Java package `app.trosic`, method channels
  `app.trosic/native` & `app.trosic/downloads`, notification channels `app.trosic.audio`,
  `trosicdownloads`, `trosicupdates`, log file `trosic.log`, and the in-app updater pointing at this
  repository's releases instead of upstream's.

## Layout

```
android/               Android host app (Gradle, Java audio + decryptor services)
lib/                   Flutter application code
  api/                 Deezer / Last.fm API clients
  service/             Audio, download & scrobbling services
  ui/                  Screens
  languages/           Generated i18n strings
assets/                Fonts, icons, logo, banner, screenshots
  brand/               Source artwork the icon pipeline starts from
translations/          Crowdin translation sources
tools/brand/           Icon/banner generator
custom_navigator/      Bundled Flutter packages (previously git submodules)
equalizer_flutter/
external_path/
move_to_background/
scrobblenaut/
docs/upstream-README.md  The original upstream README, verbatim
```

## Build from source

```bash
# 1. Install Flutter 3.32.2+ (https://flutter.dev/docs/get-started/install)

# 2. Provide credentials — lib/.env is required for code generation and is NOT committed
cp lib/.env.example lib/.env
$EDITOR lib/.env   # your own Deezer client id/secret + Last.fm keys

# 3. Generate code (settings/env/i18n + bundled packages)
./run_build_runner.sh        # Linux/macOS
# .\run_build_runner.ps1     # Windows PowerShell

# 4. Build
flutter build apk --split-per-abi --release    # needs a keystore, see docs/upstream-README.md
flutter build apk --debug                      # no keystore needed
```

## Release signing

Tag builds are signed with the project's own key, supplied to CI as repository secrets
(Settings → Secrets and variables → Actions) — the keystore is never committed:

| Secret | Contents |
|---|---|
| `KEYSTORE_BASE64` | base64 of the `.p12` keystore (`base64 -w0 trosic-release.p12`) |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias inside the keystore |
| `KEY_PASSWORD` | key password |

CI writes `android/key.properties` from them and `android/app/build.gradle` signs with that key;
locally, drop your own `android/key.properties` + keystore and the same config applies. Without any
keystore the build falls back to the debug key, which is only good for testing — APKs signed with
different keys cannot be installed over each other.

Every release job prints the signing certificate's SHA-256 via `apksigner verify --print-certs`, so
a published APK can be checked against the keystore (`openssl pkcs12 … | openssl x509 -outform der |
sha256sum`).

The current signing certificate (created 2026-11-21, RSA 2048, `CN=Trosic`, valid to 2053) has the
SHA-256 fingerprint:

```
8B:13:D9:F5:66:94:D2:99:6B:69:46:DC:CD:85:09:0B:5B:53:1F:89:D3:14:CA:51:3F:8E:72:03:48:63:8D:5A
```

Keep a backup of the `.p12` and its password somewhere durable: **losing it means no future build
can update an installed app** — Android refuses an update signed by a different key.

> The first two releases (1.0.0, 1.0.1) predate this and are **debug-signed**: uninstall once before
> installing a properly signed build.

## APK size

Release APKs are per-ABI and compress their native libraries
(`android/app/build.gradle` → `packaging.jniLibs.useLegacyPackaging = true`), which is what keeps
the arm64 download at ~19 MB instead of ~39 MB. The trade-off is that Android extracts the `.so`
files at install time instead of mmapping them straight out of the APK, so first launch is a
touch slower. For store distribution prefer an app bundle (`flutter build appbundle`), where Play
delivers optimized, uncompressed-per-device APKs and the user only downloads what they need.

Bulk is `libapp.so` (AOT snapshot, ~19.5 MB uncompressed), `libflutter.so` (~11 MB) and ~16 MB of
dex — the dex is unminified because `minifyEnabled` is off. Turning R8 on (`minifyEnabled true`,
`shrinkResources true`) would cut a few MB more, but it needs keep-rules for the Java download
service and jaudiotagger, so it is deliberately left off.

## Syncing with upstream

Upstream ReFreezer still gets fixes worth having. Re-import and then re-apply the rebrand:

```bash
cp -r . /tmp/trosic-backup            # cheap safety net
git clone --recurse-submodules https://github.com/DJDoubleD/refreezer.git /tmp/refreezer
rsync -a --exclude '.git*' --exclude 'doc/api' /tmp/refreezer/ ./
git diff                              # then re-apply the renames in VENDORING.md#rebrand
```

## Legal

Trosic is **not** affiliated with, endorsed by, or approved by Deezer. The Deezer name and brand are
trademarks of their respective owner. This project exists for educational and private use, it may be
illegal to use it in your country, and it is not intended for piracy. Deezer's terms apply to any
use of their service: <https://www.deezer.com/legal/cgu>.

Trosic is free software under the GPL-3.0. It is a derivative work of ReFreezer by
[DJDoubleD](https://github.com/DJDoubleD) and the Freezer project by
[exttex](https://github.com/exttex); those copyrights and the original licenses remain in force —
see [`NOTICE`](./NOTICE) and [`docs/upstream-README.md`](./docs/upstream-README.md#disclaimer--legal).
