// Trosic — ROOT build.gradle.kts TARGET STATE after P0.
// Merge into the existing root file; keep any project-local config Trosic already has.
//
// Key points:
//  - every org.jetbrains.kotlin.* plugin rides the SAME 2.4.21 train (metadata contract)
//  - no apply(false) surprises: list exactly what Trosic used before, versions swapped

plugins {
    alias(libs.plugins.android.application) apply false   // AGP 9.3.1
    alias(libs.plugins.kotlin.android) apply false        // Kotlin 2.4.21
    alias(libs.plugins.kotlin.compose) apply false        // Compose compiler INSIDE Kotlin now
    alias(libs.plugins.kotlin.serialization) apply false  // only if Trosic uses it
    alias(libs.plugins.kotlin.parcelize) apply false      // only if Trosic uses it
    alias(libs.plugins.ksp) apply false                   // 2.4.21-* (same Kotlin train)
    alias(libs.plugins.hilt) apply false                  // latest KSP-capable Hilt
}
