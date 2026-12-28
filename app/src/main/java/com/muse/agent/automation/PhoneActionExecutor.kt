package com.muse.agent.automation

import android.content.Context
import android.content.Intent
import android.provider.Settings
import org.json.JSONObject

class PhoneActionExecutor(private val context: Context) {
    private val statusProvider = DeviceStatusProvider(context)

    fun execute(action: String, params: JSONObject): JSONObject {
        return when (action) {
            "get_device_status" -> statusProvider.getStatusJson()
            "read_notifications" -> {
                if (!MuseNotificationListenerService.isConnected) {
                    JSONObject()
                        .put("ok", false)
                        .put("error", "Notification access not granted. Enable MUSE in Settings > Notification Access.")
                } else {
                    MuseNotificationListenerService.getRecentJson(params.optInt("limit", 15))
                }
            }
            "launch_app" -> launchApp(params.optString("package_name"), params.optString("app_name"))
            "open_settings" -> openSetting(params.optString("setting", "main"))
            "accessibility_read_screen" -> requireA11y()?.readScreenElements() ?: a11yDisabled()
            "accessibility_click" -> requireA11y()?.clickByText(params.optString("text")) ?: a11yDisabled()
            "accessibility_type" -> requireA11y()?.typeText(params.optString("text")) ?: a11yDisabled()
            "accessibility_scroll" -> requireA11y()?.scroll(params.optString("direction", "down")) ?: a11yDisabled()
            "accessibility_global_action" -> requireA11y()?.performGlobal(params.optString("global_action", "home")) ?: a11yDisabled()
            else -> JSONObject().put("ok", false).put("error", "Unsupported Android action: $action")
        }
    }

    private fun requireA11y(): MuseAccessibilityService? = MuseAccessibilityService.instance

    private fun a11yDisabled(): JSONObject = JSONObject()
        .put("ok", false)
        .put("error", "MUSE Accessibility Service is off. Enable it explicitly in Settings > Accessibility.")

    private fun launchApp(pkg: String, appName: String): JSONObject {
        val pm = context.packageManager
        val targetPkg = when {
            pkg.isNotBlank() -> pkg
            appName.equals("youtube", true) -> "com.google.android.youtube"
            appName.equals("chrome", true) -> "com.android.chrome"
            appName.equals("gmail", true) -> "com.google.android.gm"
            appName.equals("camera", true) -> "com.android.camera2"
            appName.equals("maps", true) -> "com.google.android.apps.maps"
            appName.equals("whatsapp", true) -> "com.whatsapp"
            appName.equals("amazon", true) -> "in.amazon.mShop.android.shopping"
            appName.equals("canva", true) -> "com.canva.editor"
            else -> ""
        }
        if (targetPkg.isBlank()) {
            return JSONObject().put("ok", false).put("error", "Provide package_name or known app_name.")
        }
        val intent = pm.getLaunchIntentForPackage(targetPkg)
            ?: return JSONObject().put("ok", false).put("error", "App not installed: $targetPkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return JSONObject().put("ok", true).put("launched", targetPkg)
    }

    private fun openSetting(setting: String): JSONObject {
        val action = when (setting.lowercase()) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "notifications" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        return JSONObject().put("ok", true).put("opened_setting", setting)
    }
}
