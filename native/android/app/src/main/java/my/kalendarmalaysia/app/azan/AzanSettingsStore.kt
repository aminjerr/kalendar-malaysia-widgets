package my.kalendarmalaysia.app.azan

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import my.kalendarmalaysia.app.widget.WidgetAppearanceStore

/**
 * Persistent preferences & permission helpers for Notifikasi Azan.
 * Reuses the existing SharedPreferences file ("kalendar_widget_prefs") so
 * all companion APK settings survive app close, reboot, and APK updates.
 */
object AzanSettingsStore {
    const val PREFS_NAME = WidgetAppearanceStore.PREFS_NAME

    // Onboarding & update banner state
    const val KEY_ONBOARDING_DONE = "azan_onboarding_done"
    const val KEY_SETUP_SKIPPED = "azan_setup_skipped"
    const val KEY_BANNER_DISMISSED = "azan_banner_dismissed"
    const val KEY_INSTALL_PATH_DECIDED = "azan_install_path_decided"
    const val KEY_IS_UPDATE_USER = "azan_is_update_user"

    // Main azan preferences
    const val KEY_ENABLED = "azan_enabled"
    const val KEY_PRAYER_PREFIX = "azan_prayer_" // fajr, dhuhr, asr, maghrib, isha
    const val KEY_SOUND_MODE = "azan_sound_mode"
    const val KEY_DISPLAY_MODE = "azan_display_mode"
    const val KEY_VIBRATE = "azan_vibrate"

    // Sound mode values
    const val SOUND_FULL = "azan_penuh"
    const val SOUND_SHORT = "azan_pendek"
    const val SOUND_NOTIF = "notifikasi"
    const val SOUND_SILENT_VIBRATE = "senyap_getaran"

    // Display mode values
    const val DISPLAY_FULLSCREEN = "skrin_penuh"
    const val DISPLAY_NOTIFICATION = "notifikasi_biasa"

    // Scheduled next alarm metadata (actual alarm set in AlarmManager)
    const val KEY_NEXT_KEY = "azan_next_key"
    const val KEY_NEXT_NAME = "azan_next_name"
    const val KEY_NEXT_TIME = "azan_next_time"
    const val KEY_NEXT_DATE = "azan_next_date"
    const val KEY_NEXT_EXACT = "azan_next_exact"
    const val KEY_LAST_SYNC_ERROR = "azan_last_sync_error"

    val PRAYER_SLOTS: List<Pair<String, String>> = listOf(
        "fajr" to "Subuh",
        "dhuhr" to "Zohor",
        "asr" to "Asar",
        "maghrib" to "Maghrib",
        "isha" to "Isyak"
    )

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Distinguishes a fresh install from an existing user updating the APK.
     * Existing users see a small banner instead of the full onboarding flow.
     */
    fun isExistingInstallUpdate(context: Context): Boolean {
        val p = prefs(context)
        if (p.contains(KEY_IS_UPDATE_USER)) return p.getBoolean(KEY_IS_UPDATE_USER, false)
        if (p.getBoolean(KEY_ONBOARDING_DONE, false)) return true

        val hasLegacyPrefs = p.contains(WidgetAppearanceStore.KEY_GLASS_MODE) ||
            p.contains("widget_state_code") ||
            p.contains("widget_zone_code")

        val updatedPackage = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.lastUpdateTime > info.firstInstallTime + 60_000L
        } catch (_: Exception) {
            false
        }

