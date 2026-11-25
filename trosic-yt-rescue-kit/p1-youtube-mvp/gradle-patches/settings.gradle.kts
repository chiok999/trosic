// Trosic — settings.gradle.kts ADDITION for P1 (JitPack, group-scoped).
// Merge the maven{} block into the existing dependencyResolutionManagement block.
// The content{} filter keeps JitPack from shadowing other dependency resolution.

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // MetrolistGroup artifacts ONLY (innertubex v0.13.1 + quackjs 0.1.4, GPL-3.0).
        // Tag-pinned — never float this to a moving ref.
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.MetrolistGroup.innertubex")
                includeGroup("com.github.MetrolistGroup.quackjs")
            }
        }
    }
}

rootProject.name = "Trosic"
include(":app")
// ...keep Trosic's existing modules...
