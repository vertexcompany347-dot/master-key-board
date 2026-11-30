package com.smartkey.keyboard.data.prefs

import android.graphics.Color
import android.graphics.Typeface

enum class KeyboardThemePreset(
    val displayName: String,
    val backgroundColor: Int,
    val toolbarColor: Int,
    val keyColor: Int,
    val keyPressedColor: Int,
    val specialKeyColor: Int,
    val accentColor: Int,
    val keyTextColor: Int,
    val secondaryTextColor: Int,
    val accentTextColor: Int,
    val isDark: Boolean
) {
    OBSIDIAN(
        displayName = "Obsidian Dark",
        backgroundColor = Color.parseColor("#0F172A"),
        toolbarColor = Color.parseColor("#1E293B"),
        keyColor = Color.parseColor("#26334A"),
        keyPressedColor = Color.parseColor("#3B4D6B"),
        specialKeyColor = Color.parseColor("#1A2436"),
        accentColor = Color.parseColor("#6366F1"),
        keyTextColor = Color.parseColor("#F8FAFC"),
        secondaryTextColor = Color.parseColor("#94A3B8"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        isDark = true
    ),
    NORDIC_LIGHT(
        displayName = "Nordic Light",
        backgroundColor = Color.parseColor("#E8EEF5"),
        toolbarColor = Color.parseColor("#DCE4EE"),
        keyColor = Color.parseColor("#FFFFFF"),
        keyPressedColor = Color.parseColor("#D1DBE8"),
        specialKeyColor = Color.parseColor("#CFD9E6"),
        accentColor = Color.parseColor("#2563EB"),
        keyTextColor = Color.parseColor("#0F172A"),
        secondaryTextColor = Color.parseColor("#475569"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        isDark = false
    ),
    MIDNIGHT_AMOLED(
        displayName = "Midnight AMOLED",
        backgroundColor = Color.parseColor("#000000"),
        toolbarColor = Color.parseColor("#0A0A0F"),
        keyColor = Color.parseColor("#18181F"),
        keyPressedColor = Color.parseColor("#2B2B36"),
        specialKeyColor = Color.parseColor("#111117"),
        accentColor = Color.parseColor("#10B981"),
        keyTextColor = Color.parseColor("#F4F4F5"),
        secondaryTextColor = Color.parseColor("#A1A1AA"),
        accentTextColor = Color.parseColor("#042F2E"),
        isDark = true
    ),
    SUNSET_CORAL(
        displayName = "Sunset Coral",
        backgroundColor = Color.parseColor("#1F1720"),
        toolbarColor = Color.parseColor("#2A1E2B"),
        keyColor = Color.parseColor("#382839"),
        keyPressedColor = Color.parseColor("#4F3850"),
        specialKeyColor = Color.parseColor("#2B1F2C"),
        accentColor = Color.parseColor("#F43F5E"),
        keyTextColor = Color.parseColor("#FFF1F2"),
        secondaryTextColor = Color.parseColor("#FDA4AF"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        isDark = true
    ),
    OCEANIC_TEAL(
        displayName = "Oceanic Teal",
        backgroundColor = Color.parseColor("#08202C"),
        toolbarColor = Color.parseColor("#0D2C3B"),
        keyColor = Color.parseColor("#133B4E"),
        keyPressedColor = Color.parseColor("#1D526B"),
        specialKeyColor = Color.parseColor("#0E2D3C"),
        accentColor = Color.parseColor("#06B6D4"),
        keyTextColor = Color.parseColor("#ECFEFF"),
        secondaryTextColor = Color.parseColor("#67E8F9"),
        accentTextColor = Color.parseColor("#083344"),
        isDark = true
    ),
    LAVENDER_MIST(
        displayName = "Lavender Mist",
        backgroundColor = Color.parseColor("#EFE9F7"),
        toolbarColor = Color.parseColor("#E4DCF2"),
        keyColor = Color.parseColor("#FFFFFF"),
        keyPressedColor = Color.parseColor("#DDD1EE"),
        specialKeyColor = Color.parseColor("#D8CBEB"),
        accentColor = Color.parseColor("#7C3AED"),
        keyTextColor = Color.parseColor("#2E1065"),
        secondaryTextColor = Color.parseColor("#6D28D9"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        isDark = false
    ),
    CUSTOM(
        displayName = "Custom Colors",
        backgroundColor = Color.parseColor("#111827"),
        toolbarColor = Color.parseColor("#1F2937"),
        keyColor = Color.parseColor("#374151"),
        keyPressedColor = Color.parseColor("#4B5563"),
        specialKeyColor = Color.parseColor("#1F2937"),
        accentColor = Color.parseColor("#8B5CF6"),
        keyTextColor = Color.parseColor("#F9FAFB"),
        secondaryTextColor = Color.parseColor("#9CA3AF"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        isDark = true
    )
}

enum class KeyShapeStyle(val displayName: String, val cornerRadiusDp: Float) {
    ROUNDED("Rounded", 8f),
    PILL("Pill", 22f),
    SQUIRCLE("Soft Square", 14f),
    SHARP("Minimal Sharp", 3f)
}

enum class KeyFontStyle(val displayName: String) {
    SANS("Modern Sans"),
    ROUNDED_MEDIUM("Bold Clean"),
    MONOSPACE("Monospace"),
    SERIF("Editorial Serif");

    fun toTypeface(): Typeface = when (this) {
        SANS -> Typeface.DEFAULT
        ROUNDED_MEDIUM -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        MONOSPACE -> Typeface.MONOSPACE
        SERIF -> Typeface.SERIF
    }
}

enum class KeySizePreset(val displayName: String, val keyHeightDp: Int, val textSizeSp: Float) {
    COMPACT("Compact", 42, 16f),
    MEDIUM("Standard", 48, 18f),
    LARGE("Large", 54, 20f),
    EXTRA_LARGE("Extra Large", 60, 22f)
}

data class ResolvedKeyboardColors(
    val backgroundColor: Int,
    val toolbarColor: Int,
    val keyColor: Int,
    val keyPressedColor: Int,
    val specialKeyColor: Int,
    val accentColor: Int,
    val keyTextColor: Int,
    val secondaryTextColor: Int,
    val accentTextColor: Int,
    val isDark: Boolean
)

data class KeyboardConfig(
    val themePreset: KeyboardThemePreset = KeyboardThemePreset.OBSIDIAN,
    val customBackgroundColor: Int = Color.parseColor("#111827"),
    val customKeyColor: Int = Color.parseColor("#2B3547"),
    val customAccentColor: Int = Color.parseColor("#6366F1"),
    val customKeyTextColor: Int = Color.parseColor("#F8FAFC"),
    val keyShape: KeyShapeStyle = KeyShapeStyle.ROUNDED,
    val fontStyle: KeyFontStyle = KeyFontStyle.SANS,
    val keySize: KeySizePreset = KeySizePreset.MEDIUM,
    val soundEnabled: Boolean = true,
    val soundVolume: Float = 0.6f,
    val vibrationEnabled: Boolean = true,
    val vibrationDurationMs: Int = 22,
    val showNumberRow: Boolean = true,
    val showKeyPopup: Boolean = true,
    val autoCapitalize: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val autoCaptureEnabled: Boolean = true,
    val ignoreSensitiveClips: Boolean = true
) {
    fun resolveColors(): ResolvedKeyboardColors {
        if (themePreset != KeyboardThemePreset.CUSTOM) {
            return ResolvedKeyboardColors(
                backgroundColor = themePreset.backgroundColor,
                toolbarColor = themePreset.toolbarColor,
                keyColor = themePreset.keyColor,
                keyPressedColor = themePreset.keyPressedColor,
                specialKeyColor = themePreset.specialKeyColor,
                accentColor = themePreset.accentColor,
                keyTextColor = themePreset.keyTextColor,
                secondaryTextColor = themePreset.secondaryTextColor,
                accentTextColor = themePreset.accentTextColor,
                isDark = themePreset.isDark
            )
        }
        val bgIsDark = isColorDark(customBackgroundColor)
        return ResolvedKeyboardColors(
            backgroundColor = customBackgroundColor,
            toolbarColor = blendColors(customBackgroundColor, customKeyColor, 0.45f),
            keyColor = customKeyColor,
            keyPressedColor = blendColors(customKeyColor, customAccentColor, 0.35f),
            specialKeyColor = blendColors(customBackgroundColor, customKeyColor, 0.65f),
            accentColor = customAccentColor,
            keyTextColor = customKeyTextColor,
            secondaryTextColor = blendColors(customKeyTextColor, customBackgroundColor, 0.42f),
            accentTextColor = if (isColorDark(customAccentColor)) Color.WHITE else Color.BLACK,
            isDark = bgIsDark
        )
    }

    companion object {
        fun isColorDark(color: Int): Boolean {
            val r = Color.red(color) / 255.0
            val g = Color.green(color) / 255.0
            val b = Color.blue(color) / 255.0
            val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
            return luminance < 0.5
        }

        fun blendColors(color1: Int, color2: Int, ratio: Float): Int {
            val inv = 1f - ratio
            val r = (Color.red(color1) * inv + Color.red(color2) * ratio).toInt().coerceIn(0, 255)
            val g = (Color.green(color1) * inv + Color.green(color2) * ratio).toInt().coerceIn(0, 255)
            val b = (Color.blue(color1) * inv + Color.blue(color2) * ratio).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }
    }
}
