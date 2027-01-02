package my.kalendarmalaysia.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class ThemePreset(
    val id: String,
    val label: String,
    val colorInt: Int,
    val hex: String
)

/**
 * Single source of truth for resolved widget appearance.
 * Shared by all 5 Jetpack Glance widgets and the live preview in WidgetSettingsActivity.
 */
data class ResolvedWidgetTheme(
    val mode: String,
    val isDarkBackground: Boolean,
    val bgBaseColorInt: Int,
    val bgAlphaPercent: Int,
    val bgWithAlphaInt: Int,
    val borderColorInt: Int,
    val sheenTopColorInt: Int,
    val primaryTextInt: Int,
    val mutedTextInt: Int,
    val accentRawInt: Int,
    val accentTextInt: Int,
    val pillBgInt: Int,
    val todayBgInt: Int,
    val todayTextInt: Int
) {
    val primary: Color get() = Color(primaryTextInt)
    val muted: Color get() = Color(mutedTextInt)
    val accent: Color get() = Color(accentTextInt)
    val accentRaw: Color get() = Color(accentRawInt)
    val todayText: Color get() = Color(todayTextInt)
}

/**
 * Persistent global widget appearance preferences in SharedPreferences("kalendar_widget_prefs").
 * Backward-compatible with existing installs that only stored "glass_mode".
 */
object WidgetAppearanceStore {
    const val PREFS_NAME = "kalendar_widget_prefs"
    const val KEY_GLASS_MODE = "glass_mode"
    const val KEY_BG_COLOR = "widget_bg_color"
    const val KEY_BG_ALPHA = "widget_bg_alpha"
    const val KEY_ACCENT_COLOR = "widget_accent_color"

    const val MODE_AUTO = "auto"
    const val MODE_LIGHT = "cerah"
    const val MODE_DARK = "gelap"
    const val MODE_CUSTOM = "tersuai"

    const val MIN_ALPHA = 45
    const val MAX_ALPHA = 100
    const val DEFAULT_ALPHA = 88

    const val DEFAULT_DARK_BG_HEX = "#0B2A6B"   // Biru Malam
    const val DEFAULT_LIGHT_BG_HEX = "#F4F7FC"  // Cerah asal
    const val DEFAULT_ACCENT_HEX = "#FFC94D"    // Emas

    val DEFAULT_DARK_BG_INT: Int = AndroidColor.parseColor(DEFAULT_DARK_BG_HEX)
    val DEFAULT_LIGHT_BG_INT: Int = AndroidColor.parseColor(DEFAULT_LIGHT_BG_HEX)
    val DEFAULT_ACCENT_INT: Int = AndroidColor.parseColor(DEFAULT_ACCENT_HEX)

    val BG_PRESETS: List<ThemePreset> = listOf(
        ThemePreset("biru_malam", "Biru Malam", AndroidColor.parseColor("#0B2A6B"), "#0B2A6B"),
        ThemePreset("hitam", "Hitam", AndroidColor.parseColor("#0D1117"), "#0D1117"),
        ThemePreset("putih", "Putih", AndroidColor.parseColor("#FFFFFF"), "#FFFFFF"),
        ThemePreset("hijau_rimba", "Hijau Rimba", AndroidColor.parseColor("#0F4A32"), "#0F4A32"),
        ThemePreset("ungu", "Ungu", AndroidColor.parseColor("#3B1F6B"), "#3B1F6B")
    )

