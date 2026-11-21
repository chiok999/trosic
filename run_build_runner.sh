#!/usr/bin/env bash
# (Re)generate build_runner outputs for the app and its bundled local packages.
#
# Upstream did this with a PowerShell script that read .gitmodules. The submodules are
# vendored as plain directories here, so the package list is explicit.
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

build_runner() {
  local dir="$1" name="$2"
  echo "==> $name ($dir)"
  (
    cd "$dir"
    flutter pub get
    if [[ "$SKIP_CLEAN" != "--skip-clean" ]]; then
      dart run build_runner clean
    fi
    dart run build_runner build --delete-conflicting-outputs
  )
}

for pkg in "${PACKAGES[@]}"; do
  if [[ -d "$ROOT/$pkg" ]]; then
    build_runner "$ROOT/$pkg" "package $pkg"
  else
    echo "warning: $pkg not found, skipping" >&2
  fi
done

echo "==> main project"
cd "$ROOT"
flutter clean
flutter pub get
if [[ "$SKIP_CLEAN" != "--skip-clean" ]]; then
  dart run build_runner clean
fi
dart run build_runner build --delete-conflicting-outputs
