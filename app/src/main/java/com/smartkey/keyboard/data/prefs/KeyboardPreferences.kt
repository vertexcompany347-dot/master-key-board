package com.smartkey.keyboard.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class KeyboardPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadFromPrefs())
    val config: StateFlow<KeyboardConfig> = _config.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _config.value = loadFromPrefs()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun update(transform: (KeyboardConfig) -> KeyboardConfig) {
        val updated = transform(_config.value)
        saveToPrefs(updated)
        _config.value = updated
    }

    private fun loadFromPrefs(): KeyboardConfig {
        val defaults = KeyboardConfig()
        val themeName = prefs.getString(KEY_THEME, defaults.themePreset.name)
        val shapeName = prefs.getString(KEY_SHAPE, defaults.keyShape.name)
        val fontName = prefs.getString(KEY_FONT, defaults.fontStyle.name)
        val sizeName = prefs.getString(KEY_SIZE, defaults.keySize.name)

        return KeyboardConfig(
            themePreset = enumValueOrDefault(themeName, defaults.themePreset),
            customBackgroundColor = prefs.getInt(KEY_CUSTOM_BG, defaults.customBackgroundColor),
            customKeyColor = prefs.getInt(KEY_CUSTOM_KEY, defaults.customKeyColor),
            customAccentColor = prefs.getInt(KEY_CUSTOM_ACCENT, defaults.customAccentColor),
            customKeyTextColor = prefs.getInt(KEY_CUSTOM_TEXT, defaults.customKeyTextColor),
            keyShape = enumValueOrDefault(shapeName, defaults.keyShape),
            fontStyle = enumValueOrDefault(fontName, defaults.fontStyle),
            keySize = enumValueOrDefault(sizeName, defaults.keySize),
            soundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, defaults.soundEnabled),
            soundVolume = prefs.getFloat(KEY_SOUND_VOLUME, defaults.soundVolume),
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION_ENABLED, defaults.vibrationEnabled),
            vibrationDurationMs = prefs.getInt(KEY_VIBRATION_MS, defaults.vibrationDurationMs),
            showNumberRow = prefs.getBoolean(KEY_NUMBER_ROW, defaults.showNumberRow),
            showKeyPopup = prefs.getBoolean(KEY_POPUP, defaults.showKeyPopup),
            autoCapitalize = prefs.getBoolean(KEY_AUTO_CAP, defaults.autoCapitalize),
            doubleSpacePeriod = prefs.getBoolean(KEY_DOUBLE_SPACE, defaults.doubleSpacePeriod),
            autoCaptureEnabled = prefs.getBoolean(KEY_AUTO_CAPTURE, defaults.autoCaptureEnabled),
            ignoreSensitiveClips = prefs.getBoolean(KEY_IGNORE_SENSITIVE, defaults.ignoreSensitiveClips)
        )
    }

    private fun saveToPrefs(cfg: KeyboardConfig) {
        prefs.edit()
            .putString(KEY_THEME, cfg.themePreset.name)
            .putInt(KEY_CUSTOM_BG, cfg.customBackgroundColor)
            .putInt(KEY_CUSTOM_KEY, cfg.customKeyColor)
            .putInt(KEY_CUSTOM_ACCENT, cfg.customAccentColor)
            .putInt(KEY_CUSTOM_TEXT, cfg.customKeyTextColor)
            .putString(KEY_SHAPE, cfg.keyShape.name)
            .putString(KEY_FONT, cfg.fontStyle.name)
            .putString(KEY_SIZE, cfg.keySize.name)
            .putBoolean(KEY_SOUND_ENABLED, cfg.soundEnabled)
            .putFloat(KEY_SOUND_VOLUME, cfg.soundVolume)
            .putBoolean(KEY_VIBRATION_ENABLED, cfg.vibrationEnabled)
            .putInt(KEY_VIBRATION_MS, cfg.vibrationDurationMs)
            .putBoolean(KEY_NUMBER_ROW, cfg.showNumberRow)
            .putBoolean(KEY_POPUP, cfg.showKeyPopup)
            .putBoolean(KEY_AUTO_CAP, cfg.autoCapitalize)
            .putBoolean(KEY_DOUBLE_SPACE, cfg.doubleSpacePeriod)
            .putBoolean(KEY_AUTO_CAPTURE, cfg.autoCaptureEnabled)
            .putBoolean(KEY_IGNORE_SENSITIVE, cfg.ignoreSensitiveClips)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String?, fallback: T): T {
        if (name == null) return fallback
        return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
    }

    companion object {
        private const val PREFS_NAME = "smartkey_preferences"
        private const val KEY_THEME = "theme_preset"
        private const val KEY_CUSTOM_BG = "custom_bg"
        private const val KEY_CUSTOM_KEY = "custom_key"
        private const val KEY_CUSTOM_ACCENT = "custom_accent"
        private const val KEY_CUSTOM_TEXT = "custom_text"
        private const val KEY_SHAPE = "key_shape"
        private const val KEY_FONT = "font_style"
        private const val KEY_SIZE = "key_size"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_SOUND_VOLUME = "sound_volume"
        private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
        private const val KEY_VIBRATION_MS = "vibration_ms"
        private const val KEY_NUMBER_ROW = "show_number_row"
        private const val KEY_POPUP = "show_popup"
        private const val KEY_AUTO_CAP = "auto_cap"
        private const val KEY_DOUBLE_SPACE = "double_space"
        private const val KEY_AUTO_CAPTURE = "auto_capture"
        private const val KEY_IGNORE_SENSITIVE = "ignore_sensitive"
    }
}
