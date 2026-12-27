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
import androidx.compose.ui.res.stringResource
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
    val saveCardError = stringResource(R.string.replay_save_card_error)
    val saveSquareError = stringResource(R.string.replay_save_square_error)
    val shareCardError = stringResource(R.string.replay_share_card_error)
    val shareSquareError = stringResource(R.string.replay_share_square_error)
    val savedMessage = stringResource(R.string.replay_saved)
    val restartLabel = stringResource(R.string.replay_restart)
    val shareLabel = stringResource(R.string.replay_share)
    val squareLabel = stringResource(R.string.replay_square)
    val saveLabel = stringResource(R.string.replay_save)
    val saveSquareLabel = stringResource(R.string.replay_save_square)
    val shareSummaryTitle = stringResource(R.string.replay_share_summary_title, data.brand, data.title)
    val shareSquareTitle = stringResource(R.string.replay_share_square_title, data.brand, data.title)
    val saveSquareTitle = stringResource(R.string.replay_year_square_title, data.year)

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
        if (target != null) run(saveCardError) {
            val app = context.applicationContext
            ShareExport.save(app, ShareExport.render(app, data, reducedMotion, artwork), target)
            toast(savedMessage)
        }
    }
    val squarePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { target ->
        if (target != null) run(saveSquareError) {
            val app = context.applicationContext
            ShareExport.save(app, ShareExport.renderSquareSummary(app, data, artwork), target)
            toast(savedMessage)
        }
    }

    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(restartLabel, clock::replay)
        PillButton(shareLabel, enabled = !busy, onClick = {
            run(shareCardError) {
                val file = ShareExport.render(context.applicationContext, data, reducedMotion, artwork)
                ShareExport.share(context, file, shareSummaryTitle)
            }
        })
        PillButton(squareLabel, enabled = !busy, onClick = {
            run(shareSquareError) {
                val file = ShareExport.renderSquareSummary(context.applicationContext, data, artwork)
                ShareExport.share(context, file, shareSquareTitle)
            }
        })
        PillButton(saveLabel, enabled = !busy, onClick = {
            try {
                picker.launch(ShareExport.fileName)
            } catch (e: ActivityNotFoundException) {
                Log.e("Replay26", "No document picker", e)
                toast(saveCardError)
            }
        })
        PillButton(saveSquareLabel, enabled = !busy, onClick = {
            try {
                squarePicker.launch(saveSquareTitle)
            } catch (e: ActivityNotFoundException) {
                Log.e("Replay26", "No document picker", e)
                toast(saveSquareError)
            }
        })
    }
}