    val ACCENT_PRESETS: List<ThemePreset> = listOf(
        ThemePreset("emas", "Emas", AndroidColor.parseColor("#FFC94D"), "#FFC94D"),
        ThemePreset("biru", "Biru", AndroidColor.parseColor("#3B82F6"), "#3B82F6"),
        ThemePreset("hijau", "Hijau", AndroidColor.parseColor("#2ECC71"), "#2ECC71"),
        ThemePreset("merah_jambu", "Merah Jambu", AndroidColor.parseColor("#F472B6"), "#F472B6"),
        ThemePreset("putih", "Putih", AndroidColor.parseColor("#FFFFFF"), "#FFFFFF")
    )

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "cerah", "light" -> MODE_LIGHT
        "gelap", "dark" -> MODE_DARK
        "tersuai", "custom" -> MODE_CUSTOM
        else -> MODE_AUTO
    }

    fun normalizeHex(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("#").uppercase()
        val full = when (cleaned.length) {
            3 -> buildString {
                cleaned.forEach { ch -> append(ch); append(ch) }
            }
            6 -> cleaned
            else -> return null
        }
        return if (Regex("^[0-9A-F]{6}$").matches(full)) "#$full" else null
    }

    fun parseColorOrNull(raw: String?): Int? {
        val hex = normalizeHex(raw) ?: return null
        return try { AndroidColor.parseColor(hex) } catch (_: Exception) { null }
    }

    fun clampAlpha(alpha: Int): Int = alpha.coerceIn(MIN_ALPHA, MAX_ALPHA)

    fun readMode(context: Context): String =
        normalizeMode(prefs(context).getString(KEY_GLASS_MODE, MODE_AUTO))

    fun readBgColorHex(context: Context): String? =
        normalizeHex(prefs(context).getString(KEY_BG_COLOR, null))

    fun readBgAlpha(context: Context): Int =
        clampAlpha(prefs(context).getInt(KEY_BG_ALPHA, DEFAULT_ALPHA))

    fun readAccentHex(context: Context): String =
        normalizeHex(prefs(context).getString(KEY_ACCENT_COLOR, DEFAULT_ACCENT_HEX)) ?: DEFAULT_ACCENT_HEX

    fun writeMode(context: Context, rawMode: String?, clearCustomBg: Boolean = true): String {
        val mode = normalizeMode(rawMode)
        val ed = prefs(context).edit().putString(KEY_GLASS_MODE, mode)
        if (clearCustomBg && mode != MODE_CUSTOM) {
            ed.remove(KEY_BG_COLOR)
        }
        ed.commit()
        return mode
    }

    fun writeBgColor(context: Context, hex: String, isSystemDark: Boolean): Boolean {
        val normalized = normalizeHex(hex) ?: return false
        val currentMode = readMode(context)
        val baseForCurrentMode = when (currentMode) {
            MODE_LIGHT -> DEFAULT_LIGHT_BG_HEX
            MODE_DARK -> DEFAULT_DARK_BG_HEX
            MODE_AUTO -> if (isSystemDark) DEFAULT_DARK_BG_HEX else DEFAULT_LIGHT_BG_HEX
            else -> ""
        }
        val nextMode = if (normalized.equals(baseForCurrentMode, ignoreCase = true) && currentMode != MODE_CUSTOM) {
            currentMode
        } else {
            MODE_CUSTOM
        }
        prefs(context).edit()
            .putString(KEY_GLASS_MODE, nextMode)
            .putString(KEY_BG_COLOR, normalized)
            .commit()
        return true
    }

    fun writeBgAlpha(context: Context, alphaPercent: Int): Int {
        val clamped = clampAlpha(alphaPercent)
        prefs(context).edit().putInt(KEY_BG_ALPHA, clamped).commit()
        return clamped
    }

    fun writeAccentColor(context: Context, hex: String): Boolean {
        val normalized = normalizeHex(hex) ?: return false
        prefs(context).edit().putString(KEY_ACCENT_COLOR, normalized).commit()
        return true
    }

    fun resetAll(context: Context) {
        prefs(context).edit()
            .putString(KEY_GLASS_MODE, MODE_AUTO)
            .remove(KEY_BG_COLOR)
            .putInt(KEY_BG_ALPHA, DEFAULT_ALPHA)
            .putString(KEY_ACCENT_COLOR, DEFAULT_ACCENT_HEX)
            .commit()
    }

    fun isSystemDark(context: Context): Boolean {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return night == Configuration.UI_MODE_NIGHT_YES
    }
}

