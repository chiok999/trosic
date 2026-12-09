package app.trosic.ui

import androidx.core.net.toUri
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.trosic.BuildConfig
import app.trosic.core.deezer.UrlConnectionHttp
import app.trosic.updates.AppRelease
import app.trosic.updates.AppUpdateDownloader
import app.trosic.updates.AppUpdateInstaller
import app.trosic.updates.GitHubUpdateChecker
import app.trosic.updates.ReleaseApk
import app.trosic.updates.hasNewerRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Settings → App updates. Uses the stable GitHub release API, as the Flutter updater did. */
@Composable
internal fun AppUpdatesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val checker = remember { GitHubUpdateChecker(UrlConnectionHttp()) }
    var release by remember { mutableStateOf<AppRelease?>(null) }
    var checkError by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var installMessage by remember { mutableStateOf<String?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    fun checkForUpdates() {
        scope.launch {
            checking = true
            checkError = null
            release = null
            downloadedApk = null
            try {
                release = withContext(Dispatchers.IO) { checker.latest() }
            } catch (error: Exception) {
                checkError = error.message?.takeIf { it.isNotBlank() }
                    ?: "Could not reach GitHub. Check your connection and try again."
            } finally {
                checking = false
            }
        }
    }

    LaunchedEffect(Unit) { checkForUpdates() }

    val comparableCurrentVersion = if (BuildConfig.DEBUG) {
        BuildConfig.VERSION_NAME.removeSuffix("-debug")
    } else {
        BuildConfig.VERSION_NAME
    }
    val currentRelease = release
    val newer = currentRelease?.let { hasNewerRelease(it, comparableCurrentVersion) } == true
    val apk = currentRelease?.apkFor(Build.SUPPORTED_ABIS.toList())

    Column(
        modifier = Modifier
            .fillMaxSize()
            // This screen replaces the whole app, including the header that normally carries the
            // status-bar inset - so without this the back arrow and title drew under the clock and
            // the notch. safeDrawing covers status bar, navigation bar and display cutout in one,
            // which is what a full-screen surface needs; the flat 24 dp it replaces covered only
            // the bottom and only partly.
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                androidx.compose.material3.Icon(IconBack, contentDescription = "Back")
            }
            Text("App updates", style = MaterialTheme.typography.headlineSmall)
        }

        Text(
            text = "Installed version: ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (BuildConfig.DEBUG) {
            Text(
                text = "This is a debug build. Stable APKs install as a separate app; update this " +
                    "build from the matching GitHub Actions artifact.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
            )
        }
        Spacer(Modifier.height(18.dp))

        when {
            checking -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text("Checking GitHub releases…", modifier = Modifier.padding(start = 12.dp))
            }

            checkError != null -> Text(
                text = "Update check failed: ${checkError}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )

            currentRelease != null -> ReleaseDetails(
                release = currentRelease,
                currentVersion = comparableCurrentVersion,
                newer = newer,
                apk = apk,
                downloadedApk = downloadedApk,
                downloading = downloading,
                downloadError = downloadError,
                installMessage = installMessage,
                onDownload = {
                    val selected = apk
                    if (selected != null) {
                        scope.launch {
                            downloading = true
                            downloadError = null
                            installMessage = null
                            try {
                                downloadedApk = withContext(Dispatchers.IO) {
                                    AppUpdateDownloader(context.cacheDir).download(selected)
                                }
                            } catch (error: Exception) {
                                downloadError = error.message?.takeIf { it.isNotBlank() }
                                    ?: "The APK could not be downloaded."
                            } finally {
                                downloading = false
                            }
                        }
                    }
                },
                onInstall = {
                    val file = downloadedApk
                    if (file != null) {
                        try {
                            val launched = AppUpdateInstaller.open(context, file)
                            installMessage = if (launched) {
                                "Android's installer opened. Confirm the update there."
                            } else {
                                "Allow Trosic to install unknown apps, return here, then tap Install update again."
                            }
                        } catch (error: Exception) {
                            installMessage = error.message?.takeIf { it.isNotBlank() }
                                ?: "Android could not open the package installer."
                        }
                    }
                },
                onOpenRelease = {
                    val releasePage = currentRelease?.pageUrl
                    if (releasePage != null) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, releasePage.toUri())
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.onFailure { error ->
                            installMessage = error.message ?: "Could not open the GitHub release page."
                        }
                    }
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = { checkForUpdates() },
            enabled = !checking && !downloading,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Text(if (release == null) "Check for updates" else "Check again")
        }
    }
}

@Composable
private fun ReleaseDetails(
    release: AppRelease,
    currentVersion: String,
    newer: Boolean,
    apk: ReleaseApk?,
    downloadedApk: File?,
    downloading: Boolean,
    downloadError: String?,
    installMessage: String?,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenRelease: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(
            text = if (newer) "Version ${release.tag} is available" else "You are up to date",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "Latest stable release: ${release.tag} · installed: $currentVersion",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (newer && !BuildConfig.DEBUG) {
            when {
                apk == null -> Text(
                    "There is no APK in this release for this device.",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 10.dp),
                )
                downloadedApk == null -> Button(
                    onClick = onDownload,
                    enabled = !downloading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                ) {
                    Text(if (downloading) "Downloading update…" else "Download update")
                }
                else -> Button(
                    onClick = onInstall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                ) {
                    Text("Install update")
                }
            }
        }
        if (downloadError != null) {
            Text(
                downloadError,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (installMessage != null) {
            Text(
                installMessage,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        TextButton(
            onClick = onOpenRelease,
            modifier = Modifier.padding(top = 2.dp),
        ) { Text("View release on GitHub") }
        if (release.notes.isNotBlank()) {
            Text(
                "Release notes",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 14.dp),
            )
            Text(
                release.notes,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
