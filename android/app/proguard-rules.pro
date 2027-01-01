# Release-only rules. R8 is on for the `release` build type in app/build.gradle.
#
# The default `proguard-android-optimize.txt` already covers the obvious cases (Activities,
# Services, Receivers, Views, `Parcelable`, enums referenced by name). What follows is only
# what R8's reachability analysis cannot see from this app's own code.
#
# What is NOT here, deliberately:
#  - Gson. This codebase never binds JSON to a class: `Json.kt` walks a `JsonElement` tree by
#    key (`walk`, `optString`, `objects`) and the only entry point is `JsonParser.parseString`.
#    There is no reflective field access to preserve, and keeping model fields "just in case"
#    would cost real kilobytes for nothing.
#  - media3, Compose, Coil. They ship their own consumer rules.
#  - The core modules. `:core:*` is plain Kotlin with no reflection, no JNI and no codegen.

# DownloadService lives in its own process (":TrosicDownloadService") and talks to the activity
# over a Messenger. Handler subclasses are named in the parcelled IMessenger binder, so the
# class has to survive with its name.
-keep class app.trosic.DownloadService$*Handler { *; }

# Kotlin metadata is only needed by tools that read it reflectively (Gson's Kotlin adapter,
# kotlinx.serialization). Neither is used here, so dropping it is free space.
-dontwarn kotlin.reflect.**
-dontwarn kotlinx.coroutines.debug.**