/**
 * Single source of truth for the main KALENDAR MALAYSIA app theme & UI style
 * mirrored from PWA localStorage (S.theme + S.style) into SharedPreferences.
 * Controls native screens (WidgetSettingsActivity, AzanOnboardingActivity) and MainActivity bars.
 */
object AppThemeStore {
    const val KEY_APP_THEME_MODE = "app_theme_mode"
    const val KEY_APP_UI_STYLE = "app_ui_style"

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"

    const val STYLE_IOS = "ios"
    const val STYLE_CLASSIC = "classic"

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(WidgetAppearanceStore.PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeTheme(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "light", "cerah" -> THEME_LIGHT
        "dark", "gelap" -> THEME_DARK
        else -> THEME_SYSTEM
    }

    fun normalizeStyle(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "classic", "klasik" -> STYLE_CLASSIC
        else -> STYLE_IOS
    }

    fun readTheme(context: Context): String =
        normalizeTheme(prefs(context).getString(KEY_APP_THEME_MODE, THEME_SYSTEM))

    fun readStyle(context: Context): String =
        normalizeStyle(prefs(context).getString(KEY_APP_UI_STYLE, STYLE_IOS))

    fun write(context: Context, rawTheme: String?, rawStyle: String?): Pair<String, String> {
        val theme = normalizeTheme(rawTheme)
        val style = normalizeStyle(rawStyle)
        prefs(context).edit()
            .putString(KEY_APP_THEME_MODE, theme)
            .putString(KEY_APP_UI_STYLE, style)
            .commit()
        return theme to style
    }

    fun resolveIsDark(context: Context): Boolean = when (readTheme(context)) {
        THEME_DARK -> true
        THEME_LIGHT -> false
        else -> WidgetAppearanceStore.isSystemDark(context)
    }

    fun resolveBarColors(context: Context): Pair<Int, Int> {
        val dark = resolveIsDark(context)
        val style = readStyle(context)
        val hex = if (style == STYLE_CLASSIC) {
            if (dark) "#070D21" else "#EEF2FB"
        } else {
            if (dark) "#000000" else "#F2F2F7"
        }
        val color = AndroidColor.parseColor(hex)
        return color to color
    }
}

/**
 * Semantic design tokens for native settings UI, synced with the main KALENDAR MALAYSIA
 * app theme (light/dark/system + iOS Kaca Moden / Classic) and the active widget accent.
 */
data class NativeSettingsTheme(
    val themeMode: String,
    val style: String,
    val isDark: Boolean,
    val background: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val border: Int,
    val accentRaw: Int,
    val accent: Int,
    val accentFill: Int,
    val accentOnFill: Int,
    val selectedBackground: Int,
    val selectedBorder: Int,
    val sliderTrack: Int,
    val snackbarBg: Int,
    val snackbarText: Int,
    val snackbarBorder: Int,
    val statusBar: Int,
    val navBar: Int,
    val bannerBg: Int,
    val badgeBg: Int,
    val badgeText: Int,
    val warnBg: Int,
    val warnText: Int,
    val errBg: Int,
    val errText: Int,
    val successText: Int,
    val successBg: Int,
    val cardRadiusDp: Float,
    val controlRadiusDp: Float
)

object ThemeSettingsResolver {
    fun resolve(context: Context): NativeSettingsTheme {
        val themeMode = AppThemeStore.readTheme(context)
        val style = AppThemeStore.readStyle(context)
        val isDark = AppThemeStore.resolveIsDark(context)
        val isIos = style == AppThemeStore.STYLE_IOS

        val background = AndroidColor.parseColor(
            when {
                isIos && isDark -> "#000000"
                isIos && !isDark -> "#F2F2F7"
                !isIos && isDark -> "#070D21"
                else -> "#EEF2FB"
            }
        )
        val surface = AndroidColor.parseColor(
            when {
                isIos && isDark -> "#1C1C1E"
                isIos && !isDark -> "#FFFFFF"
                !isIos && isDark -> "#101A38"
                else -> "#FFFFFF"
            }
        )
        val surfaceVariant = AndroidColor.parseColor(
            when {
                isIos && isDark -> "#2C2C2E"
                isIos && !isDark -> "#E8E8EE"
                !isIos && isDark -> "#18254A"
                else -> "#E5ECF8"
            }
        )
        val textPrimary = AndroidColor.parseColor(
            when {
                isIos && isDark -> "#FFFFFF"
                isIos && !isDark -> "#000000"
                !isIos && isDark -> "#EEF2FF"
                else -> "#101A33"
            }
        )
        val textSecondary = AndroidColor.parseColor(
            when {
                isIos && isDark -> "#AEAEB2"
                isIos && !isDark -> "#5A5A60"
                !isIos && isDark -> "#9FB0DF"
                else -> "#536186"
            }
        )
        val border = AndroidColor.parseColor(
            when {
                isIos && isDark -> "#38383A"
                isIos && !isDark -> "#D8D8DF"
                !isIos && isDark -> "#26376B"
                else -> "#D5E0F2"
            }
        )

        val accentRaw = WidgetAppearanceStore.parseColorOrNull(
            WidgetAppearanceStore.readAccentHex(context)
        ) ?: WidgetAppearanceStore.DEFAULT_ACCENT_INT

        val isWhiteAccent = accentRaw == AndroidColor.WHITE
        val accent = resolveReadableAccent(accentRaw, surface, isDark, isIos, isWhiteAccent)
        val accentFill = resolveAccentFill(accentRaw, isDark, isIos, isWhiteAccent)
        val accentOnFill = if (WidgetThemeResolver.relativeLuminance(accentFill) < 0.42) {
            AndroidColor.WHITE
        } else {
            AndroidColor.parseColor("#101A33")
        }

        val selectedBackground = if (isDark) {
            WidgetThemeResolver.withAlpha(accent, 44)
        } else {
            WidgetThemeResolver.withAlpha(accent, 28)
        }
        val selectedBorder = accent
        val sliderTrack = border

        val snackbarBg = if (isDark) surfaceVariant else surface
        val snackbarText = textPrimary
        val snackbarBorder = accent

        val bannerBg = if (isDark) {
            WidgetThemeResolver.withAlpha(accent, 34)
        } else {
            WidgetThemeResolver.withAlpha(accent, 22)
        }
        val badgeBg = selectedBackground
        val badgeText = accent

        val warnBg = AndroidColor.parseColor(if (isDark) "#2B210B" else "#FEF3C7")
        val warnText = AndroidColor.parseColor(if (isDark) "#FBBF24" else "#92400E")
        val errBg = AndroidColor.parseColor(if (isDark) "#33141B" else "#FEE2E2")
        val errText = AndroidColor.parseColor(if (isDark) "#FCA5A5" else "#B91C1C")
        val successText = AndroidColor.parseColor(if (isDark) "#34D399" else "#15803D")
        val successBg = AndroidColor.parseColor(if (isDark) "#113022" else "#DCFCE7")

        return NativeSettingsTheme(
            themeMode = themeMode,
            style = style,
            isDark = isDark,
            background = background,
            surface = surface,
            surfaceVariant = surfaceVariant,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            border = border,
            accentRaw = accentRaw,
            accent = accent,
            accentFill = accentFill,
            accentOnFill = accentOnFill,
            selectedBackground = selectedBackground,
            selectedBorder = selectedBorder,
            sliderTrack = sliderTrack,
            snackbarBg = snackbarBg,
            snackbarText = snackbarText,
            snackbarBorder = snackbarBorder,
            statusBar = background,
            navBar = background,
            bannerBg = bannerBg,
            badgeBg = badgeBg,
            badgeText = badgeText,
            warnBg = warnBg,
            warnText = warnText,
            errBg = errBg,
            errText = errText,
            successText = successText,
            successBg = successBg,
            cardRadiusDp = if (isIos) 20f else 16f,
            controlRadiusDp = if (isIos) 12f else 10f
        )
    }

