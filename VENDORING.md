# Vendoring record

This repository vendors the upstream **ReFreezer** source tree instead of tracking it as a fork or
clone. This file records exactly what was imported, from where, and how it was modified.

## Imported sources

| Path | Upstream repository | Commit | Upstream license |
|---|---|---|---|
| `/` (app) | https://github.com/DJDoubleD/refreezer (`master`) | `2bb8009` | GPL-3.0 (`LICENSE`) |
| `custom_navigator/` | https://github.com/DJDoubleD/custom_navigator (`master`) | `37f9fc5` | MIT (`custom_navigator/LICENSE`) |
| `equalizer_flutter/` | https://github.com/DJDoubleD/equalizer_flutter (`main`) | `dc9b3e2` | MIT (`equalizer_flutter/LICENSE`) |
| `external_path/` | https://github.com/DJDoubleD/external_path (`main`) | `c26cfcc` | MIT (`external_path/LICENSE`) |
| `move_to_background/` | https://github.com/DJDoubleD/move_to_background (`master`) | `600f91b` | MIT (`move_to_background/LICENSE`) |
| `scrobblenaut/` | https://github.com/DJDoubleD/Scrobblenaut (`main`) | `6966422` | Nebulino Public License (`scrobblenaut/LICENSE`) |

Import method: `git archive` of the upstream `HEAD` tree, plus a checkout of each submodule at the
exact commit recorded in upstream's `.gitmodules`/index. Only tracked files were imported — no
`.git` directories, build outputs, or credentials.

## Deliberate deviations from upstream

1. **Submodules flattened into plain directories.** Upstream declares five `git submodule`
   dependencies; their contents were copied in at the pinned commits so this repo is self-contained
   and `git clone` needs no `--recurse-submodules`. Upstream's `.gitmodules` was removed.
2. **`move_to_background/doc/` removed.** It contained ~70 MB / 5,200 generated dartdoc HTML files,
   unrelated to building the app.
3. **Build helper made submodule-free.** `run_build_runner.ps1` no longer reads `.gitmodules`; it
   iterates a fixed list of local packages, and a POSIX `run_build_runner.sh` was added.
4. **Docs reorganized.** The upstream `README.md` is preserved verbatim at `docs/upstream-README.md`;
   this repo's `README.md` documents the vendored layout and build steps.
5. **`lib/.env.example` added.** Upstream's `lib/.env` (Deezer/Last.fm API credentials) is
   gitignored and was never published; the example file documents the required keys without
   containing any secrets.
6. **`equalizer_flutter/pubspec.yaml` SDK upper bound widened** from `<3.0.0` to `<4.0.0`.
   The pinned plugin still declared `sdk: ">=2.17.0 <3.0.0"`, which makes `pub` refuse to resolve
   the dependency graph on any Dart 3 SDK. Only the constraint changed; the plugin's language
   version (2.17) and code are untouched.

## Licenses

The application code is **GPL-3.0** — redistribution of this tree (modified or not) must remain
GPL-3.0 and preserve [`LICENSE`](./LICENSE) and attribution to the ReFreezer authors. The bundled
local packages keep their own licenses (MIT and Nebulino Public License), whose full texts remain in
each package directory. `assets/fonts`, `assets/icons`, and the bundled `.aar`/decryptor code retain
their respective upstream licensing.

## Updating

Re-import from upstream following the procedure in the [README](./README.md#updating-from-upstream),
then update the commit SHAs in the table above.
