# trosic

A self-contained checkout of **[ReFreezer](https://github.com/DJDoubleD/refreezer)** — an alternative
Deezer music streaming & downloading client for Android, written in Flutter/Dart, based on Freezer.

The upstream sources are vendored into this repository so the project builds without fetching any
extra repositories (the upstream `git submodule` dependencies are included as plain directories here).

| | |
|---|---|
| **Upstream** | [`DJDoubleD/refreezer`](https://github.com/DJDoubleD/refreezer) (`master`) |
| **Vendored commit** | [`2bb8009`](https://github.com/DJDoubleD/refreezer/commit/2bb8009) — *"Implement App Icon selection…"* |
| **Upstream snapshot date** | 2025-06-11 |
| **License** | GPL-3.0 ([`LICENSE`](./LICENSE)) — see [`VENDORING.md`](./VENDORING.md) for bundled third-party licenses |
| **Platform** | Android (Flutter 3.32.2 / Dart 3.8.1, target API 34) |

## Layout

```
android/               Android host app (Gradle, Kotlin/Java audio + decryptor services)
lib/                   Flutter application code
  api/                 Deezer / Last.fm API clients
  service/             Audio, download & scrobbling services
  ui/                  Screens
  languages/           Generated i18n strings
assets/                Fonts, images, screenshots
translations/           Crowdin translation sources
custom_navigator/      Local Flutter packages (previously git submodules)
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
$EDITOR lib/.env   # fill in your own Deezer client id/secret + Last.fm keys

# 3. Generate code (settings.g.dart, env.g.dart, i18n, and local packages)
./run_build_runner.sh        # Linux/macOS
# .\run_build_runner.ps1     # Windows PowerShell

# 4. Build
flutter build apk --split-per-abi --release
```

For release builds you also need a keystore; see
[the upstream instructions](./docs/upstream-README.md#generate-your-own-keys). Debug builds work
without one: `flutter build apk --debug`.

Full upstream feature list, screenshots and legal notes are preserved in
[`docs/upstream-README.md`](./docs/upstream-README.md).

## Updating from upstream

```bash
# fetch the latest upstream state into a temp clone, then re-sync the tree
git clone --recurse-submodules https://github.com/DJDoubleD/refreezer.git /tmp/refreezer
rsync -a --delete --exclude '.git*' --exclude 'doc/api' /tmp/refreezer/ ./
# re-apply local tweaks (README, VENDORING.md, lib/.env.example, run_build_runner.sh)
git diff
```

## Disclaimer

ReFreezer was not developed for piracy, but for educational and private usage. It may be illegal to
use in your country. ReFreezer uses Deezer's public and internal APIs but is not endorsed, certified
or otherwise approved by Deezer; the Deezer brand and name are trademarks of their respective owner.
See [`docs/upstream-README.md`](./docs/upstream-README.md#disclaimer--legal) for the full disclaimer.