    private fun resolveReadableAccent(
        raw: Int,
        surface: Int,
        isDark: Boolean,
        isIos: Boolean,
        isWhiteAccent: Boolean
    ): Int {
        if (!isDark && isWhiteAccent) {
            return AndroidColor.parseColor(if (isIos) "#334155" else "#1E293B")
        }
        val target = if (isDark) AndroidColor.WHITE else AndroidColor.parseColor("#101A33")
        val minContrast = if (isDark) 4.2 else 4.0
        var ratio = contrast(raw, surface)
        if (ratio >= minContrast) return raw
        var factor = 0.15f
        var best = raw
        while (factor <= 0.90f) {
            val candidate = blendColors(raw, target, factor)
            val c = contrast(candidate, surface)
            if (c >= minContrast) return candidate
            if (c > ratio) {
                ratio = c
                best = candidate
            }
            factor += 0.12f
        }
        return best
    }

    private fun resolveAccentFill(
        raw: Int,
        isDark: Boolean,
        isIos: Boolean,
        isWhiteAccent: Boolean
    ): Int {
        if (!isDark && isWhiteAccent) {
            return AndroidColor.parseColor(if (isIos) "#1E293B" else "#101A33")
        }
        return raw
    }

    private fun contrast(c1: Int, c2: Int): Double {
        val l1 = WidgetThemeResolver.relativeLuminance(c1)
        val l2 = WidgetThemeResolver.relativeLuminance(c2)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun blendColors(a: Int, b: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (AndroidColor.red(a) * inv + AndroidColor.red(b) * ratio).toInt().coerceIn(0, 255)
        val g = (AndroidColor.green(a) * inv + AndroidColor.green(b) * ratio).toInt().coerceIn(0, 255)
        val bl = (AndroidColor.blue(a) * inv + AndroidColor.blue(b) * ratio).toInt().coerceIn(0, 255)
        return AndroidColor.rgb(r, g, bl)
    }
}

/**
 * Resolves colors, borders, glass sheen, and contrast-safe text/accent colors
 * from WidgetAppearanceStore using WCAG relative luminance.
 */
object WidgetThemeResolver {
    fun resolve(
        context: Context,
        modeOverride: String? = null,
        bgHexOverride: String? = null,
        alphaOverride: Int? = null,
        accentHexOverride: String? = null
    ): ResolvedWidgetTheme {
        val sysDark = WidgetAppearanceStore.isSystemDark(context)
        val mode = WidgetAppearanceStore.normalizeMode(modeOverride ?: WidgetAppearanceStore.readMode(context))
        val customBgHex = if (bgHexOverride != null) WidgetAppearanceStore.normalizeHex(bgHexOverride)
            else WidgetAppearanceStore.readBgColorHex(context)
        val alphaPercent = WidgetAppearanceStore.clampAlpha(alphaOverride ?: WidgetAppearanceStore.readBgAlpha(context))
        val accentRawInt = WidgetAppearanceStore.parseColorOrNull(
            accentHexOverride ?: WidgetAppearanceStore.readAccentHex(context)
        ) ?: WidgetAppearanceStore.DEFAULT_ACCENT_INT

        val bgBaseInt = when (mode) {
            WidgetAppearanceStore.MODE_LIGHT -> WidgetAppearanceStore.DEFAULT_LIGHT_BG_INT
            WidgetAppearanceStore.MODE_DARK -> WidgetAppearanceStore.DEFAULT_DARK_BG_INT
            WidgetAppearanceStore.MODE_CUSTOM ->
                WidgetAppearanceStore.parseColorOrNull(customBgHex)
                    ?: if (sysDark) WidgetAppearanceStore.DEFAULT_DARK_BG_INT
                    else WidgetAppearanceStore.DEFAULT_LIGHT_BG_INT
            else -> // auto
                if (sysDark) WidgetAppearanceStore.DEFAULT_DARK_BG_INT
                else WidgetAppearanceStore.DEFAULT_LIGHT_BG_INT
        }

        val lum = relativeLuminance(bgBaseInt)
        val isDarkBg = lum < 0.45

        val bgAlphaByte = ((alphaPercent / 100f) * 255f).toInt().coerceIn(0, 255)
        val bgWithAlpha = withAlpha(bgBaseInt, bgAlphaByte)

        val primaryText = if (isDarkBg) AndroidColor.WHITE else AndroidColor.parseColor("#081736")
        val mutedText = if (isDarkBg) AndroidColor.parseColor("#DCE8FF") else AndroidColor.parseColor("#2A426B")
        val borderColor = if (isDarkBg) withAlpha(AndroidColor.WHITE, 66) else withAlpha(AndroidColor.parseColor("#0B1F4A"), 46)
        val sheenTop = if (isDarkBg) withAlpha(AndroidColor.WHITE, 46) else withAlpha(AndroidColor.WHITE, 125)

        val accentText = ensureReadableAccent(accentRawInt, bgBaseInt, isDarkBg)
        val pillBg = if (isDarkBg) {
            withAlpha(accentRawInt, 54)
        } else {
            withAlpha(accentRawInt, 48)
        }
        val todayBg = accentRawInt
        val todayText = if (relativeLuminance(todayBg) < 0.45) {
            AndroidColor.WHITE
        } else {
            AndroidColor.parseColor("#081736")
        }

        return ResolvedWidgetTheme(
            mode = mode,
            isDarkBackground = isDarkBg,
            bgBaseColorInt = bgBaseInt,
            bgAlphaPercent = alphaPercent,
            bgWithAlphaInt = bgWithAlpha,
            borderColorInt = borderColor,
            sheenTopColorInt = sheenTop,
            primaryTextInt = primaryText,
            mutedTextInt = mutedText,
            accentRawInt = accentRawInt,
            accentTextInt = accentText,
            pillBgInt = pillBg,
            todayBgInt = todayBg,
            todayTextInt = todayText
        )
    }

