package app.trosic.replay26.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.player.PlayerClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import android.widget.Toast

/** Replay, Share and Save, shown once the film has ended. */
@Composable
fun EndActions(
    data: ReplayData,
    clock: PlayerClock,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    artwork: Map<String, Bitmap> = emptyMap(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun run(failure: String, action: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Replay26", failure, e)
                toast(failure)
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { target ->
        if (target != null) run("Couldn't save the card") {
            val app = context.applicationContext
            ShareExport.save(app, ShareExport.render(app, data, reducedMotion, artwork), target)
            toast("Saved")
        }
    }

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton("Replay", clock::replay)
        PillButton("Share", enabled = !busy, onClick = {
            run("Couldn't share the card") {
                val file = ShareExport.render(context.applicationContext, data, reducedMotion, artwork)
                ShareExport.share(context, file, "${data.brand} ${data.title}")
            }
        })
        PillButton("Save", enabled = !busy, onClick = {
            try {
                picker.launch(ShareExport.fileName)
            } catch (e: ActivityNotFoundException) {
                Log.e("Replay26", "No document picker", e)
                toast("Couldn't save the card")
            }
        })
    }
}
