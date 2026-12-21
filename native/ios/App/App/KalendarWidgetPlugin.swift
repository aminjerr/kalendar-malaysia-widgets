import Capacitor
import Foundation
import WidgetKit

/// Bridge: web snapshot -> App Group shared container -> WidgetKit.
/// Add this file to the App target only (not the widget extension).
@objc(KalendarWidgetPlugin)
public class KalendarWidgetPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "KalendarWidgetPlugin"
    public let jsName = "KalendarWidget"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "syncData", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getData", returnType: CAPPluginReturnPromise),
    ]

    private let appGroup = "group.my.kalendarmalaysia.app"
    private let key = "widget_json"

    @objc func syncData(_ call: CAPPluginCall) {
        guard let json = call.getString("json"), !json.isEmpty else {
            call.reject("json is required")
            return
        }
        guard let defaults = UserDefaults(suiteName: appGroup) else {
            call.reject("App Group \(appGroup) is not configured")
            return
        }
        defaults.set(json, forKey: key)
        WidgetCenter.shared.reloadAllTimelines()
        call.resolve(["ok": true])
    }

    @objc func getData(_ call: CAPPluginCall) {
        if let json = UserDefaults(suiteName: appGroup)?.string(forKey: key) {
            call.resolve(["json": json])
        } else {
            call.resolve(["json": NSNull()])
        }
    }
}
