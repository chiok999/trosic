# P0 Runbook — Toolchain Bump (Kotlin 2.4.21 / JDK 21 / compileSdk 37)

**Branch:** `p0/toolchain-kotlin-2.4` — one PR, one purpose, zero feature code.
**Tag before starting:** `pre-p0-toolchain` (this is the revert anchor).
**Estimated effort:** half a day of agent time + one CI cycle.

## Acceptance criteria (all must be green before merge)

1. `./gradlew assembleDebug assembleRelease` passes locally and in CI (Temurin 21).
2. No file in the diff imports `com.metrolist.*` (P0 purity rule).
3. `./gradlew dependencies --configuration debugRuntimeClasspath` still resolves;
   no version conflicts flagged by Gradle's alignment warnings.
4. App launches on an emulator/device: cold start, one Compose screen navigation,
   playback of a local/offline item if Trosic has one.
5. `git diff pre-p0-toolchain..HEAD --stat` touches only: `gradle-wrapper.properties`,
   `gradle/libs.versions.toml`, root + module `build.gradle.kts`, CI yaml, and the
   mechanical fallout of compiler strictness (imports, deprecation fixes).

## Steps

### 0. Baseline evidence (5 min)

```bash
git checkout -b p0/toolchain-kotlin-2.4
git tag pre-p0-toolchain
bash scripts/toolchain-audit.sh | tee p0-baseline.txt
```

Keep `p0-baseline.txt` out of the PR (or commit it under `docs/` if you like audit trails).

### 1. JDK 21 (15 min)

- CI: `actions/setup-java` with `distribution: temurin, java-version: '21'`
  (see `ci/toolchain-gate.yml`).
- Local: install Temurin 21; point `org.gradle.java.home` (optional, `gradle.properties`)
  or rely on toolchain auto-detection.
- In `app/build.gradle.kts`: set Kotlin/Java target to 21:

```kotlin
kotlin {
    jvmToolchain(21)
}
android {
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
```

Note: bytecode level does not change runtime minSdk requirements — D8 desugars
language constructs; `minSdk` stays untouched.

### 2. Gradle wrapper (10 min)

```properties
# gradle/wrapper/gradle-wrapper.properties
distributionUrl=https\://services.gradle.org/distributions/gradle-9.5.0-bin.zip
```

Rationale: Kotlin 2.4.x is officially compatible with Gradle 7.6.3–9.5.0 (2.4.0 notes;
KMP table extends 2.4.20–2.4.21 to 9.7.0), and AGP 9.3.x requires Gradle 9.
`gradle/actions/wrapper-validation@v4` must pass in CI.

### 3. Version catalog (the heart — 20 min)

Apply `gradle-patches/libs.versions.toml`. Then resolve the three ⚠ VERIFY pins:

```bash
# ksp: pick the newest 2.4.21-* tag
curl -s https://api.github.com/repos/google/ksp/releases | rg '2\.4\.21-[0-9]'
# hilt: latest stable at https://github.com/google/dagger/releases
# room: latest stable at https://developer.android.com/jetpack/androidx/releases/room
```

### 4. AGP + Kotlin plugins (30 min)

- Root `build.gradle.kts`: declare plugins via catalog
  (`com.android.application` 9.3.1, `org.jetbrains.kotlin.android` 2.4.21,
  `org.jetbrains.kotlin.plugin.compose` 2.4.21, `com.google.devtools.ksp` `ksp`,
  `com.google.dagger.hilt.android` `hilt`, plus serialization/parcelize if used —
  all Kotlin plugins ride the same 2.4.21 train).
- **Delete every `composeOptions { kotlinCompilerExtensionVersion = ... }` block.**
  Since Kotlin 2.0 the Compose compiler ships inside Kotlin; the extension flag is
  dead weight and can actually fight the plugin.
- AGP 9.x removes APIs deprecated during 8.x. Expect DSL churn (mostly imports and
  renamed blocks); Android Studio's AGP Upgrade Assistant handles the mechanical part.
  If AGP 9 blocks you on something structural, fall back to the newest AGP 8.x your
  Studio offers that accepts `compileSdk 37` + Gradle 8.14.x — still inside Kotlin
  2.4's supported AGP floor of 8.5.2. Record the deviation in the PR description.

### 5. Room / Hilt riders (30 min)

- Room: bump to the pinned 2.7+/2.8.x, keep `room-compiler` on KSP.
- Hilt: bump to the pinned version; if any module still uses `kapt`, migrate it to
  KSP now (`ksp(hilt-compiler)` instead of `kapt(hilt-compiler)`). Do not carry kapt
  across a two-minor Kotlin jump — it is the single flakiest rider.

### 6. compileSdk 37 (10 min)

```kotlin
android {
    compileSdk = 37
    // targetSdk stays at its current value — do NOT bump behavior flags in P0
}
```

Install the Android 17 SDK platform in CI (ubuntu-latest images ship recent SDKs;
the build itself downloads platform 37 automatically on first use).

### 7. Compose BOM — do nothing (0 min)

Keep `composeBom = "2024.09.03"` (runtime 1.7.x). Google's official position: with
the Compose Compiler Gradle plugin (Kotlin 2.0+) the Compose↔Kotlin compatibility
matrix no longer applies. Fallback triggers (only if CI shows real breakage):

- Compose compiler emits code referencing runtime APIs missing in 1.7.x → bump BOM
  to the current stable in a **separate commit** within the same PR, titled
  `P0.5: compose BOM bump (compiler/runtime alignment)`.
- Screenshot/UI tests diff wildly → same treatment, and check strong-skipping notes
  in the Compose release notes.

### 8. CI gate (20 min)

Add `p0-toolchain/ci/toolchain-gate.yml` as `.github/workflows/toolchain-gate.yml`.
It runs the wrapper validation + Temurin 21 + `assembleDebug assembleRelease`.
Branch protection: require the `p0-toolchain-gate` check for `main`.

### 9. Compile fallout sweep (time-boxed: 2h)

Expect, in rough order of likelihood:

| Symptom | Fix |
|---|---|
| Deprecation warnings-turned-errors | mechanical; prefer `@Suppress("DEPRECATION")` only with a `// P0` comment and a linked follow-up |
| K2 strictness on smart-casts/generics | fix at the call site; no `!!` hammering |
| Hilt/KSP version mismatch error | pin mismatch — recheck the VERIFY pins resolved to the same Kotlin train |
| Compose compiler errors | verify `plugin.compose` is applied; if runtime-missing-symbol errors → BOM fallback trigger (step 7) |
| Lint NewApi errors against API 37 symbols | only if you kept compileSdk 36 — P0 bumps compileSdk, so this should not appear |

### 10. Merge & revert protocol

- Merge only with the full gate green + manual smoke test.
- **Revert = single `git revert -m 1 <merge-sha>`** — the branch was designed to be
  one logical unit. Do not merge P1 wiring until this PR is on `main` and released
  to at least an internal build.

## Explicit non-goals

- No `innertubex`/`quackjs` dependencies (that is P1).
- No targetSdk change, no minSdk change, no ProGuard rule edits beyond what the
  toolchain forces, no refactors "while we're here".
