package app.trosic.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.trosic.R

/** The nine supplied soundwave adaptive icons. Midnight is the launcher default. */
internal enum class AppIcon(
    val title: String,
    private val aliasName: String,
    @DrawableRes val previewRes: Int,
) {
    MIDNIGHT("Midnight", "MidnightIconActivity", R.drawable.app_icon_preview_midnight),
    ELECTRIC("Electric", "ElectricIconActivity", R.drawable.app_icon_preview_electric),
    OCEAN("Ocean", "OceanIconActivity", R.drawable.app_icon_preview_ocean),
    EMERALD("Emerald", "EmeraldIconActivity", R.drawable.app_icon_preview_emerald),
    GOLD("Gold", "GoldIconActivity", R.drawable.app_icon_preview_gold),
    CRIMSON("Crimson", "CrimsonIconActivity", R.drawable.app_icon_preview_crimson),
    SUNSET("Sunset", "SunsetIconActivity", R.drawable.app_icon_preview_sunset),
    NEON_PINK("Neon Pink", "NeonPinkIconActivity", R.drawable.app_icon_preview_neon_pink),
    ACID_LIME("Acid Lime", "AcidLimeIconActivity", R.drawable.app_icon_preview_acid_lime);

    private fun component(context: Context) =
        ComponentName(context.packageName, "app.trosic.$aliasName")

    companion object {
        private fun legacyPearlComponent(context: Context) =
            ComponentName(context.packageName, "app.trosic.PearlIconActivity")

        fun current(context: Context): AppIcon {
            val packageManager = context.packageManager
            val legacyPearl = legacyPearlComponent(context)
            if (packageManager.getComponentEnabledSetting(legacyPearl) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            ) {
                // A previous release may have left Pearl as the only enabled alias. The manifest
                // keeps a recovery entry so install remains launchable; migrate it to Midnight.
                apply(context, MIDNIGHT)
                return MIDNIGHT
            }
            val selected = entries.firstOrNull {
                packageManager.getComponentEnabledSetting(it.component(context)) ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            if (selected != null) {
                // The recovery alias defaults on only so an update cannot leave the app unlaunchable.
                packageManager.setComponentEnabledSetting(
                    legacyPearl,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
                return selected
            }
            // If a stale component state leaves no current alias enabled, restore Midnight so the
            // launcher stays usable.
            apply(context, MIDNIGHT)
            return MIDNIGHT
        }

        /** Enable the next alias first so a launcher entry is never left disabled during a switch. */
        fun apply(context: Context, icon: AppIcon) {
            val packageManager = context.packageManager
            packageManager.setComponentEnabledSetting(
                icon.component(context),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            packageManager.setComponentEnabledSetting(
                legacyPearlComponent(context),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
            entries.filterNot { it == icon }.forEach { other ->
                packageManager.setComponentEnabledSetting(
                    other.component(context),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}

@Composable
internal fun AppIconPickerContent() {
    val context = LocalContext.current
    var selected by remember(context) { mutableStateOf(AppIcon.current(context)) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SettingsCard {
            Column(
                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text("Choose your Trosic icon", style = TrosicType.settingTitle, color = T.c.t1)
                Text(
                    "Swipe through nine flat soundwave themes. Tap one to change your launcher icon.",
                    style = TrosicType.settingSub,
                    color = T.c.t3,
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            AppIcon.entries.forEach { icon ->
                val isSelected = icon == selected
                val shape = RoundedCornerShape(Radius.card)
                Column(
                    modifier = Modifier
                        .width(120.dp)
                        .clip(shape)
                        .background(T.c.s1)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) T.c.brand else T.c.line,
                            shape = shape,
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = {
                                runCatching { AppIcon.apply(context, icon) }
                                    .onSuccess {
                                        selected = icon
                                        error = null
                                    }
                                    .onFailure {
                                        error = "The launcher icon could not be changed. Try again."
                                    }
                            },
                        )
                        .semantics { contentDescription = "${icon.title} app icon" }
                        .padding(horizontal = Spacing.xs, vertical = Spacing.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(icon.previewRes),
                            contentDescription = null,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(Radius.card)),
                        )
                    }
                    Text(icon.title, style = TrosicType.settingTitle, color = T.c.t1)
                    Text(
                        if (isSelected) "Selected" else "",
                        style = TrosicType.settingSub,
                        color = T.c.brand,
                        modifier = Modifier.height(16.dp),
                    )
                }
            }
        }

        error?.let { message ->
            Text(message, style = TrosicType.settingSub, color = T.c.danger)
        }
    }
}
