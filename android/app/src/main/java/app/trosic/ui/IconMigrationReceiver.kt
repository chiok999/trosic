package app.trosic.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Restores a valid launcher alias after updates that retire a previously selected icon. */
class IconMigrationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { AppIcon.current(context) }
            .onFailure { error -> Log.w("TrosicIcons", "Could not migrate the launcher icon selection", error) }
    }
}
