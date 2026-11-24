package app.trosic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.trosic.SettingsPreferences
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.SettingsTheme

/** The native settings landing page, with choices backed by the shared Flutter settings file. */
@Composable
internal fun SettingsScreen(
    preferences: SettingsPreferences,
    signedIn: Boolean,
    appVersion: String,
    onBack: () -> Unit,
    onOpenUpdates: () -> Unit,
    onSignOut: () -> Unit,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
    onTheme: (SettingsTheme) -> Unit,
) {
    var wifiPicker by remember { mutableStateOf(false) }
    var mobilePicker by remember { mutableStateOf(false) }
    var themePicker by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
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
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }

        SettingsSection("Account")
        SettingsRow(
            title = "Music account",
            subtitle = if (signedIn) "Signed in on this device" else "Not signed in",
            trailing = if (signedIn) "Sign out" else null,
            onClick = if (signedIn) {
                { confirmSignOut = true }
            } else {
                null
            },
        )

        SettingsSection("App")
        SettingsRow(
            title = "App updates",
            subtitle = "Check GitHub releases, read what changed, and install signed updates",
            onClick = onOpenUpdates,
        )

        SettingsSection("Streaming")
        SettingsRow(
            title = "Wi-Fi quality",
            subtitle = "Used on unmetered connections",
            trailing = qualityLabel(preferences.wifiQuality),
            onClick = { wifiPicker = true },
        )
        SettingsRow(
            title = "Mobile data quality",
            subtitle = "Used on metered connections",
            trailing = qualityLabel(preferences.mobileQuality),
            onClick = { mobilePicker = true },
        )

        SettingsSection("Appearance")
        SettingsRow(
            title = "Theme",
            subtitle = "Follow the system, or choose a fixed appearance",
            trailing = preferences.theme.label,
            onClick = { themePicker = true },
        )

        SettingsSection("About")
        SettingsRow(
            title = "Trosic",
            subtitle = "Version $appVersion",
        )
        Spacer(Modifier.height(24.dp))
    }

    if (wifiPicker) {
        QualityPicker(
            title = "Wi-Fi quality",
            selected = preferences.wifiQuality,
            onDismiss = { wifiPicker = false },
            onChoose = { quality ->
                wifiPicker = false
                onWifiQuality(quality)
            },
        )
    }
    if (mobilePicker) {
        QualityPicker(
            title = "Mobile data quality",
            selected = preferences.mobileQuality,
            onDismiss = { mobilePicker = false },
            onChoose = { quality ->
                mobilePicker = false
                onMobileQuality(quality)
            },
        )
    }
    if (themePicker) {
        ThemePicker(
            selected = preferences.theme,
            onDismiss = { themePicker = false },
            onChoose = { theme ->
                themePicker = false
                onTheme(theme)
            },
        )
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out of your account?") },
            text = { Text("You can reconnect from Trosic or paste your account session again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    onSignOut()
                }) { Text("Sign out") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsSection(title: String) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    trailing: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val clickModifier = onClick?.let { action -> Modifier.clickable(onClick = action) } ?: Modifier
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickModifier)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        if (trailing != null) {
            Text(
                trailing,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun QualityPicker(
    title: String,
    selected: Int,
    onDismiss: () -> Unit,
    onChoose: (Int) -> Unit,
) {
    val choices = listOf(
        SettingsFile.QUALITY_MP3_128 to "MP3 128 kbps",
        SettingsFile.QUALITY_MP3_320 to "MP3 320 kbps",
        SettingsFile.QUALITY_FLAC to "FLAC",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                choices.forEach { (quality, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onChoose(quality) }
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == quality, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun ThemePicker(
    selected: SettingsTheme,
    onDismiss: () -> Unit,
    onChoose: (SettingsTheme) -> Unit,
) {
    val choices = listOf(
        SettingsTheme.SYSTEM to "System",
        SettingsTheme.DARK to "Dark",
        SettingsTheme.LIGHT to "Light",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Theme") },
        text = {
            Column {
                choices.forEach { (theme, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onChoose(theme) }
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == theme, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

private fun qualityLabel(quality: Int): String = when (quality) {
    SettingsFile.QUALITY_MP3_128 -> "128 kbps"
    SettingsFile.QUALITY_MP3_320 -> "320 kbps"
    SettingsFile.QUALITY_FLAC -> "FLAC"
    SettingsFile.QUALITY_ASK -> "Ask (saved)"
    else -> "Default"
}

private val SettingsTheme.label: String
    get() = when (this) {
        SettingsTheme.SYSTEM -> "System"
        SettingsTheme.DARK -> "Dark"
        SettingsTheme.LIGHT -> "Light"
    }
