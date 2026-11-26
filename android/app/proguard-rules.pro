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

# jaudiotagger resolves tag and frame body classes *by name*, from a table of strings keyed on
# the four-character frame ids it finds in the file (Mp3v2Frames/Mp4TagFieldName and friends,
# which do Class.forName(...).newInstance()). R8 cannot follow a name out of a map, so without
# this the library compiles, links, and then throws on the first MP3 whose tags it tries to
# read - which in this app is the library scanner, i.e. the first thing a new user does.
# Keep it whole. It is a few hundred KB of a release build that is tens of megabytes smaller
# than the one it replaces.
-keep class org.jaudiotagger.** { *; }
-keep interface org.jaudiotagger.** { *; }

# DownloadService lives in its own process (":TrosicDownloadService") and talks to the activity
# over a Messenger. Handler subclasses are named in the parcelled IMessenger binder, so the
# class has to survive with its name.
-keep class app.trosic.DownloadService$*Handler { *; }

# The PO token minter's JavaScript bridge. po_token.html calls these seven methods **by name**
# (`PoTokenBridge.onTokenResult(...)` and friends, injected as string literals), and R8 cannot
# follow a name out of a string. AGP's default rules do keep @JavascriptInterface members today -
# but that is a default of the Android Gradle Plugin, not a guarantee of R8, and becoming
# dependent on it silently is exactly how a release-only failure gets born.
#
# The failure would be invisible everywhere except a real phone running a *release* APK: the
# minter would load its WebView, call into a bridge whose methods were renamed or removed, and
# time out. Playback would fail with no error that points at shrinking, and the device test would
# read "YouTube does not work on this phone" when the truth is "R8 removed our bridge". The moment
# the PO token is required (which is the whole point of the minter) that is total failure of the
# route, not degradation.
#
# Kept whole rather than member-by-member: the class is ~500 lines in one file, the whole route's
# token path lives in it, and a keep rule whose scope does not match the code is how the next
# @JavascriptInterface method gets forgotten. `tools/check_r8_bridge.py` then proves these names
# exist in the shrunk release APK rather than trusting this comment.
-keep class app.trosic.youtube.potoken.BotGuardPoTokenMinter { *; }

# Kotlin metadata is only needed by tools that read it reflectively (Gson's Kotlin adapter,
# kotlinx.serialization). Neither is used here, so dropping it is free space.
-dontwarn kotlin.reflect.**
-dontwarn kotlinx.coroutines.debug.**

# jaudiotagger was written for the desktop JVM and reaches for classes that do not exist on
# Android. It has always handled their absence at runtime; what it cannot handle is R8, which
# fails the *build* on an unresolvable reference instead of leaving it to the library.
#
# The one CI actually hit: `org.jaudiotagger.logging.LogFormatter.<init>` reads the line
# separator through `sun.security.action.GetPropertyAction`, a JDK-internal class with no
# Android equivalent. R8 reported
#   Missing class sun.security.action.GetPropertyAction
# and stopped the release build.
#
# These are `-dontwarn`, not `-keep`: the classes are genuinely absent and keeping them is not
# possible. That is safe only because the code paths are unreachable here - `LogFormatter` is
# jaudiotagger's own console logger, which this app never configures, and the AWT/Swing paths
# are its image handling, which is not how cover art gets decoded on a phone. If that ever
# changes, this is where the crash would come from.
-dontwarn sun.security.**
-dontwarn sun.misc.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn javax.imageio.**
