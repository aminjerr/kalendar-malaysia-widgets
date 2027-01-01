package my.kalendarmalaysia.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.getcapacitor.JSObject
import com.getcapacitor.PermissionState
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.widget.GlassModeStore
import my.kalendarmalaysia.app.widget.PrayerNotificationScheduler
import my.kalendarmalaysia.app.widget.WidgetRefreshManager
import my.kalendarmalaysia.app.widget.WidgetRepository

/** Bridge: web snapshot -> DataStore -> Glance widgets + native AlarmManager prayer reminders. */
@CapacitorPlugin(
    name = "KalendarWidget",
    permissions = [
        Permission(strings = [Manifest.permission.POST_NOTIFICATIONS], alias = "notifications")
    ]
)
class KalendarWidgetPlugin : Plugin() {

    @PluginMethod
    fun syncData(call: PluginCall) {
        val json = call.getString("json")
        if (json.isNullOrBlank()) {
            call.reject("json is required"); return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetRepository.write(context, json)
                WidgetRefreshManager.updateAll(context)
                WidgetRefreshManager.schedule(context)
                val scheduledCount = PrayerNotificationScheduler.reschedule(context)
                call.resolve(
                    JSObject()
                        .put("ok", true)
                        .put("scheduledAlarms", scheduledCount)
                )
            } catch (e: Exception) {
                call.reject("syncData failed: ${e.message}")
            }
        }
    }

    @PluginMethod
    fun getData(call: PluginCall) {
        CoroutineScope(Dispatchers.IO).launch {
            val json = WidgetRepository.readRaw(context)
            call.resolve(JSObject().put("json", json ?: JSONObject_NIL))
        }
    }

    @PluginMethod
    fun setGlassMode(call: PluginCall) {
        val raw = call.getString("mode") ?: GlassModeStore.MODE_AUTO
        val saved = GlassModeStore.write(context, raw)
        val isDark = GlassModeStore.resolveIsDark(context)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetRefreshManager.updateAll(context)
                call.resolve(
                    JSObject()
                        .put("ok", true)
                        .put("mode", saved)
                        .put("isDark", isDark)
                )
            } catch (e: Exception) {
                call.reject("setGlassMode failed: ${e.message}")
            }
        }
    }

    @PluginMethod
    fun getGlassMode(call: PluginCall) {
        val mode = GlassModeStore.read(context)
        val isDark = GlassModeStore.resolveIsDark(context)
        call.resolve(
            JSObject()
                .put("mode", mode)
                .put("isDark", isDark)
        )
    }

    @PluginMethod
    fun getNotificationStatus(call: PluginCall) {
        val granted = PrayerNotificationScheduler.hasNotificationPermission(context)
        val exact = PrayerNotificationScheduler.canScheduleExact(context)
        call.resolve(
            JSObject()
                .put("granted", granted)
                .put("exactAlarm", exact)
                .put("native", true)
        )
    }

    @PluginMethod
    fun requestNotificationPermission(call: PluginCall) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            PrayerNotificationScheduler.ensureChannel(context)
            call.resolve(JSObject().put("granted", true).put("exactAlarm", PrayerNotificationScheduler.canScheduleExact(context)))
            return
        }
        if (getPermissionState("notifications") == PermissionState.GRANTED) {
            PrayerNotificationScheduler.ensureChannel(context)
            call.resolve(JSObject().put("granted", true).put("exactAlarm", PrayerNotificationScheduler.canScheduleExact(context)))
            return
        }
        requestPermissionForAlias("notifications", call, "notificationsCallback")
    }

    @PermissionCallback
    private fun notificationsCallback(call: PluginCall) {
        val granted = getPermissionState("notifications") == PermissionState.GRANTED
        if (granted) {
            PrayerNotificationScheduler.ensureChannel(context)
            CoroutineScope(Dispatchers.IO).launch {
                PrayerNotificationScheduler.reschedule(context)
            }
        }
        call.resolve(
            JSObject()
                .put("granted", granted)
                .put("exactAlarm", PrayerNotificationScheduler.canScheduleExact(context))
        )
    }

    @PluginMethod
    fun getAppInfo(call: PluginCall) {
        try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode.toLong()
            }
            call.resolve(
                JSObject()
                    .put("appId", context.packageName)
                    .put("versionName", pInfo.versionName ?: "1.0.0")
                    .put("versionCode", versionCode)
                    .put("sdkInt", Build.VERSION.SDK_INT)
            )
        } catch (e: Exception) {
            call.reject("getAppInfo failed: ${e.message}")
        }
    }

    @PluginMethod
    fun openExternalUrl(call: PluginCall) {
        val rawUrl = call.getString("url")?.trim()
        if (rawUrl.isNullOrBlank()) {
            call.reject("url is required"); return
        }
        val uri = try { Uri.parse(rawUrl) } catch (_: Exception) {
            call.reject("invalid url"); return
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme !in setOf("https", "http", "mailto", "tel")) {
            call.reject("unsupported url scheme"); return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            call.resolve(JSObject().put("ok", true))
        } catch (e: Exception) {
            call.reject("could not open url: ${e.message}")
        }
    }

    companion object {
        private val JSONObject_NIL: Any = org.json.JSONObject.NULL
    }
}