    /**
     * Planner-specific resolved theme:
     * - Follows user's light/dark preference (AppThemeStore when GlassMode is Auto, or explicit GlassMode)
     * - Enforces high-opacity (~90%) backdrop & subtle border for crisp legibility over bright/busy wallpapers
     */
    fun resolveForPlanner(context: Context): ResolvedWidgetTheme {
        val mode = WidgetAppearanceStore.readMode(context)
        val appIsDark = AppThemeStore.resolveIsDark(context)
        val customBgHex = WidgetAppearanceStore.readBgColorHex(context)
        val customBgInt = WidgetAppearanceStore.parseColorOrNull(customBgHex)

        val bgBaseInt = when (mode) {
            WidgetAppearanceStore.MODE_LIGHT -> AndroidColor.parseColor("#F7F9FC")
            WidgetAppearanceStore.MODE_DARK -> AndroidColor.parseColor("#0D1528")
            WidgetAppearanceStore.MODE_CUSTOM ->
                customBgInt ?: AndroidColor.parseColor(if (appIsDark) "#0D1528" else "#F7F9FC")
            else -> AndroidColor.parseColor(if (appIsDark) "#0D1528" else "#F7F9FC")
        }

        val isDarkBg = relativeLuminance(bgBaseInt) < 0.45
        val storedAlpha = WidgetAppearanceStore.readBgAlpha(context)
        val alphaPercent = if (isDarkBg) storedAlpha.coerceIn(88, 94) else storedAlpha.coerceIn(90, 96)
        val bgAlphaByte = ((alphaPercent / 100f) * 255f).toInt().coerceIn(0, 255)
        val bgWithAlpha = withAlpha(bgBaseInt, bgAlphaByte)

        val primaryText = if (isDarkBg) AndroidColor.WHITE else AndroidColor.parseColor("#0F172A")
        val mutedText = if (isDarkBg) AndroidColor.parseColor("#CBD5E1") else AndroidColor.parseColor("#475569")
        val borderColor = if (isDarkBg) withAlpha(AndroidColor.WHITE, 56) else withAlpha(AndroidColor.parseColor("#0F172A"), 42)
        val sheenTop = if (isDarkBg) withAlpha(AndroidColor.WHITE, 20) else withAlpha(AndroidColor.WHITE, 75)
        val accentRawInt = AndroidColor.parseColor(if (isDarkBg) "#34D399" else "#059669")

        return ResolvedWidgetTheme(
            mode = mode,
            isDarkBackground = isDarkBg,
            bgBaseColorInt = bgBaseInt,
            bgAlphaPercent = alphaPercent,
            bgWithAlphaInt = bgWithAlpha,
            borderColorInt = borderColor,
            sheenTopColorInt = sheenTop,
            primaryTextInt = primaryText,
            mutedTextInt = mutedText,
            accentRawInt = accentRawInt,
            accentTextInt = accentRawInt,
            pillBgInt = withAlpha(accentRawInt, 42),
            todayBgInt = accentRawInt,
            todayTextInt = AndroidColor.WHITE
        )
    }

