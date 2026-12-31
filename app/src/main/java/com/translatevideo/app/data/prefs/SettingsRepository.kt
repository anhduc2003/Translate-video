package com.translatevideo.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.translatevideo.app.domain.model.AppSettings
import com.translatevideo.app.domain.model.AudioMode
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.model.SpeechEngine
import com.translatevideo.app.domain.model.SubtitleMode
import com.translatevideo.app.domain.model.SubtitleSize
import com.translatevideo.app.domain.model.TranslationEngine
import com.translatevideo.app.domain.model.TtsEngineType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "vidub_settings")

class SettingsRepository(
    private val context: Context,
    private val secretStore: SecretStore,
) {
    private object Keys {
        val sourceLanguage = stringPreferencesKey("source_language")
        val translationEngine = stringPreferencesKey("translation_engine")
        val speechEngine = stringPreferencesKey("speech_engine")
        val ttsEngine = stringPreferencesKey("tts_engine")
        val audioMode = stringPreferencesKey("audio_mode")
        val originalVolumePercent = intPreferencesKey("original_volume_percent")
        val subtitleMode = stringPreferencesKey("subtitle_mode")
        val subtitleSize = stringPreferencesKey("subtitle_size")
        val voiceName = stringPreferencesKey("voice_name")
        val speechRate = floatPreferencesKey("speech_rate")
        val pitch = floatPreferencesKey("pitch")
        val aiBaseUrl = stringPreferencesKey("ai_base_url")
        val aiChatModel = stringPreferencesKey("ai_chat_model")
        val aiWhisperModel = stringPreferencesKey("ai_whisper_model")
        val aiTtsModel = stringPreferencesKey("ai_tts_model")
        val aiTtsVoice = stringPreferencesKey("ai_tts_voice")
    }

    val settings: Flow<AppSettings> = combine(
        context.applicationContext.settingsDataStore.data,
        secretStore.hasKeyFlow,
    ) { prefs, hasKey ->
        val defaults = AppSettings()
        AppSettings(
            sourceLanguage = enumOrDefault(prefs[Keys.sourceLanguage], defaults.sourceLanguage),
            translationEngine = enumOrDefault(prefs[Keys.translationEngine], defaults.translationEngine),
            speechEngine = enumOrDefault(prefs[Keys.speechEngine], defaults.speechEngine),
            ttsEngine = enumOrDefault(prefs[Keys.ttsEngine], defaults.ttsEngine),
            audioMode = enumOrDefault(prefs[Keys.audioMode], defaults.audioMode),
            originalVolumePercent = (prefs[Keys.originalVolumePercent] ?: defaults.originalVolumePercent).coerceIn(0, 60),
            subtitleMode = enumOrDefault(prefs[Keys.subtitleMode], defaults.subtitleMode),
            subtitleSize = enumOrDefault(prefs[Keys.subtitleSize], defaults.subtitleSize),
            voiceName = prefs[Keys.voiceName]?.takeIf { it.isNotBlank() },
            speechRate = (prefs[Keys.speechRate] ?: defaults.speechRate).coerceIn(0.7f, 1.4f),
            pitch = (prefs[Keys.pitch] ?: defaults.pitch).coerceIn(0.8f, 1.2f),
            aiBaseUrl = prefs[Keys.aiBaseUrl]?.takeIf { it.isNotBlank() } ?: defaults.aiBaseUrl,
            aiChatModel = prefs[Keys.aiChatModel]?.takeIf { it.isNotBlank() } ?: defaults.aiChatModel,
            aiWhisperModel = prefs[Keys.aiWhisperModel]?.takeIf { it.isNotBlank() } ?: defaults.aiWhisperModel,
            aiTtsModel = prefs[Keys.aiTtsModel]?.takeIf { it.isNotBlank() } ?: defaults.aiTtsModel,
            aiTtsVoice = prefs[Keys.aiTtsVoice]?.takeIf { it.isNotBlank() } ?: defaults.aiTtsVoice,
            hasApiKey = hasKey,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(settings: AppSettings) {
        context.applicationContext.settingsDataStore.edit { prefs ->
            prefs[Keys.sourceLanguage] = settings.sourceLanguage.name
            prefs[Keys.translationEngine] = settings.translationEngine.name
            prefs[Keys.speechEngine] = settings.speechEngine.name
            prefs[Keys.ttsEngine] = settings.ttsEngine.name
            prefs[Keys.audioMode] = settings.audioMode.name
            prefs[Keys.originalVolumePercent] = settings.originalVolumePercent.coerceIn(0, 60)
            prefs[Keys.subtitleMode] = settings.subtitleMode.name
            prefs[Keys.subtitleSize] = settings.subtitleSize.name
            prefs[Keys.voiceName] = settings.voiceName.orEmpty()
            prefs[Keys.speechRate] = settings.speechRate.coerceIn(0.7f, 1.4f)
            prefs[Keys.pitch] = settings.pitch.coerceIn(0.8f, 1.2f)
            prefs[Keys.aiBaseUrl] = settings.aiBaseUrl.trim()
            prefs[Keys.aiChatModel] = settings.aiChatModel.trim()
            prefs[Keys.aiWhisperModel] = settings.aiWhisperModel.trim()
            prefs[Keys.aiTtsModel] = settings.aiTtsModel.trim()
            prefs[Keys.aiTtsVoice] = settings.aiTtsVoice.trim()
        }
    }

    suspend fun setApiKey(value: String) {
        secretStore.setApiKey(value)
    }

    suspend fun apiKey(): String = secretStore.getApiKey()

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
        if (name.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }
}
