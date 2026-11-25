#!/usr/bin/env bash
# Trosic toolchain audit — run BEFORE the P0 bump (baseline) and AFTER (verification).
# Prints the current toolchain facts and the target matrix side by side.
# No assumptions about repo layout: scans the common locations; blanks mean "not found",
# which is itself useful information for the runbook.

set -euo pipefail

BOLD="\033[1m"; DIM="\033[2m"; RESET="\033[0m"
ROOT="${1:-.}"

say() { printf "%b\n" "$1"; }

say "${BOLD}== Trosic toolchain audit ==${RESET} ($(date -u +%Y-%m-%dT%H:%M:%SZ))"
say "repo: ${ROOT}"
say ""

say "${BOLD}-- Runtime --${RESET}"
if command -v java >/dev/null 2>&1; then
    say "java        : $(java -version 2>&1 | head -n1)"
else
    say "java        : NOT FOUND"
fi
if [ -x "$ROOT/gradlew" ]; then
    say "gradle      : $("$ROOT/gradlew" --version 2>/dev/null | rg '^Gradle ' || true)"
else
    say "gradle      : no ./gradlew wrapper at repo root"
fi
say ""

say "${BOLD}-- Wrapper --${RESET}"
WRAPPER="$ROOT/gradle/wrapper/gradle-wrapper.properties"
if [ -f "$WRAPPER" ]; then
    rg 'distributionUrl' "$WRAPPER" || true
else
    say "gradle-wrapper.properties: NOT FOUND"
fi
say ""

say "${BOLD}-- Version catalog / build files --${RESET}"
for f in "$ROOT/gradle/libs.versions.toml"; do
    [ -f "$f" ] || continue
    say "${DIM}# $f${RESET}"
    rg -i '^(kotlin|agp|ksp|hilt|room|composeBom|coroutines)\s*=' "$f" || say "(no matching version entries)"
done
for f in "$ROOT/build.gradle.kts" "$ROOT/app/build.gradle.kts" "$ROOT/build.gradle" "$ROOT/app/build.gradle"; do
    [ -f "$f" ] || continue
    say "${DIM}# $f${RESET}"
    rg -i 'com\.android\.(application|library)|org\.jetbrains\.kotlin\.[a-z.]|devtools\.ksp|dagger\.hilt|compileSdk|jvmToolchain|kotlinCompilerExtensionVersion|sourceCompatibility|targetCompatibility' "$f" || say "(no toolchain lines matched)"
done
say ""

say "${BOLD}-- Annotation processors / kapt sweep --${RESET}"
KAPT_HITS="$(rg -l 'kapt\(|apply plugin: .kapt.|id\(.kapt.\)' --glob '*.kts' --glob '*.gradle' "$ROOT" 2>/dev/null || true)"
if [ -n "$KAPT_HITS" ]; then
    say "kapt usage FOUND (migrate to KSP during P0):"
    echo "$KAPT_HITS"
else
    say "kapt: none detected"
fi
KSP_HITS="$(rg -l 'devtools\.ksp' --glob '*.kts' --glob '*.gradle' --glob '*.toml' "$ROOT" 2>/dev/null || true)"
if [ -n "$KSP_HITS" ]; then
    say "ksp usage:"
    echo "$KSP_HITS"
else
    say "ksp: none detected"
fi
say ""

say "${BOLD}-- Target matrix (after P0) --${RESET}"
cat <<'EOF'
  component      current (assumed)   target
  -------------- ------------------- ------------------------------------
  Kotlin         2.1.20              2.4.21 (+ all org.jetbrains.kotlin.* plugins)
  JDK            17                  21 (Temurin)
  compileSdk     36                  37 (Android 17)
  targetSdk      unchanged           unchanged in P0
  Gradle         8.x                 9.5.0 (wrapper)
  AGP            8.x                 9.3.1 (fallback: newest AGP 8.x ok w/ API 37)
  KSP            2.1.x-*             newest 2.4.21-* tag (VERIFY)
  Hilt           existing            latest KSP-capable (VERIFY)
  Room           existing            latest 2.7+/2.8.x (VERIFY)
  Compose BOM    2024.09.03          KEEP (fallback triggers: RUNBOOK §7)
EOF
say ""
say "${DIM}Diff reality check: run me again after the bump and paste both outputs into the PR.${RESET}"
