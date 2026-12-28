package com.muse.agent.data.remote

import com.muse.agent.data.models.ApprovalItem
import com.muse.agent.data.models.AttachmentPayload
import com.muse.agent.data.models.BackendHealth
import com.muse.agent.data.models.DeviceInfo
import com.muse.agent.data.models.MemoryItem
import com.muse.agent.data.models.TaskItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ChatApiResult(
    val conversationId: String,
    val messageId: String,
    val reply: String,
    val model: String,
    val toolSummary: String
)

data class RedeemApiResult(
    val deviceId: String,
    val deviceToken: String,
    val wsUrl: String
)

class MuseApiClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null

    private fun Request.Builder.withAuth(token: String): Request.Builder {
        if (token.isNotBlank()) header("Authorization", "Bearer $token")
        return this
    }

    suspend fun health(baseUrl: String): BackendHealth = withContext(Dispatchers.IO) {
        if (!DirectGeminiClient.isValidHttpUrl(baseUrl)) {
            return@withContext BackendHealth(reachable = false)
        }
        try {
            val req = Request.Builder().url("${baseUrl.trimEnd('/')}/api/health").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext BackendHealth(reachable = false)
                val obj = JSONObject(resp.body?.string() ?: "{}")
                BackendHealth(
                    reachable = true,
                    geminiConfigured = obj.optBoolean("gemini_configured", false),
                    geminiModel = obj.optString("gemini_model", "gemini-helium"),
                    connectedDevices = obj.optInt("connected_devices", 0),
                    webSearchProvider = obj.optString("web_search_provider", "duckduckgo")
                )
            }
        } catch (_: Exception) {
            BackendHealth(reachable = false)
        }
    }

    suspend fun sendChat(
        baseUrl: String,
        token: String,
        message: String,
        conversationId: String?,
        language: String,
        attachments: List<AttachmentPayload> = emptyList()
    ): Result<ChatApiResult> = withContext(Dispatchers.IO) {
        runCatching {
            val attArr = JSONArray()
            attachments.forEach {
                attArr.put(
                    JSONObject()
                        .put("filename", it.filename)
                        .put("mime_type", it.mimeType)
                        .put("data_base64", it.dataBase64)
                )
            }
            val bodyJson = JSONObject()
                .put("message", message)
                .put("language", language)
                .put("use_web_search", true)
                .put("attachments", attArr)
            if (!conversationId.isNullOrBlank()) bodyJson.put("conversation_id", conversationId)

            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/chat")
                .withAuth(token)
                .post(bodyJson.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $raw")
                val obj = JSONObject(raw)
                val events = obj.optJSONArray("tool_events") ?: JSONArray()
                val summary = buildString {
                    for (i in 0 until events.length()) {
                        val ev = events.getJSONObject(i)
                        if (isNotEmpty()) append(" • ")
                        append("${ev.optString("tool")} (${ev.optString("status")})")
                    }
                }
                ChatApiResult(
                    conversationId = obj.optString("conversation_id"),
                    messageId = obj.optString("message_id"),
                    reply = obj.optString("reply"),
                    model = obj.optString("model"),
                    toolSummary = summary
                )
            }
        }
    }

    suspend fun fetchMemories(baseUrl: String, token: String): Result<List<MemoryItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/memories")
                    .withAuth(token)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string() ?: "[]"
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val arr = JSONArray(raw)
                    List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        MemoryItem(
                            id = o.optString("id"),
                            category = o.optString("category"),
                            key = o.optString("key"),
                            value = o.optString("value"),
                            source = o.optString("source", "user")
                        )
                    }
                }
            }
        }

    suspend fun addMemory(
        baseUrl: String,
        token: String,
        category: String,
        key: String,
        value: String
    ): Result<MemoryItem> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("category", category)
                .put("key", key)
                .put("value", value)
                .put("source", "user")
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/memories")
                .withAuth(token)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                if (!resp.isSuccessful) {
                    val detail = runCatching { JSONObject(raw).optString("detail") }.getOrDefault(raw)
                    error(detail.ifBlank { "HTTP ${resp.code}" })
                }
                val o = JSONObject(raw)
                MemoryItem(
                    id = o.optString("id"),
                    category = o.optString("category"),
                    key = o.optString("key"),
                    value = o.optString("value"),
                    source = o.optString("source", "user")
                )
            }
        }
    }

    suspend fun deleteMemory(baseUrl: String, token: String, id: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/memories/$id")
                    .withAuth(token)
                    .delete()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                }
            }
        }

    suspend fun redeemPairingCode(
        baseUrl: String,
        code: String,
        deviceName: String
    ): Result<RedeemApiResult> = withContext(Dispatchers.IO) {
        runCatching {
            val caps = JSONArray(
                listOf("voice", "launch_app", "open_settings", "device_status", "notifications", "accessibility")
            )
            val payload = JSONObject()
                .put("code", code.trim().uppercase())
                .put("device_name", deviceName)
                .put("device_type", "android")
                .put("capabilities", caps)
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/pairing/redeem")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                if (!resp.isSuccessful) error("Pairing failed: $raw")
                val o = JSONObject(raw)
                RedeemApiResult(
                    deviceId = o.optString("device_id"),
                    deviceToken = o.optString("device_token"),
                    wsUrl = o.optString("ws_url")
                )
            }
        }
    }

    suspend fun fetchDevices(baseUrl: String, token: String): Result<List<DeviceInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/devices")
                    .withAuth(token)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string() ?: "[]"
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val arr = JSONArray(raw)
                    List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        DeviceInfo(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            deviceType = o.optString("device_type"),
                            online = o.optBoolean("online", false),
                            isRevoked = o.optBoolean("is_revoked", false)
                        )
                    }
                }
            }
        }

    suspend fun revokeDevice(baseUrl: String, token: String, deviceId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/devices/$deviceId")
                    .withAuth(token)
                    .delete()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                }
            }
        }

    suspend fun fetchTasks(baseUrl: String, token: String): Result<List<TaskItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/tasks?limit=40")
                    .withAuth(token)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string() ?: "[]"
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val arr = JSONArray(raw)
                    List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        TaskItem(
                            id = o.optString("id"),
                            targetDevice = o.optString("target_device"),
                            action = o.optString("action"),
                            status = o.optString("status"),
                            errorMessage = o.optString("error_message").ifBlank { null }
                        )
                    }
                }
            }
        }

    suspend fun fetchApprovals(baseUrl: String, token: String): Result<List<ApprovalItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/approvals")
                    .withAuth(token)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string() ?: "[]"
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val arr = JSONArray(raw)
                    List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        ApprovalItem(
                            id = o.optString("id"),
                            targetDevice = o.optString("target_device"),
                            action = o.optString("action"),
                            reason = o.optString("reason"),
                            riskLevel = o.optString("risk_level", "high")
                        )
                    }
                }
            }
        }

    suspend fun decideApproval(
        baseUrl: String,
        token: String,
        approvalId: String,
        approved: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("approved", approved).toString().toRequestBody(jsonMedia)
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/approvals/$approvalId/decide")
                .withAuth(token)
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
            }
        }
    }

    suspend fun dispatchAction(
        baseUrl: String,
        token: String,
        targetDevice: String,
        action: String,
        params: JSONObject
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("target_device", targetDevice)
                .put("action", action)
                .put("params", params)
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/devices/action")
                .withAuth(token)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $raw")
                JSONObject(raw)
            }
        }
    }

    fun connectWebSocket(
        baseUrl: String,
        token: String,
        deviceName: String,
        onActionRequest: (requestId: String, action: String, params: JSONObject) -> JSONObject,
        onStatusChanged: (connected: Boolean) -> Unit,
        onEvent: (eventType: String, data: JSONObject) -> Unit
    ) {
        disconnectWebSocket()
        if (token.isBlank() || !DirectGeminiClient.isValidHttpUrl(baseUrl)) {
            onStatusChanged(false)
            return
        }
        val wsUrl = baseUrl.trimEnd('/')
            .replace("https://", "wss://")
            .replace("http://", "ws://") + "/ws"

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val auth = JSONObject()
                        .put("type", "auth")
                        .put("token", token)
                        .put("device_type", "android")
                        .put("device_name", deviceName)
                        .put(
                            "capabilities",
                            JSONArray(listOf("voice", "launch_app", "open_settings", "device_status", "notifications", "accessibility"))
                        )
                    webSocket.send(auth.toString())
                    onStatusChanged(true)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val msg = JSONObject(text)
                        when (msg.optString("type")) {
                            "execute_action" -> {
                                val reqId = msg.optString("request_id")
                                val action = msg.optString("action")
                                val params = msg.optJSONObject("params") ?: JSONObject()
                                val result = onActionRequest(reqId, action, params)
                                val resp = JSONObject()
                                    .put("type", "action_result")
                                    .put("request_id", reqId)
                                    .put("result", result)
                                webSocket.send(resp.toString())
                            }
                            "event" -> {
                                onEvent(
                                    msg.optString("event"),
                                    msg.optJSONObject("data") ?: JSONObject()
                                )
                            }
                        }
                    } catch (_: Exception) {
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onStatusChanged(false)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onStatusChanged(false)
                }
            }
        )
    }

    fun disconnectWebSocket() {
        webSocket?.close(1000, "User disconnect")
        webSocket = null
    }
}
