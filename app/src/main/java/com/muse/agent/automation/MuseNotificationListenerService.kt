package com.muse.agent.automation

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

data class CapturedNotification(
    val packageName: String,
    val title: String,
    val text: String,
    val timestamp: Long
)

class MuseNotificationListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        private val recent = CopyOnWriteArrayList<CapturedNotification>()

        fun getRecentJson(limit: Int = 15): JSONObject {
            val arr = JSONArray()
            recent.take(limit).forEach { n ->
                arr.put(
                    JSONObject()
                        .put("app", n.packageName)
                        .put("title", n.title)
                        .put("text", n.text)
                        .put("timestamp", n.timestamp)
                )
            }
            return JSONObject()
                .put("ok", true)
                .put("enabled", isConnected)
                .put("notifications", arr)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getString("android.title")?.take(80).orEmpty()
        val text = extras.getCharSequence("android.text")?.toString()?.take(200).orEmpty()
        // Never capture OTP-like verification messages automatically
        if (text.contains("OTP", ignoreCase = true) || text.contains("verification code", ignoreCase = true)) {
            return
        }
        if (title.isNotEmpty() || text.isNotEmpty()) {
            recent.add(0, CapturedNotification(sbn.packageName, title, text, sbn.postTime))
            while (recent.size > 30) recent.removeAt(recent.lastIndex)
        }
    }
}
