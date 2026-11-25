// Trosic — :app build.gradle.kts TARGET STATE after P0 (diff-oriented view).
// Merge the marked blocks into the existing file; do not delete project-specific
// config (flavors, signing, proguard files, etc.).

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)   // replaces the old composeOptions mechanism
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.trosic.app"         // keep Trosic's actual namespace
    compileSdk = 37                       // P0: was 36 — Android 17 (API 37)

    defaultConfig {
        applicationId = "com.trosic.app"  // unchanged
        // minSdk / targetSdk UNCHANGED in P0 — do not touch behavioral flags here
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21   // P0: was 17
        targetCompatibility = JavaVersion.VERSION_21
    }

    // ❌ DELETE this entire block — obsolete since Kotlin 2.0's Compose compiler plugin.
    // Kept here as a reminder because leaving it behind actively fights the new plugin.
    // composeOptions {
    //     kotlinCompilerExtensionVersion = "1.5.x"
    // }

    buildFeatures {
        compose = true                    // stays — the plugin does the rest
        buildConfig = true                // keep whatever Trosic had
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"  // keep Trosic's existing excludes
    }
}

kotlin {
    jvmToolchain(21)                      // P0: Temurin 21 everywhere (local + CI)
}

dependencies {
    // Compose — BOM UNCHANGED in P0 (2024.09.03 / runtime 1.7.x)
    implementation(platform(libs.compose.bom))
    // ...existing androidx.compose.* deps without individual versions (BOM-managed)...

    // Room + Hilt — bumped riders, compilers on KSP (NOT kapt)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.kotlinx.coroutines.android)
}