        val isUpdate = hasLegacyPrefs || updatedPackage
        p.edit().putBoolean(KEY_IS_UPDATE_USER, isUpdate).commit()
        return isUpdate
    }

    fun shouldLaunchOnboarding(context: Context): Boolean {
        val p = prefs(context)
        if (p.getBoolean(KEY_ONBOARDING_DONE, false)) return false
        if (p.getBoolean(KEY_SETUP_SKIPPED, false)) return false
        if (isExistingInstallUpdate(context)) return false
        return true
    }

    fun shouldShowUpdateBanner(context: Context): Boolean {
        val p = prefs(context)
        if (!isExistingInstallUpdate(context)) return false
        if (p.getBoolean(KEY_ONBOARDING_DONE, false)) return false
        if (p.getBoolean(KEY_BANNER_DISMISSED, false)) return false
        if (isEnabled(context)) return false
        return true
    }

    fun markBannerDismissed(context: Context) {
        prefs(context).edit().putBoolean(KEY_BANNER_DISMISSED, true).commit()
    }

    fun markWidgetOnlyChosen(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putBoolean(KEY_INSTALL_PATH_DECIDED, true)
            .putBoolean(KEY_ENABLED, false)
            .commit()
    }

    fun markOnboardingSkipped(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_SETUP_SKIPPED, true)
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .commit()
    }

    fun applyDefaultAzanEnabled(context: Context) {
        val ed = prefs(context).edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putBoolean(KEY_INSTALL_PATH_DECIDED, true)
            .putBoolean(KEY_SETUP_SKIPPED, false)
            .putBoolean(KEY_BANNER_DISMISSED, true)
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_SOUND_MODE, SOUND_FULL)
            .putString(KEY_DISPLAY_MODE, DISPLAY_FULLSCREEN)
            .putBoolean(KEY_VIBRATE, true)
        PRAYER_SLOTS.forEach { (key, _) -> ed.putBoolean(KEY_PRAYER_PREFIX + key, true) }
        ed.commit()
    }

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).commit()
    }

    fun isPrayerEnabled(context: Context, key: String): Boolean =
        prefs(context).getBoolean(KEY_PRAYER_PREFIX + key, true)

    fun setPrayerEnabled(context: Context, key: String, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PRAYER_PREFIX + key, enabled).commit()
    }

    fun getSoundMode(context: Context): String =
        prefs(context).getString(KEY_SOUND_MODE, SOUND_FULL) ?: SOUND_FULL

    fun setSoundMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_SOUND_MODE, mode).commit()
    }

    fun getDisplayMode(context: Context): String =
        prefs(context).getString(KEY_DISPLAY_MODE, DISPLAY_FULLSCREEN) ?: DISPLAY_FULLSCREEN

    fun setDisplayMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_DISPLAY_MODE, mode).commit()
    }

    fun isVibrateEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VIBRATE, true)

    fun setVibrateEnabled(context: Context, vibrate: Boolean) {
        prefs(context).edit().putBoolean(KEY_VIBRATE, vibrate).commit()
    }

    fun saveNextScheduled(
        context: Context,
        key: String?,
        name: String?,
        time: String?,
        date: String?,
        isExact: Boolean
    ) {
        val ed = prefs(context).edit()
        if (key.isNullOrBlank()) {
            ed.remove(KEY_NEXT_KEY)
                .remove(KEY_NEXT_NAME)
                .remove(KEY_NEXT_TIME)
                .remove(KEY_NEXT_DATE)
                .putBoolean(KEY_NEXT_EXACT, false)
        } else {
            ed.putString(KEY_NEXT_KEY, key)
                .putString(KEY_NEXT_NAME, name ?: key)
                .putString(KEY_NEXT_TIME, time ?: "")
                .putString(KEY_NEXT_DATE, date ?: "")
                .putBoolean(KEY_NEXT_EXACT, isExact)
        }
        ed.commit()
    }

    fun getNextScheduledLabel(context: Context): String? {
        val p = prefs(context)
        val name = p.getString(KEY_NEXT_NAME, null) ?: return null
        val time = p.getString(KEY_NEXT_TIME, null) ?: return null
        if (name.isBlank() || time.isBlank()) return null
        val date = p.getString(KEY_NEXT_DATE, "") ?: ""
        val suffix = if (date.isNotBlank()) " ($date)" else ""
        return "Seterusnya: $name $time$suffix"
    }

    fun isNextAlarmExact(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NEXT_EXACT, true)

    fun setLastSyncError(context: Context, message: String?) {
        val ed = prefs(context).edit()
        if (message.isNullOrBlank()) ed.remove(KEY_LAST_SYNC_ERROR)
        else ed.putString(KEY_LAST_SYNC_ERROR, message)
        ed.commit()
    }

    fun getLastSyncError(context: Context): String? =
        prefs(context).getString(KEY_LAST_SYNC_ERROR, null)?.ifBlank { null }

    /* ---------------- Permission checks ---------------- */

    fun requiresNotificationRuntimePermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun requiresExactAlarmPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun requiresFullScreenIntentPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    fun hasNotificationPermission(context: Context): Boolean =
        if (requiresNotificationRuntimePermission()) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true

    fun hasExactAlarmPermission(context: Context): Boolean =
        if (requiresExactAlarmPermission()) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } else true

    fun hasFullScreenIntentPermission(context: Context): Boolean =
        if (requiresFullScreenIntentPermission()) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.canUseFullScreenIntent()
        } else true

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun missingPermissionsSummary(context: Context): List<String> {
        val list = mutableListOf<String>()
        if (!hasNotificationPermission(context)) list.add("Notifikasi belum dibenarkan")
        if (!hasExactAlarmPermission(context)) list.add("Alarm tepat belum dibenarkan (azan mungkin lewat)")
        if (getDisplayMode(context) == DISPLAY_FULLSCREEN && !hasFullScreenIntentPermission(context)) {
            list.add("Popup skrin penuh belum dibenarkan (guna heads-up)")
        }
        return list
    }

    fun allRequiredPermissionsGranted(context: Context): Boolean =
        hasNotificationPermission(context) &&
            hasExactAlarmPermission(context) &&
            hasFullScreenIntentPermission(context)

    fun exactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }

    fun fullScreenIntentSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }

    fun batteryOptimizationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    /** Resolves an audio resource in res/raw/ dynamically so missing audio files never break compilation. */
    fun rawAudioResId(context: Context, rawName: String): Int =
        context.resources.getIdentifier(rawName, "raw", context.packageName)

    fun audioStatusSummary(context: Context): String {
        val hasDefault = rawAudioResId(context, "azan_default") != 0
        val hasSubuh = rawAudioResId(context, "azan_subuh") != 0
        val hasShort = rawAudioResId(context, "azan_pendek") != 0
        return when {
            hasDefault && hasSubuh && hasShort -> "Fail audio lengkap (azan_default, azan_subuh, azan_pendek)."
            hasDefault -> "azan_default tersedia. Tambah azan_subuh/azan_pendek dalam res/raw/ jika mahu."
            else -> "Fail audio azan belum ditambah dalam res/raw/. Menggunakan bunyi alarm sistem sebagai sandaran."
        }
    }
}
