# Trosic × Metrolist innertubex — Engineering Rescue Kit

Everything Trosic needs to (a) clear the Kotlin 2.4 toolchain wall and (b) ship the
lean, no-login YouTube Music MVP on top of `MetrolistGroup/innertubex`.

**Read first:** `Trosic_Kotlin_2.4_Migration_Playbook.docx` (sits next to this folder)
is the master document — claim verification, version matrix, risk register, licensing.
The files here are the executable half of that plan, laid out for a coding agent.

## Order of operations

```
P0 (this week, zero YouTube code)
 1. scripts/toolchain-audit.sh          → inventory what Trosic actually runs today
 2. Resolve the three ⚠ VERIFY pins     → libs.versions.toml (ksp / hilt / room)
 3. p0-toolchain/RUNBOOK.md             → execute step by step on p0/toolchain-kotlin-2.4
 4. p0-toolchain/ci/toolchain-gate.yml  → green gate = merge, single-commit revert otherwise

P1 (after P0 lands)
 5. p1-youtube-mvp/BLUEPRINT.md         → lean MVP architecture, tokenless client lineup
 6. p1-youtube-mvp/gradle-patches/*     → JitPack repos + innertubex/quackjs wiring
 7. p1-youtube-mvp/ci/innertubex-probe.yml → optional workflow that proves the wall is down
 8. p1-youtube-mvp/src-examples/*       → seam interfaces + probe to drop into the repo
```

## The one rule

P0 contains **zero YouTube code**. If a diff in the P0 branch imports
`com.metrolist.*`, the branch is wrong — revert that file and keep the toolchain
bump clean and revertable on its own.

## The three ⚠ VERIFY pins

Version numbers that depend on upstream release pages and cannot be pinned from
memory. Take two minutes before the first build:

| Pin | Where | How to resolve |
|---|---|---|
| `ksp` | `p0-toolchain/gradle/libs.versions.toml` | newest `2.4.21-*` tag at github.com/google/ksp/releases |
| `hilt` | same | latest Hilt release with KSP support (dagger.dev) |
| `room` | same | latest stable androidx.room on developer.android.com/jetpack/androidx/releases/room |

Everything else in the toml is pinned to versions verified against public release
notes in November 2026 (Kotlin 2.4.21, AGP 9.3.1, Gradle 9.5.0).

## Sources the kit relies on

- Your deep-dive MD: `Metrolist-YouTube-Music-Without-Login-Deep-Dive.md`
- github.com/MetrolistGroup/innertubex (README: JitPack coordinates, v0.13.1, 2026-11-23)
- kotlinlang.org — Kotlin 2.4.0 release notes (Gradle 7.6.3–9.5.0 compatibility)
- Google KMP compatibility table — Kotlin 2.4.20–2.4.21 ↔ AGP 8.5.2–9.3.1, Gradle 7.6.3–9.7.0
- developer.android.com — Android 17 (API 37) SDK setup, Compose↔Kotlin map
  ("with the Compose Compiler Gradle plugin you don't check Compose↔Kotlin compatibility")

## License reality (already accepted by product decision)

innertubex + quackjs + faraday are GPL-3.0. Consuming them makes Trosic a combined
GPL-3.0 work when distributed. Keep license notices, distribute under GPL-3.0,
and read `Playbook §8` before the first public APK leaves the building.
