package app.trosic.replay26.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** User choices, persisted across launches. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("replay26", Context.MODE_PRIVATE)

    private var reduceMotionState by mutableStateOf(store.getBoolean("reduceMotion", false))
    private var hapticsState by mutableStateOf(store.getBoolean("haptics", true))
    private var soundState by mutableStateOf(store.getBoolean("sound", true))

    var reduceMotion: Boolean
        get() = reduceMotionState
        set(value) {
            reduceMotionState = value
            store.edit { putBoolean("reduceMotion", value) }
        }

    var haptics: Boolean
        get() = hapticsState
        set(value) {
            hapticsState = value
            store.edit { putBoolean("haptics", value) }
        }

    var sound: Boolean
        get() = soundState
        set(value) {
            soundState = value
            store.edit { putBoolean("sound", value) }
        }
}
