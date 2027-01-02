package my.kalendarmalaysia.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.azan.AzanSettingsStore
import my.kalendarmalaysia.app.planner.PlannerNotificationScheduler
import my.kalendarmalaysia.app.planner.PlannerNotificationStore
import my.kalendarmalaysia.app.widget.AppThemeStore
import my.kalendarmalaysia.app.widget.GlassModeStore
import my.kalendarmalaysia.app.widget.PendingPlannerToggleStore
import my.kalendarmalaysia.app.widget.PlannerSnapshotStore
import my.kalendarmalaysia.app.widget.PlannerWidgetRenderer
import my.kalendarmalaysia.app.widget.PrayerNotificationScheduler
import my.kalendarmalaysia.app.widget.WidgetLocationStore
import my.kalendarmalaysia.app.widget.WidgetRefreshManager
import my.kalendarmalaysia.app.widget.WidgetRepository
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/** Bridge: web snapshot -> DataStore -> Glance widgets + native AlarmManager prayer reminders. */
@CapacitorPlugin(
    name = "KalendarWidget",
    permissions = [
        Permission(strings = [Manifest.permission.POST_NOTIFICATIONS], alias = "notifications")
    ]
)
class KalendarWidgetPlugin : Plugin() {

    override fun load() {
        super.load()
        instanceRef = WeakReference(this)
    }

    @PluginMethod
    fun syncPlannerSnapshot(call: PluginCall) {
        instanceRef = WeakReference(this)
        val json = call.getString("json")
        if (json.isNullOrBlank()) {
            call.reject("json is required"); return
        }
        val appCtx = context.applicationContext
        try {
            val written = PlannerSnapshotStore.writeIfNewer(appCtx, json)
            PlannerNotificationStore.saveDigestFromSnapshotJson(appCtx, json)
            if (written) {
                PlannerWidgetRenderer.updateAll(appCtx)
                syncScope.launch {
                    WidgetRepository.mergePlannerOnly(appCtx, json)
                    PlannerNotificationScheduler.rescheduleAll(appCtx)
                }
            } else {
                syncScope.launch {
                    PlannerNotificationScheduler.rescheduleAll(appCtx)
                }
            }
            call.resolve(
                JSObject()
                    .put("ok", true)
                    .put("written", written)
                    .put("snapshotVersion", PlannerSnapshotStore.readVersion(appCtx))
            )
        } catch (e: Exception) {
            call.reject("syncPlannerSnapshot failed: ${e.message}")
        }
    }

    @PluginMethod
    fun syncData(call: PluginCall) {
        instanceRef = WeakReference(this)
        val json = call.getString("json")
        if (json.isNullOrBlank()) {
            call.reject("json is required"); return
        }
        val plannerOnly = call.getBoolean("plannerOnly", false) ?: false
        val appCtx = context.applicationContext
        if (plannerOnly) {
            try {
                val written = PlannerSnapshotStore.writeIfNewer(appCtx, json)
                PlannerNotificationStore.saveDigestFromSnapshotJson(appCtx, json)
                if (written) {
                    PlannerWidgetRenderer.updateAll(appCtx)
                    syncScope.launch {
                        WidgetRepository.mergePlannerOnly(appCtx, json)
                        PlannerNotificationScheduler.rescheduleAll(appCtx)
                    }
                } else {
                    syncScope.launch {
                        PlannerNotificationScheduler.rescheduleAll(appCtx)
                    }
                }
                call.resolve(
                    JSObject()
                        .put("ok", true)
                        .put("written", written)
                        .put("snapshotVersion", PlannerSnapshotStore.readVersion(appCtx))
                )
            } catch (e: Exception) {
                call.reject("syncData(plannerOnly) failed: ${e.message}")
            }
            return
        }

        // Fast-path commit for Planner snapshot before scheduling full background refresh.
        val plannerWritten = PlannerSnapshotStore.writeIfNewer(appCtx, json)
        PlannerNotificationStore.saveDigestFromSnapshotJson(appCtx, json)
        if (plannerWritten) {
            PlannerWidgetRenderer.updateAll(appCtx)
        }

        syncScope.launch {
            try {
                val written = WidgetRepository.write(appCtx, json)
                if (written || !plannerWritten) {
                    WidgetRefreshManager.updateAll(appCtx)
                }
                WidgetRefreshManager.schedule(appCtx)
                WidgetRefreshManager.scheduleMidnightRefresh(appCtx)
                val scheduledCount = PrayerNotificationScheduler.reschedule(appCtx)
                PlannerNotificationScheduler.rescheduleAll(appCtx)
                call.resolve(
                    JSObject()
                        .put("ok", true)
                        .put("written", written)
                        .put("snapshotVersion", PlannerSnapshotStore.readVersion(appCtx))
                        .put("scheduledAlarms", scheduledCount)
                )
            } catch (e: Exception) {
                call.reject("syncData failed: ${e.message}")
            }
        }
    }

