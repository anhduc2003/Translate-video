package com.translatevideo.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.translatevideo.app.data.di.AppContainer
import com.translatevideo.app.domain.model.AppSettings
import com.translatevideo.app.engine.tts.AndroidTtsEngine
import com.translatevideo.app.engine.tts.VoiceInfo
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _voices = MutableStateFlow<List<VoiceInfo>>(emptyList())
    val voices: StateFlow<List<VoiceInfo>> = _voices.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val messages = _messages.asSharedFlow()

    private val updateMutex = Mutex()

    init {
        loadVoices()
    }

    fun loadVoices() {
        viewModelScope.launch {
            _voices.value = AndroidTtsEngine.listVietnameseVoices(container.appContext)
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            updateMutex.withLock {
                val current = container.settingsRepository.current()
                container.settingsRepository.update(transform(current))
            }
        }
    }

    fun saveAiConfig(
        baseUrl: String,
        chatModel: String,
        whisperModel: String,
        ttsModel: String,
        ttsVoice: String,
        apiKeyInput: String,
    ) {
        viewModelScope.launch {
            var keyError = false
            updateMutex.withLock {
                val current = container.settingsRepository.current()
                container.settingsRepository.update(
                    current.copy(
                        aiBaseUrl = baseUrl.trim().ifBlank { "https://api.openai.com/v1" },
                        aiChatModel = chatModel.trim().ifBlank { "gpt-4o-mini" },
                        aiWhisperModel = whisperModel.trim().ifBlank { "whisper-1" },
                        aiTtsModel = ttsModel.trim().ifBlank { "gpt-4o-mini-tts" },
                        aiTtsVoice = ttsVoice.trim().ifBlank { "nova" },
                    ),
                )
                if (apiKeyInput.isNotBlank()) {
                    runCatching { container.settingsRepository.setApiKey(apiKeyInput) }
                        .onFailure { keyError = true }
                }
            }
            _messages.tryEmit(if (keyError) "Đã lưu cấu hình nhưng không thể lưu API key an toàn." else "Đã lưu cấu hình AI.")
        }
    }

    fun clearApiKey() {
        viewModelScope.launch {
            runCatching { container.settingsRepository.setApiKey("") }
            _messages.tryEmit("Đã xóa API key.")
        }
    }

    fun previewVoice() {
        viewModelScope.launch {
            val current = container.settingsRepository.current()
            runCatching {
                AndroidTtsEngine.preview(container.appContext, current.voiceName, current.speechRate, current.pitch)
            }.onFailure { _messages.tryEmit(it.message ?: "Không thể phát giọng thử.") }
        }
    }

    fun cleanupTempFiles() {
        viewModelScope.launch {
            runCatching { container.jobRepository.cleanupAllTempFiles() }
            _messages.tryEmit("Đã dọn tệp tạm.")
        }
    }
}
