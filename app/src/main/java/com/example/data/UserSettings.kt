package com.example.data

import android.content.Context

enum class HudTextScale(val label: String, val multiplier: Float) {
    COMPACT("Small", 0.90f),
    STANDARD("Standard", 1.0f),
    LARGE("Large", 1.18f)
}

data class UserSettings(
    val sfxVolume: Float = 0.75f,
    val textScale: HudTextScale = HudTextScale.STANDARD,
    val kitingAutoAim: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val supporterPassOwned: Boolean = false,
    val tipsCount: Int = 0
) {
    val isSupporter: Boolean
        get() = supporterPassOwned || tipsCount > 0
}

class UserSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UserSettings {
        val vol = prefs.getFloat(KEY_SFX_VOLUME, 0.75f).coerceIn(0f, 1f)
        val scaleName = prefs.getString(KEY_TEXT_SCALE, HudTextScale.STANDARD.name)
        val scale = HudTextScale.entries.firstOrNull { it.name == scaleName } ?: HudTextScale.STANDARD
        val kitingAutoAim = prefs.getBoolean(KEY_KITING_AUTO_AIM, true)
        val vibrationEnabled = prefs.getBoolean(KEY_VIBRATION_ENABLED, true)
        val supporterPassOwned = prefs.getBoolean(KEY_SUPPORTER_PASS, false)
        val tipsCount = prefs.getInt(KEY_TIPS_COUNT, 0).coerceAtLeast(0)
        return UserSettings(
            sfxVolume = vol,
            textScale = scale,
            kitingAutoAim = kitingAutoAim,
            vibrationEnabled = vibrationEnabled,
            supporterPassOwned = supporterPassOwned,
            tipsCount = tipsCount
        )
    }

    fun save(settings: UserSettings) {
        prefs.edit()
            .putFloat(KEY_SFX_VOLUME, settings.sfxVolume.coerceIn(0f, 1f))
            .putString(KEY_TEXT_SCALE, settings.textScale.name)
            .putBoolean(KEY_KITING_AUTO_AIM, settings.kitingAutoAim)
            .putBoolean(KEY_VIBRATION_ENABLED, settings.vibrationEnabled)
            .putBoolean(KEY_SUPPORTER_PASS, settings.supporterPassOwned)
            .putInt(KEY_TIPS_COUNT, settings.tipsCount.coerceAtLeast(0))
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "veiled_compass_prefs"
        const val KEY_SFX_VOLUME = "sfx_volume"
        const val KEY_TEXT_SCALE = "text_scale"
        const val KEY_KITING_AUTO_AIM = "kiting_auto_aim"
        const val KEY_VIBRATION_ENABLED = "vibration_enabled"
        const val KEY_SUPPORTER_PASS = "supporter_pass_owned"
        const val KEY_TIPS_COUNT = "tips_count"
    }
}