    fun relativeLuminance(colorInt: Int): Double {
        fun linear(channel: Int): Double {
            val s = channel / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = linear(AndroidColor.red(colorInt))
        val g = linear(AndroidColor.green(colorInt))
        val b = linear(AndroidColor.blue(colorInt))
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val hi = max(l1, l2)
        val lo = min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    /** Adjust accent lightness slightly only when contrast against bg is too low for text legibility. */
    private fun ensureReadableAccent(accent: Int, bg: Int, isDarkBg: Boolean): Int {
        if (contrastRatio(accent, bg) >= 2.8) return accent
        val target = if (isDarkBg) AndroidColor.WHITE else AndroidColor.parseColor("#0B1F4A")
        var factor = 0.2f
        var candidate = accent
        while (factor <= 0.85f) {
            candidate = blend(accent, target, factor)
            if (contrastRatio(candidate, bg) >= 3.2) return candidate
            factor += 0.15f
        }
        return if (isDarkBg) AndroidColor.WHITE else AndroidColor.parseColor("#0B1F4A")
    }

    private fun blend(a: Int, b: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (AndroidColor.red(a) * inv + AndroidColor.red(b) * ratio).toInt().coerceIn(0, 255)
        val g = (AndroidColor.green(a) * inv + AndroidColor.green(b) * ratio).toInt().coerceIn(0, 255)
        val bl = (AndroidColor.blue(a) * inv + AndroidColor.blue(b) * ratio).toInt().coerceIn(0, 255)
        return AndroidColor.rgb(r, g, bl)
    }

    fun withAlpha(colorInt: Int, alphaByte: Int): Int = AndroidColor.argb(
        alphaByte.coerceIn(0, 255),
        AndroidColor.red(colorInt),
        AndroidColor.green(colorInt),
        AndroidColor.blue(colorInt)
    )
}

/**
 * Generates dynamic rounded-rectangle glass backgrounds (fill + alpha + hairline border + subtle sheen)
 * so both Glance widgets and the in-app preview match exactly without static XML drawables.
 */
object WidgetThemeDrawables {
    /** Rounded-rectangle GradientDrawable for Android Views (e.g., live preview). */
    fun cardDrawable(theme: ResolvedWidgetTheme, radiusPx: Float, strokePx: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(theme.bgWithAlphaInt)
            setStroke(strokePx.toInt().coerceAtLeast(1), theme.borderColorInt)
        }

    /** Crisp ARGB_8888 Bitmap matching the widget's exact aspect ratio (prevents corner distortion). */
    fun renderCardBitmap(
        theme: ResolvedWidgetTheme,
        widthDp: Float,
        heightDp: Float,
        radiusDp: Float
    ): Bitmap {
        val scale = 2f
        val safeW = max(80f, widthDp)
        val safeH = max(80f, heightDp)
        // Cap max bitmap dimension to keep RemoteViews parcel size small & safe on all launchers
        val rawW = safeW * scale
        val rawH = safeH * scale
        val capFactor = min(1f, 520f / max(rawW, rawH))
        val w = (rawW * capFactor).toInt().coerceAtLeast(64)
        val h = (rawH * capFactor).toInt().coerceAtLeast(64)
        val radius = (radiusDp * scale * capFactor).coerceAtMost(min(w, h) * 0.35f)
        val stroke = (1.2f * scale * capFactor).coerceAtLeast(1.2f)
        val halfStroke = stroke / 2f

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(halfStroke, halfStroke, w - halfStroke, h - halfStroke)

        // 1. Base translucent fill (alpha applies ONLY to background, never text/accent)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = theme.bgWithAlphaInt
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        // 2. Subtle top-to-middle Liquid Glass sheen
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.55f,
                intArrayOf(theme.sheenTopColorInt, AndroidColor.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, sheenPaint)

        // 3. Hairline glass border
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = theme.borderColorInt
        }
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        return bmp
    }

    /** Dynamic rounded pill bitmap (used for active prayer slot and today highlight). */
    fun renderPillBitmap(fillColorInt: Int, borderColorInt: Int, radiusPx: Float = 22f): Bitmap {
        val w = 120
        val h = 72
        val stroke = 2f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColorInt
        }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
        if (abs(AndroidColor.alpha(borderColorInt)) > 0) {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                color = borderColorInt
            }
            canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint)
        }
        return bmp
    }

