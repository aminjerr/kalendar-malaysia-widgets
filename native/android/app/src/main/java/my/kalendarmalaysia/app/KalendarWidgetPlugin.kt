package my.kalendarmalaysia.app

import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import my.kalendarmalaysia.app.widget.WidgetRefreshManager
import my.kalendarmalaysia.app.widget.WidgetRepository

/** Bridge: web snapshot -> DataStore -> Glance widgets. */
@CapacitorPlugin(name = "KalendarWidget")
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
                call.resolve(JSObject().put("ok", true))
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

    companion object {
        // org.json null sentinel, kept explicit to avoid an extra import cycle.
        private val JSONObject_NIL: Any = org.json.JSONObject.NULL
    }
}
