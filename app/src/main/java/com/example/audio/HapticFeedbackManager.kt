package com.example.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * Supported gameplay haptic feedback events.
 * [CHEST_OPENED] is reserved as a future hook when treasure chests are implemented.
 */
enum class HapticEffect {
    PLAYER_DAMAGE,
    BOSS_DOOR_LOCKED,
    CHEST_OPENED
}

interface HapticPlayer {
    fun setEnabled(enabled: Boolean)
    fun trigger(effect: HapticEffect)
}

/**
 * Android vibrator-backed haptic feedback helper that respects both the in-app
 * vibration preference and system haptic settings, degrading safely when unavailable.
 */
class HapticFeedbackManager(
    context: Context,
    initialEnabled: Boolean = true
) : HapticPlayer {
    private val appContext = context.applicationContext

    @Volatile
    private var enabled: Boolean = initialEnabled

    private val vibrator: Vibrator? by lazy {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    override fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    override fun trigger(effect: HapticEffect) {
        if (!enabled) return
        if (!isSystemHapticsAllowed()) return
        val vib = vibrator ?: return
        runCatching {
            if (!vib.hasVibrator()) return
            val (durationMs, amplitude) = when (effect) {
                HapticEffect.PLAYER_DAMAGE -> 38L to 180
                HapticEffect.BOSS_DOOR_LOCKED -> 65L to 220
                HapticEffect.CHEST_OPENED -> 45L to 150
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    private fun isSystemHapticsAllowed(): Boolean = runCatching {
        val setting = Settings.System.getInt(
            appContext.contentResolver,
            Settings.System.HAPTIC_FEEDBACK_ENABLED,
            1
        )
        setting != 0
    }.getOrDefault(true)
}