    @PluginMethod
    fun consumePlannerToggles(call: PluginCall) {
        instanceRef = WeakReference(this)
        val toggles = PendingPlannerToggleStore.consumeAll(context)
        call.resolve(JSObject().put("toggles", toggles))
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
    fun setAppTheme(call: PluginCall) {
        val rawTheme = call.getString("theme") ?: AppThemeStore.THEME_SYSTEM
        val rawStyle = call.getString("style") ?: AppThemeStore.STYLE_IOS
        val (theme, style) = AppThemeStore.write(context, rawTheme, rawStyle)
        val isDark = AppThemeStore.resolveIsDark(context)
        if (GlassModeStore.read(context) == GlassModeStore.MODE_AUTO) {
            CoroutineScope(Dispatchers.IO).launch {
                WidgetRefreshManager.updateAll(context)
            }
        }
        call.resolve(
            JSObject()
                .put("ok", true)
                .put("theme", theme)
                .put("style", style)
                .put("isDark", isDark)
        )
    }

    @PluginMethod
    fun getAppTheme(call: PluginCall) {
        call.resolve(
            JSObject()
                .put("theme", AppThemeStore.readTheme(context))
                .put("style", AppThemeStore.readStyle(context))
                .put("isDark", AppThemeStore.resolveIsDark(context))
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
            PlannerNotificationScheduler.ensureChannel(context)
            CoroutineScope(Dispatchers.IO).launch {
                PrayerNotificationScheduler.reschedule(context)
                PlannerNotificationScheduler.rescheduleAll(context)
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

    @PluginMethod
    fun openWidgetSettings(call: PluginCall) {
        val section = call.getString("section")?.trim()
        try {
            val intent = Intent(context, WidgetSettingsActivity::class.java).apply {
                if (!section.isNullOrBlank()) {
                    putExtra(WidgetSettingsActivity.EXTRA_SCROLL_TO, section)
                }
            }
            val act = activity
            if (act != null) {
                act.startActivity(intent)
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            call.resolve(JSObject().put("ok", true))
        } catch (e: Exception) {
            call.reject("openWidgetSettings failed: ${e.message}")
        }
    }

    @PluginMethod
    fun getNativeSettings(call: PluginCall) {
        val missing = AzanSettingsStore.missingPermissionsSummary(context)
        val missingArr = org.json.JSONArray()
        missing.forEach { missingArr.put(it) }
        call.resolve(
            JSObject()
                .put("hasExplicitLocation", WidgetLocationStore.hasExplicitLocation(context))
                .put("stateCode", WidgetLocationStore.readState(context))
                .put("zoneCode", WidgetLocationStore.readZone(context))
                .put("glassMode", GlassModeStore.read(context))
                .put("glassDark", GlassModeStore.resolveIsDark(context))
                .put("appTheme", AppThemeStore.readTheme(context))
                .put("appStyle", AppThemeStore.readStyle(context))
                .put("appDark", AppThemeStore.resolveIsDark(context))
                .put("azanEnabled", AzanSettingsStore.isEnabled(context))
                .put("azanSoundMode", AzanSettingsStore.getSoundMode(context))
                .put("azanDisplayMode", AzanSettingsStore.getDisplayMode(context))
                .put("azanNextLabel", AzanSettingsStore.getNextScheduledLabel(context) ?: JSONObject_NIL)
                .put("missingPermissionsCount", missing.size)
                .put("missingPermissions", missingArr)
                .put("audioSummary", AzanSettingsStore.audioStatusSummary(context))
        )
    }

    @PluginMethod
    fun setLocation(call: PluginCall) {
        val stateCode = call.getString("stateCode")?.trim()
        val zoneCode = call.getString("zoneCode")?.trim()
        if (stateCode.isNullOrBlank() || zoneCode.isNullOrBlank()) {
            call.reject("stateCode and zoneCode are required")
            return
        }
        WidgetLocationStore.write(context, stateCode, zoneCode)
        WidgetRefreshManager.triggerImmediateRefresh(context)
        CoroutineScope(Dispatchers.IO).launch {
            WidgetRefreshManager.updateAll(context)
            PrayerNotificationScheduler.reschedule(context)
            PlannerNotificationScheduler.rescheduleAll(context)
        }
        call.resolve(
            JSObject()
                .put("ok", true)
                .put("stateCode", WidgetLocationStore.readState(context))
                .put("zoneCode", WidgetLocationStore.readZone(context))
        )
    }

    @PluginMethod
    fun markLocationPermissionAsked(call: PluginCall) {
        context.applicationContext
            .getSharedPreferences(GlassModeStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOC_PERM_ASKED, true)
            .commit()
        call.resolve(JSObject().put("ok", true))
    }

    @PluginMethod
    fun getLocationDiagnostics(call: PluginCall) {
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val servicesEnabled = lm != null && LocationManagerCompat.isLocationEnabled(lm)
        val askedBefore = context.applicationContext
            .getSharedPreferences(GlassModeStore.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_LOC_PERM_ASKED, false)
        val act = activity
        val shouldShowRationale = if (act != null) {
            ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.ACCESS_FINE_LOCATION) ||
                ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            false
        }
        val permanentlyDenied = !fineGranted && !coarseGranted && askedBefore && !shouldShowRationale
        call.resolve(
            JSObject()
                .put("fineGranted", fineGranted)
                .put("coarseGranted", coarseGranted)
                .put("anyGranted", fineGranted || coarseGranted)
                .put("locationServicesEnabled", servicesEnabled)
                .put("askedBefore", askedBefore)
                .put("shouldShowRationale", shouldShowRationale)
                .put("permanentlyDenied", permanentlyDenied)
        )
    }

    @SuppressLint("MissingPermission")
    @PluginMethod
    fun getNativeLocationFallback(call: PluginCall) {
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fineGranted && !coarseGranted) {
            call.reject("PERMISSION_DENIED")
            return
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm == null || !LocationManagerCompat.isLocationEnabled(lm)) {
            call.reject("LOCATION_SERVICES_DISABLED")
            return
        }

        val preferCoarse = call.getBoolean("preferCoarse", !fineGranted) ?: !fineGranted
        val timeoutMs = (call.getInt("timeoutMs", 8000) ?: 8000).toLong().coerceIn(2000L, 15000L)

        fun resolveWithLocation(loc: Location, source: String) {
            call.resolve(
                JSObject()
                    .put("latitude", loc.latitude)
                    .put("longitude", loc.longitude)
                    .put("accuracy", loc.accuracy.toDouble())
                    .put("source", source)
            )
        }

        fun pickNewestLastKnown(): Location? {
            val candidates = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                candidates.add(LocationManager.FUSED_PROVIDER)
            }
            if (fineGranted) candidates.add(LocationManager.GPS_PROVIDER)
            candidates.add(LocationManager.NETWORK_PROVIDER)
            candidates.add(LocationManager.PASSIVE_PROVIDER)
            var best: Location? = null
            for (provider in candidates.distinct()) {
                val loc = try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null } ?: continue
                if (loc.latitude == 0.0 && loc.longitude == 0.0) continue
                if (best == null || loc.elapsedRealtimeNanos > best.elapsedRealtimeNanos) {
                    best = loc
                }
            }
            return best
        }

        val providerOrder = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (preferCoarse || !fineGranted) {
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
                if (fineGranted && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            } else {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            }
        }

        val chosenProvider = providerOrder.firstOrNull()
        if (chosenProvider == null) {
            val cached = pickNewestLastKnown()
            if (cached != null) {
                resolveWithLocation(cached, "last_known")
            } else {
                call.reject("LOCATION_UNAVAILABLE")
            }
            return
        }

        val handler = Handler(Looper.getMainLooper())
        val settled = AtomicBoolean(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cancelSignal = CancellationSignal()
            val timeoutTask = Runnable {
                if (settled.compareAndSet(false, true)) {
                    cancelSignal.cancel()
                    val cached = pickNewestLastKnown()
                    if (cached != null) resolveWithLocation(cached, "last_known")
                    else call.reject("TIMEOUT")
                }
            }
            handler.postDelayed(timeoutTask, timeoutMs)
            try {
                lm.getCurrentLocation(chosenProvider, cancelSignal, context.mainExecutor) { loc ->
                    if (settled.compareAndSet(false, true)) {
                        handler.removeCallbacks(timeoutTask)
                        if (loc != null && !(loc.latitude == 0.0 && loc.longitude == 0.0)) {
                            resolveWithLocation(loc, "native_current")
                        } else {
                            val cached = pickNewestLastKnown()
                            if (cached != null) resolveWithLocation(cached, "last_known")
                            else call.reject("TIMEOUT")
                        }
                    }
                }
            } catch (e: Exception) {
                if (settled.compareAndSet(false, true)) {
                    handler.removeCallbacks(timeoutTask)
                    val cached = pickNewestLastKnown()
                    if (cached != null) resolveWithLocation(cached, "last_known")
                    else call.reject("LOCATION_UNAVAILABLE")
                }
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    if (settled.compareAndSet(false, true)) {
                        handler.removeCallbacksAndMessages(null)
                        try { lm.removeUpdates(this) } catch (_: Exception) {}
                        resolveWithLocation(loc, "native_single")
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            handler.postDelayed({
                if (settled.compareAndSet(false, true)) {
                    try { lm.removeUpdates(listener) } catch (_: Exception) {}
                    val cached = pickNewestLastKnown()
                    if (cached != null) resolveWithLocation(cached, "last_known")
                    else call.reject("TIMEOUT")
                }
            }, timeoutMs)
            handler.post {
                try {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(chosenProvider, listener, Looper.getMainLooper())
                } catch (_: Exception) {
                    if (settled.compareAndSet(false, true)) {
                        handler.removeCallbacksAndMessages(null)
                        val cached = pickNewestLastKnown()
                        if (cached != null) resolveWithLocation(cached, "last_known")
                        else call.reject("LOCATION_UNAVAILABLE")
                    }
                }
            }
        }
    }

    @PluginMethod
    fun openAppSettings(call: PluginCall) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            val act = activity
            if (act != null) {
                act.startActivity(intent)
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            call.resolve(JSObject().put("ok", true))
        } catch (e: Exception) {
            call.reject("openAppSettings failed: ${e.message}")
        }
    }

    @PluginMethod
    fun openLocationSettings(call: PluginCall) {
        try {
            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            val act = activity
            if (act != null) {
                act.startActivity(intent)
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            call.resolve(JSObject().put("ok", true))
        } catch (e: Exception) {
            call.reject("openLocationSettings failed: ${e.message}")
        }
    }

    companion object {
        private const val KEY_LOC_PERM_ASKED = "loc_permission_asked"
        private val JSONObject_NIL: Any = org.json.JSONObject.NULL
        private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

        @Volatile
        private var instanceRef: WeakReference<KalendarWidgetPlugin>? = null

        fun notifyPlannerWidgetChanged() {
            val plugin = instanceRef?.get() ?: return
            try {
                plugin.notifyListeners("plannerWidgetChanged", JSObject().put("ts", System.currentTimeMillis()))
            } catch (_: Exception) {
            }
        }
    }
}