    /** Crisp Planner card bitmap with high-opacity surface, subtle sheen, and hairline border. */
    fun renderPlannerCardBitmap(
        theme: ResolvedWidgetTheme,
        widthDp: Float,
        heightDp: Float,
        radiusDp: Float
    ): Bitmap = renderCardBitmap(theme, widthDp, heightDp, radiusDp)

    /** Crisp anti-aliased checkbox circle (green fill + white check when done, clear ring when pending). */
    fun renderTickCircleBitmap(done: Boolean, isDarkBg: Boolean): Bitmap {
        val size = 48
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f
        if (done) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = AndroidColor.parseColor(if (isDarkBg) "#10B981" else "#059669")
            }
            canvas.drawCircle(cx, cy, size * 0.43f, fill)
            val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5.2f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = AndroidColor.WHITE
            }
            canvas.drawLine(size * 0.28f, size * 0.52f, size * 0.43f, size * 0.67f, tick)
            canvas.drawLine(size * 0.43f, size * 0.67f, size * 0.72f, size * 0.34f, tick)
        } else {
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4.2f
                color = if (isDarkBg) {
                    WidgetThemeResolver.withAlpha(AndroidColor.WHITE, 210)
                } else {
                    AndroidColor.parseColor("#475569")
                }
            }
            canvas.drawCircle(cx, cy, size * 0.39f, ring)
        }
        return bmp
    }

    /** Crisp anti-aliased solid circular dot for category or high-priority markers. */
    fun renderDotBitmap(colorInt: Int): Bitmap {
        val size = 24
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colorInt
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.42f, paint)
        return bmp
    }

    /** Crisp horizontal rounded green progress bar bitmap scaled accurately to [fraction]. */
    fun renderProgressBarBitmap(fraction: Float, isDarkBg: Boolean): Bitmap {
        val w = 360
        val h = 14
        val r = h / 2f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (isDarkBg) {
                WidgetThemeResolver.withAlpha(AndroidColor.WHITE, 42)
            } else {
                WidgetThemeResolver.withAlpha(AndroidColor.parseColor("#0F172A"), 30)
            }
        }
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, trackPaint)
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped > 0f) {
            val fillW = max(h.toFloat(), w * clamped)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = AndroidColor.parseColor(if (isDarkBg) "#10B981" else "#059669")
            }
            canvas.drawRoundRect(RectF(0f, 0f, fillW, h.toFloat()), r, r, fillPaint)
        }
        return bmp
    }
}
