#!/usr/bin/env bash
# (Re)generate build_runner outputs for the app and its bundled local packages.
#
# Upstream did this with a PowerShell script that read .gitmodules. The submodules are
# vendored as plain directories here, so the package list is explicit. Only packages
# that actually declare `build_runner` are run through it (the platform plugins don't).
#
# Usage: ./run_build_runner.sh [--skip-clean]

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PACKAGES=(custom_navigator equalizer_flutter external_path move_to_background scrobblenaut)
SKIP_CLEAN="${1:-}"

if [[ ! -f "$ROOT/lib/.env" ]]; then
  echo "error: lib/.env is missing. Copy lib/.env.example to lib/.env and fill in your API keys." >&2
  exit 1
fi

has_build_runner() { grep -q '^[[:space:]]*build_runner:' "$1/pubspec.yaml"; }

generate() {
  local dir="$1" name="$2"
  echo "==> $name ($dir)"
  if has_build_runner "$dir"; then
    ( cd "$dir" && dart run build_runner build --delete-conflicting-outputs )
  else
    echo "    no code generation in $name, skipped"
  fi
}

for pkg in "${PACKAGES[@]}"; do
  if [[ ! -d "$ROOT/$pkg" ]]; then
    echo "warning: $pkg not found, skipping" >&2
    continue
  fi
  echo "==> pub get: $pkg"
  ( cd "$ROOT/$pkg" && flutter pub get )
  generate "$ROOT/$pkg" "package $pkg"
done

echo "==> main project"
cd "$ROOT"
if [[ "$SKIP_CLEAN" != "--skip-clean" ]]; then
  flutter clean
fi
flutter pub get
if has_build_runner "$ROOT"; then
  dart run build_runner build --delete-conflicting-outputs
fi
echo "done"
