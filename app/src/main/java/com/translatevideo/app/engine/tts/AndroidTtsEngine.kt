package com.translatevideo.app.engine.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.pipeline.TtsEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID

data class VoiceInfo(
    val name: String,
    val label: String,
    val locale: String,
    val isNetworkRequired: Boolean,
    val quality: Int,
)

class AndroidTtsEngine(
    private val context: Context,
    private val preferredVoiceName: String?,
) : TtsEngine {
    private val initMutex = Mutex()
    private val synthMutex = Mutex()
    private var tts: TextToSpeech? = null

    override suspend fun synthesize(text: String, output: File, rate: Float, pitch: Float): File {
        val engine = ensureTts()
        return synthMutex.withLock {
            output.parentFile?.mkdirs()
            if (output.exists()) output.delete()
            engine.setSpeechRate(rate.coerceIn(0.5f, 2.5f))
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
            val requestId = "vidub-${UUID.randomUUID()}"
            val done = CompletableDeferred<Unit>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == requestId) done.complete(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == requestId) {
                        done.completeExceptionally(PipelineException("Giọng đọc trên thiết bị gặp lỗi."))
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == requestId) {
                        done.completeExceptionally(PipelineException("Giọng đọc trên thiết bị gặp lỗi (mã $errorCode)."))
                    }
                }
            })
            val result = engine.synthesizeToFile(text, Bundle(), output, requestId)
            if (result != TextToSpeech.SUCCESS) {
                throw PipelineException("Không thể tạo giọng đọc cho câu phụ đề.")
            }
            try {
                withTimeout(30_000L) { done.await() }
            } catch (error: TimeoutCancellationException) {
                // Some TTS engines never fire onDone for synthesizeToFile; fall back to file check.
                var waited = 0L
                while (waited < 15_000L && (!output.exists() || output.length() <= 0L)) {
                    kotlinx.coroutines.delay(250L)
                    waited += 250L
                }
                if (!output.exists() || output.length() <= 0L) {
                    throw PipelineException("Hết thời gian tạo giọng đọc cho câu phụ đề.")
                }
            }
            if (!output.exists() || output.length() <= 0L) {
                throw PipelineException("Giọng đọc trên thiết bị không tạo được tệp âm thanh.")
            }
            output
        }
    }

    suspend fun speakPreview(text: String, rate: Float, pitch: Float) {
        val engine = ensureTts()
        synthMutex.withLock {
            engine.setSpeechRate(rate.coerceIn(0.5f, 2.5f))
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
            val requestId = "preview-${UUID.randomUUID()}"
            val done = CompletableDeferred<Unit>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == requestId) done.complete(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == requestId) done.complete(Unit)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == requestId) done.complete(Unit)
                }
            })
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), requestId)
            if (result != TextToSpeech.SUCCESS) {
                throw PipelineException("Không thể phát giọng đọc thử.")
            }
            withTimeoutOrNull(20_000L) { done.await() }
        }
    }

    override fun close() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }

    private suspend fun ensureTts(): TextToSpeech {
        tts?.let { return it }
        return initMutex.withLock {
            tts?.let { return@withLock it }
            val statusDeferred = CompletableDeferred<Int>()
            val engine = TextToSpeech(context.applicationContext) { status -> statusDeferred.complete(status) }
            val status = try {
                withTimeout(15_000L) { statusDeferred.await() }
            } catch (error: TimeoutCancellationException) {
                runCatching { engine.shutdown() }
                throw PipelineException("Không khởi tạo được giọng đọc trên thiết bị.")
            }
            if (status != TextToSpeech.SUCCESS) {
                runCatching { engine.shutdown() }
                throw PipelineException("Không khởi tạo được giọng đọc trên thiết bị.")
            }
            configureVietnamese(engine, preferredVoiceName)
            tts = engine
            engine
        }
    }

    companion object {
        suspend fun listVietnameseVoices(context: Context): List<VoiceInfo> {
            val statusDeferred = CompletableDeferred<Int>()
            val engine = TextToSpeech(context.applicationContext) { status -> statusDeferred.complete(status) }
            return try {
                val status = withTimeoutOrNull(8_000L) { statusDeferred.await() } ?: return emptyList()
                if (status != TextToSpeech.SUCCESS) return emptyList()
                engine.voices.orEmpty()
                    .filter { it.locale.language.equals("vi", ignoreCase = true) }
                    .map { voice -> voice.toVoiceInfo() }
                    .distinctBy { it.name }
                    .sortedWith(compareByDescending<VoiceInfo> { it.quality }.thenBy { it.isNetworkRequired }.thenBy { it.label })
            } catch (error: Exception) {
                emptyList()
            } finally {
                runCatching { engine.shutdown() }
            }
        }

        suspend fun preview(context: Context, voiceName: String?, rate: Float, pitch: Float) {
            val engine = AndroidTtsEngine(context, voiceName)
            try {
                engine.speakPreview("Xin chào, tôi là trợ lý lồng tiếng Việt.", rate, pitch)
            } finally {
                engine.close()
            }
        }

        private fun configureVietnamese(engine: TextToSpeech, preferredVoiceName: String?) {
            val locale = Locale.forLanguageTag("vi-VN")
            var result = engine.setLanguage(locale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                result = engine.setLanguage(Locale("vi", "VN"))
            }
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                runCatching { engine.shutdown() }
                throw PipelineException(
                    "Thiết bị chưa có giọng đọc tiếng Việt. Hãy cài đặt Google Speech Services hoặc chọn giọng AI trong Cài đặt.",
                )
            }
            val voices = engine.voices.orEmpty().filter { it.locale.language.equals("vi", ignoreCase = true) }
            val chosen = voices.firstOrNull { it.name == preferredVoiceName } ?: pickBestVoice(voices)
            if (chosen != null) {
                runCatching { engine.voice = chosen }
            }
        }

        private fun pickBestVoice(voices: List<Voice>): Voice? {
            if (voices.isEmpty()) return null
            return voices.maxByOrNull { voice ->
                var score = 0
                if (voice.locale.country.equals("VN", ignoreCase = true)) score += 3
                score += when (voice.quality) {
                    Voice.QUALITY_VERY_HIGH -> 5
                    Voice.QUALITY_HIGH -> 4
                    Voice.QUALITY_NORMAL -> 3
                    Voice.QUALITY_LOW -> 2
                    else -> 1
                }
                if (!voice.isNetworkConnectionRequired) score += 2
                if (voice.name.contains("local", ignoreCase = true)) score += 1
                score
            }
        }

        private fun Voice.toVoiceInfo(): VoiceInfo {
            val qualityLabel = when (quality) {
                Voice.QUALITY_VERY_HIGH -> "Rất cao"
                Voice.QUALITY_HIGH -> "Cao"
                Voice.QUALITY_NORMAL -> "Tiêu chuẩn"
                Voice.QUALITY_LOW -> "Thấp"
                else -> "Cơ bản"
            }
            val networkLabel = if (isNetworkConnectionRequired) " • Trực tuyến" else " • Ngoại tuyến"
            val region = locale.displayCountry.takeIf { it.isNotBlank() } ?: locale.displayName
            return VoiceInfo(
                name = name,
                label = "$region • $qualityLabel$networkLabel",
                locale = locale.toLanguageTag(),
                isNetworkRequired = isNetworkConnectionRequired,
                quality = quality,
            )
        }
    }
}
