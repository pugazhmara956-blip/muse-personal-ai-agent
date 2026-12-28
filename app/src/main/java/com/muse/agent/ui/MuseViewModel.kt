package com.muse.agent.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muse.agent.MuseApplication
import com.muse.agent.automation.DeviceStatusProvider
import com.muse.agent.automation.MuseAccessibilityService
import com.muse.agent.automation.MuseNotificationListenerService
import com.muse.agent.automation.PhoneActionExecutor
import com.muse.agent.automation.QuickCommandRouter
import com.muse.agent.data.models.ApprovalItem
import com.muse.agent.data.models.AttachmentPayload
import com.muse.agent.data.models.BackendHealth
import com.muse.agent.data.models.ChatMessage
import com.muse.agent.data.models.DeviceInfo
import com.muse.agent.data.models.MemoryItem
import com.muse.agent.data.models.MuseSettings
import com.muse.agent.data.models.OrbState
import com.muse.agent.data.models.TaskItem
import com.muse.agent.data.models.VoiceLanguage
import com.muse.agent.data.remote.DirectGeminiClient
import com.muse.agent.pairing.PairingCodeParser
import com.muse.agent.voice.MuseVoiceEngine
import com.muse.agent.voice.MuseVoiceForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

data class MuseUiState(
    val settings: MuseSettings = MuseSettings(),
    val orbState: OrbState = OrbState.IDLE,
    val partialTranscript: String = "",
    val health: BackendHealth = BackendHealth(),
    val wsConnected: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val memories: List<MemoryItem> = emptyList(),
    val devices: List<DeviceInfo> = emptyList(),
    val tasks: List<TaskItem> = emptyList(),
    val approvals: List<ApprovalItem> = emptyList(),
    val phoneStatusText: String = "",
    val accessibilityEnabled: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val statusBanner: String? = null,
    val pendingAttachment: AttachmentPayload? = null,
    val isSending: Boolean = false
)

class MuseViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MuseApplication
    private val store = app.localStore
    private val api = app.apiClient
    private val phoneExecutor = PhoneActionExecutor(application)
    private val statusProvider = DeviceStatusProvider(application)

    private val _state = MutableStateFlow(
        MuseUiState(
            settings = store.loadSettings(),
            messages = store.loadMessages(),
            memories = store.loadLocalMemories()
        )
    )
    val state: StateFlow<MuseUiState> = _state.asStateFlow()

    private var voiceEngine: MuseVoiceEngine? = null

    init {
        initVoice()
        refreshAll()
        connectRealtime()
    }

    private fun initVoice() {
        val s = _state.value.settings
        voiceEngine = MuseVoiceEngine(
            context = getApplication(),
            onListeningChanged = { listening ->
                _state.update {
                    it.copy(
                        orbState = when {
                            it.settings.micMuted -> OrbState.MUTED
                            listening -> OrbState.LISTENING
                            it.isSending -> OrbState.THINKING
                            else -> OrbState.IDLE
                        }
                    )
                }
            },
            onSpeakingChanged = { speaking ->
                _state.update {
                    it.copy(
                        orbState = when {
                            speaking -> OrbState.SPEAKING
                            it.settings.micMuted -> OrbState.MUTED
                            else -> OrbState.IDLE
                        }
                    )
                }
                if (!speaking && _state.value.settings.continuousVoice && !_state.value.settings.micMuted) {
                    voiceEngine?.startListening()
                }
            },
            onPartialText = { partial ->
                _state.update { it.copy(partialTranscript = partial) }
            },
            onFinalText = { text ->
                _state.update { it.copy(partialTranscript = "") }
                val cleaned = stripWakePhrase(text)
                if (cleaned.isNotBlank()) sendMessage(cleaned)
            },
            onError = { msg ->
                _state.update { it.copy(statusBanner = msg) }
            }
        )
        voiceEngine?.configure(s.language.bcp47, s.speechRate, s.micMuted)
    }

    private fun stripWakePhrase(raw: String): String {
        return raw.replace(Regex("(?i)^\\s*(hey|hi|ok)\\s+muse[,\\s]*"), "").trim()
    }

    fun onOrbTap() {
        val st = _state.value
        when (st.orbState) {
            OrbState.SPEAKING -> voiceEngine?.stopSpeaking()
            OrbState.LISTENING -> voiceEngine?.stopListening()
            OrbState.MUTED -> setBanner("Unmute microphone in Settings or Privacy toggle first.")
            else -> voiceEngine?.startListening()
        }
    }

    fun setBanner(msg: String?) {
        _state.update { it.copy(statusBanner = msg) }
    }

    fun refreshAll() {
        val st = statusProvider.getStatusJson()
        _state.update {
            it.copy(
                phoneStatusText = "${st.optString("model")} • ${st.optInt("battery_percent")}% • ${st.optString("network")}",
                accessibilityEnabled = MuseAccessibilityService.instance != null,
                notificationsEnabled = MuseNotificationListenerService.isConnected
            )
        }
        val cfg = _state.value.settings
        if (!DirectGeminiClient.isValidHttpUrl(cfg.backendUrl)) {
            _state.update { it.copy(health = BackendHealth(reachable = false)) }
            return
        }
        viewModelScope.launch {
            val h = api.health(cfg.backendUrl)
            _state.update { it.copy(health = h) }
            if (h.reachable) {
                api.fetchMemories(cfg.backendUrl, cfg.deviceToken).onSuccess { list ->
                    store.replaceMemories(list)
                    _state.update { it.copy(memories = list) }
                }
                api.fetchDevices(cfg.backendUrl, cfg.deviceToken).onSuccess { list ->
                    _state.update { it.copy(devices = list) }
                }
                api.fetchTasks(cfg.backendUrl, cfg.deviceToken).onSuccess { list ->
                    _state.update { it.copy(tasks = list) }
                }
                api.fetchApprovals(cfg.backendUrl, cfg.deviceToken).onSuccess { list ->
                    _state.update { it.copy(approvals = list) }
                }
            }
        }
    }

    fun connectRealtime() {
        val cfg = _state.value.settings
        if (!DirectGeminiClient.isValidHttpUrl(cfg.backendUrl) || cfg.deviceToken.isBlank()) {
            api.disconnectWebSocket()
            _state.update { it.copy(wsConnected = false) }
            return
        }
        api.connectWebSocket(
            baseUrl = cfg.backendUrl,
            token = cfg.deviceToken,
            deviceName = cfg.deviceName,
            onActionRequest = { _, action, params -> phoneExecutor.execute(action, params) },
            onStatusChanged = { connected -> _state.update { it.copy(wsConnected = connected) } },
            onEvent = { eventType, _ ->
                if (eventType in listOf("device_presence", "memory_updated", "approval_requested", "task_updated")) {
                    refreshAll()
                }
            }
        )
    }

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val cfg = _state.value.settings
        val convId = store.getLastConversationId() ?: "conv_${UUID.randomUUID().toString().take(12)}"
        val userMsg = ChatMessage(
            id = "u_${UUID.randomUUID().toString().take(10)}",
            conversationId = convId,
            role = "user",
            content = trimmed,
            language = cfg.language.code
        )
        store.saveMessage(userMsg)
        val attachment = _state.value.pendingAttachment
        _state.update {
            it.copy(
                messages = it.messages + userMsg,
                isSending = true,
                orbState = OrbState.THINKING,
                pendingAttachment = null
            )
        }

        viewModelScope.launch {
            val useDirectGemini = cfg.geminiApiKey.isNotBlank() &&
                (!_state.value.health.reachable || !DirectGeminiClient.isValidHttpUrl(cfg.backendUrl))

            if (useDirectGemini) {
                // Handle common phone app/search commands instantly via Android Intents (zero API quota!)
                val localAction = QuickCommandRouter.tryHandleLocally(getApplication(), trimmed)
                if (localAction.handled) {
                    val botMsg = ChatMessage(
                        id = "q_${UUID.randomUUID().toString().take(10)}",
                        conversationId = convId,
                        role = "assistant",
                        content = localAction.reply,
                        language = cfg.language.code,
                        toolSummary = "Android Quick Action"
                    )
                    store.saveMessage(botMsg)
                    _state.update {
                        it.copy(
                            messages = it.messages + botMsg,
                            isSending = false,
                            orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                        )
                    }
                    if (cfg.autoSpeakReplies) voiceEngine?.speak(localAction.reply.substringBefore("\n"))
                    return@launch
                }

                val directRes = DirectGeminiClient.chat(
                    apiKey = cfg.geminiApiKey,
                    model = cfg.geminiModel,
                    message = trimmed,
                    languageCode = cfg.language.code,
                    memories = _state.value.memories,
                    previousInteractionId = store.getDirectInteractionId(),
                    attachments = listOfNotNull(attachment),
                    enableGoogleSearch = cfg.enableDirectSearch
                )
                directRes.onSuccess { res ->
                    if (!res.interactionId.isNullOrBlank()) {
                        store.setDirectInteractionId(res.interactionId)
                    }
                    val botMsg = ChatMessage(
                        id = "d_${UUID.randomUUID().toString().take(10)}",
                        conversationId = convId,
                        role = "assistant",
                        content = res.reply,
                        language = cfg.language.code,
                        toolSummary = if (res.usedSearch) "Direct Gemini (${res.usedModel}) • Search" else "Direct Gemini (${res.usedModel})"
                    )
                    store.saveMessage(botMsg)
                    _state.update {
                        it.copy(
                            messages = it.messages + botMsg,
                            isSending = false,
                            orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                        )
                    }
                    if (cfg.autoSpeakReplies) voiceEngine?.speak(res.reply)
                }.onFailure { err ->
                    val safeMsg = DirectGeminiClient.redactKey(err.message ?: "Unknown error", cfg.geminiApiKey)
                    val botMsg = ChatMessage(
                        id = "e_${UUID.randomUUID().toString().take(10)}",
                        conversationId = convId,
                        role = "assistant",
                        content = safeMsg
                    )
                    store.saveMessage(botMsg)
                    _state.update {
                        it.copy(
                            messages = it.messages + botMsg,
                            isSending = false,
                            orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                        )
                    }
                }
                return@launch
            }

            if (DirectGeminiClient.isLikelyApiKey(cfg.backendUrl)) {
                val hintMsg = ChatMessage(
                    id = "e_${UUID.randomUUID().toString().take(10)}",
                    conversationId = convId,
                    role = "assistant",
                    content = "It looks like you pasted a Gemini API key into Settings > Backend URL!\n\n" +
                        "Fix it in 2 quick steps:\n" +
                        "1. Open Settings.\n" +
                        "2. Paste your API key into \"Gemini API Key (Direct Phone Mode)\" — NOT Backend URL — and tap Save.\n" +
                        "3. Leave Backend URL for your laptop server (e.g. http://192.168.1.50:8000)."
                )
                store.saveMessage(hintMsg)
                _state.update {
                    it.copy(
                        messages = it.messages + hintMsg,
                        isSending = false,
                        orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                    )
                }
                return@launch
            }

            if (!DirectGeminiClient.isValidHttpUrl(cfg.backendUrl)) {
                val hintMsg = ChatMessage(
                    id = "e_${UUID.randomUUID().toString().take(10)}",
                    conversationId = convId,
                    role = "assistant",
                    content = "MUSE is not configured yet.\n\n" +
                        "Open Settings and either:\n" +
                        "• Paste your Gemini API key into \"Gemini API Key (Direct Phone Mode)\" to chat right away with no laptop needed, OR\n" +
                        "• Enter your backend URL starting with http:// or https:// (e.g. http://192.168.1.50:8000)."
                )
                store.saveMessage(hintMsg)
                _state.update {
                    it.copy(
                        messages = it.messages + hintMsg,
                        isSending = false,
                        orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                    )
                }
                return@launch
            }

            val result = api.sendChat(
                baseUrl = cfg.backendUrl,
                token = cfg.deviceToken,
                message = trimmed,
                conversationId = store.getLastConversationId(),
                language = cfg.language.code,
                attachments = listOfNotNull(attachment)
            )
            result.onSuccess { res ->
                store.setLastConversationId(res.conversationId)
                val botMsg = ChatMessage(
                    id = res.messageId.ifBlank { "a_${UUID.randomUUID().toString().take(10)}" },
                    conversationId = res.conversationId,
                    role = "assistant",
                    content = res.reply,
                    language = cfg.language.code,
                    toolSummary = res.toolSummary
                )
                store.saveMessage(botMsg)
                _state.update {
                    it.copy(
                        messages = it.messages + botMsg,
                        isSending = false,
                        orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                    )
                }
                if (cfg.autoSpeakReplies) voiceEngine?.speak(res.reply)
                refreshAll()
            }.onFailure { err ->
                val errMsg = ChatMessage(
                    id = "e_${UUID.randomUUID().toString().take(10)}",
                    conversationId = convId,
                    role = "assistant",
                    content = "Could not reach MUSE backend at ${cfg.backendUrl}.\nReason: ${err.message}\n\nTip: You can also paste your Gemini API key in Settings > Direct Phone Mode to chat without a laptop."
                )
                store.saveMessage(errMsg)
                _state.update {
                    it.copy(
                        messages = it.messages + errMsg,
                        isSending = false,
                        orbState = if (it.settings.micMuted) OrbState.MUTED else OrbState.IDLE
                    )
                }
            }
        }
    }

    fun attachFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val cr = getApplication<Application>().contentResolver
                val mime = cr.getType(uri) ?: "application/octet-stream"
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
                if (bytes.size > 4 * 1024 * 1024) {
                    setBanner("File too large (max 4 MB for direct upload).")
                    return@launch
                }
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val name = uri.lastPathSegment?.substringAfterLast("/") ?: "attachment"
                _state.update {
                    it.copy(
                        pendingAttachment = AttachmentPayload(name, mime, b64),
                        statusBanner = "Attached: $name"
                    )
                }
            } catch (e: Exception) {
                setBanner("Failed to read file: ${e.message}")
            }
        }
    }

    fun clearChat() {
        store.clearMessages()
        _state.update { it.copy(messages = emptyList()) }
    }

    fun addMemory(category: String, key: String, value: String) {
        val cfg = _state.value.settings
        if (!_state.value.health.reachable) {
            val localItem = MemoryItem(
                id = "local_${UUID.randomUUID().toString().take(10)}",
                category = category,
                key = key,
                value = value,
                source = "user"
            )
            store.upsertLocalMemory(localItem)
            _state.update { it.copy(memories = store.loadLocalMemories()) }
            setBanner("Memory saved locally on phone.")
            return
        }
        viewModelScope.launch {
            api.addMemory(cfg.backendUrl, cfg.deviceToken, category, key, value)
                .onSuccess {
                    setBanner("Memory saved.")
                    refreshAll()
                }
                .onFailure { setBanner(it.message ?: "Failed to save memory.") }
        }
    }

    fun deleteMemory(id: String) {
        val cfg = _state.value.settings
        if (!_state.value.health.reachable || id.startsWith("local_")) {
            store.deleteLocalMemory(id)
            _state.update { it.copy(memories = store.loadLocalMemories()) }
            return
        }
        viewModelScope.launch {
            api.deleteMemory(cfg.backendUrl, cfg.deviceToken, id)
                .onSuccess { refreshAll() }
                .onFailure { setBanner(it.message ?: "Delete failed.") }
        }
    }

    fun pairWithCode(rawInput: String) {
        val parsed = PairingCodeParser.parse(rawInput, _state.value.settings.backendUrl)
        if (parsed == null) {
            setBanner("Invalid pairing code or QR JSON. Expected ABCD-1234 or QR payload.")
            return
        }
        viewModelScope.launch {
            api.redeemPairingCode(parsed.serverUrl, parsed.code, _state.value.settings.deviceName)
                .onSuccess { res ->
                    val updated = _state.value.settings.copy(
                        backendUrl = parsed.serverUrl,
                        deviceToken = res.deviceToken
                    )
                    updateSettings(updated)
                    setBanner("Paired successfully with ${parsed.serverUrl}!")
                    connectRealtime()
                    refreshAll()
                }
                .onFailure { setBanner(it.message ?: "Pairing failed.") }
        }
    }

    fun revokeDevice(deviceId: String) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            api.revokeDevice(cfg.backendUrl, cfg.deviceToken, deviceId)
                .onSuccess { refreshAll() }
                .onFailure { setBanner(it.message ?: "Failed to disconnect device.") }
        }
    }

    fun triggerRemoteAction(targetDevice: String, action: String, params: JSONObject = JSONObject()) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            api.dispatchAction(cfg.backendUrl, cfg.deviceToken, targetDevice, action, params)
                .onSuccess {
                    setBanner("Dispatched $targetDevice.$action")
                    refreshAll()
                }
                .onFailure { setBanner(it.message ?: "Action failed.") }
        }
    }

    fun decideApproval(id: String, approved: Boolean) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            api.decideApproval(cfg.backendUrl, cfg.deviceToken, id, approved)
                .onSuccess {
                    setBanner(if (approved) "Approved & executing..." else "Rejected.")
                    refreshAll()
                }
                .onFailure { setBanner(it.message ?: "Approval update failed.") }
        }
    }

    fun updateSettings(newSettings: MuseSettings) {
        store.saveSettings(newSettings)
        _state.update {
            it.copy(
                settings = newSettings,
                orbState = if (newSettings.micMuted) OrbState.MUTED else OrbState.IDLE
            )
        }
        voiceEngine?.configure(newSettings.language.bcp47, newSettings.speechRate, newSettings.micMuted)
        val ctx = getApplication<Application>()
        val svcIntent = Intent(ctx, MuseVoiceForegroundService::class.java)
        if (newSettings.wakePhraseEnabled && !newSettings.micMuted) {
            ContextCompat.startForegroundService(ctx, svcIntent)
        } else {
            ctx.stopService(svcIntent)
        }
    }

    fun setLanguage(lang: VoiceLanguage) {
        updateSettings(_state.value.settings.copy(language = lang))
    }

    override fun onCleared() {
        voiceEngine?.destroy()
        api.disconnectWebSocket()
        super.onCleared()
    }
}
