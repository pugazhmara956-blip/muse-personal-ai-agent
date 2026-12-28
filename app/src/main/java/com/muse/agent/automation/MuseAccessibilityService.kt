package com.muse.agent.automation

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * Optional, explicit-opt-in Accessibility Service for MUSE.
 * Only executes actions when the user enables it in Android Settings and explicitly asks MUSE.
 * Never extracts password fields.
 */
class MuseAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MuseAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive by design — we only inspect screen on explicit command
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    fun readScreenElements(maxItems: Int = 40): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject()
            .put("ok", false)
            .put("error", "No active screen window available.")
        val items = JSONArray()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || items.length() >= maxItems) return
            if (!node.isPassword) {
                val text = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() || node.isClickable || node.isEditable) {
                    items.put(
                        JSONObject()
                            .put("text", text.take(100))
                            .put("clickable", node.isClickable)
                            .put("editable", node.isEditable)
                            .put("class", node.className?.toString()?.substringAfterLast(".") ?: "")
                    )
                }
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)
        return JSONObject()
            .put("ok", true)
            .put("package", root.packageName?.toString() ?: "")
            .put("elements", items)
    }

    fun clickByText(label: String): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("ok", false).put("error", "No active window.")
        val nodes = root.findAccessibilityNodeInfosByText(label)
        val target = nodes.firstOrNull { !it.isPassword && (it.isClickable || it.parent?.isClickable == true) }
            ?: return JSONObject().put("ok", false).put("error", "No clickable item found for '$label'.")
        val acted = if (target.isClickable) {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            target.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        return JSONObject().put("ok", acted).put("clicked", label)
    }

    fun typeText(text: String): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("ok", false).put("error", "No active window.")
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return JSONObject().put("ok", false).put("error", "No focused text input field.")
        if (focused.isPassword) {
            return JSONObject().put("ok", false).put("error", "MUSE never enters text into password fields.")
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return JSONObject().put("ok", ok)
    }

    fun scroll(direction: String): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("ok", false).put("error", "No active window.")
        val action = if (direction.equals("up", true) || direction.equals("backward", true)) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }

        fun findScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isScrollable) return node
            for (i in 0 until node.childCount) {
                val found = findScrollable(node.getChild(i))
                if (found != null) return found
            }
            return null
        }

        val target = findScrollable(root)
            ?: return JSONObject().put("ok", false).put("error", "No scrollable view found.")
        return JSONObject().put("ok", target.performAction(action)).put("direction", direction)
    }

    fun performGlobal(actionName: String): JSONObject {
        val id = when (actionName.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return JSONObject().put("ok", false).put("error", "Unsupported global action: $actionName")
        }
        return JSONObject().put("ok", performGlobalAction(id)).put("action", actionName)
    }
}
