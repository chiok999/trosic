package app.trosic.replay26.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import app.trosic.R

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
        if (target != null) run(context.getString(R.string.replay_save_card_error)) {
            val app = context.applicationContext
            ShareExport.save(app, ShareExport.render(app, data, reducedMotion, artwork), target)
            toast(context.getString(R.string.replay_saved))
        }
    }
    val squarePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { target ->
        if (target != null) run(context.getString(R.string.replay_save_square_error)) {
            val app = context.applicationContext
            ShareExport.save(app, ShareExport.renderSquareSummary(app, data, artwork), target)
            toast(context.getString(R.string.replay_saved))
        }
    }

    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(context.getString(R.string.replay_restart), clock::replay)
        PillButton(context.getString(R.string.replay_share), enabled = !busy, onClick = {
            run(context.getString(R.string.replay_share_card_error)) {
                val file = ShareExport.render(context.applicationContext, data, reducedMotion, artwork)
                ShareExport.share(context, file, context.getString(R.string.replay_share_summary_title, data.brand, data.title))
            }
        })
        PillButton(context.getString(R.string.replay_square), enabled = !busy, onClick = {
            run(context.getString(R.string.replay_share_square_error)) {
                val file = ShareExport.renderSquareSummary(context.applicationContext, data, artwork)
                ShareExport.share(context, file, context.getString(R.string.replay_share_square_title, data.brand, data.title))
            }
        })
        PillButton(context.getString(R.string.replay_save), enabled = !busy, onClick = {
            try {
                picker.launch(ShareExport.fileName)
            } catch (e: ActivityNotFoundException) {
                Log.e("Replay26", "No document picker", e)
                toast(context.getString(R.string.replay_save_card_error))
            }
        })
        PillButton(context.getString(R.string.replay_save_square), enabled = !busy, onClick = {
            try {
                squarePicker.launch(context.getString(R.string.replay_year_square_title, data.year))
            } catch (e: ActivityNotFoundException) {
                Log.e("Replay26", "No document picker", e)
                toast(context.getString(R.string.replay_save_square_error))
            }
        })
    }
}
