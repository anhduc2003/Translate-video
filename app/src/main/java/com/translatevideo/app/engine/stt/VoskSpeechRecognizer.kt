package com.translatevideo.app.engine.stt

import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.model.SubtitleCue
import com.translatevideo.app.domain.model.WordToken
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.pipeline.SpeechRecognitionResult
import com.translatevideo.app.domain.pipeline.SpeechRecognizerEngine
import com.translatevideo.app.domain.subtitle.VoskResultParser
import com.translatevideo.app.domain.subtitle.VoskSegmenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.coroutineContext

class VoskSpeechRecognizer(
    private val modelManager: VoskModelManager,
) : SpeechRecognizerEngine {
    override suspend fun transcribe(
        audioFile: File,
        language: SourceLanguage,
        durationMs: Long,
        onProgress: (Float, String) -> Unit,
    ): SpeechRecognitionResult {
        val modelDir = modelManager.ensureModel(language) { fraction, message ->
            onProgress(fraction * 0.35f, message)
        }
        return withContext(Dispatchers.IO) {
            val words = mutableListOf<WordToken>()
            val fallbackTexts = mutableListOf<String>()
            var model: Model? = null
            var recognizer: Recognizer? = null
            try {
                onProgress(0.36f, "Đang khởi tạo bộ nhận dạng giọng nói...")
                model = Model(modelDir.absolutePath)
                recognizer = Recognizer(model, 16_000f)
                recognizer.setWords(true)
                val totalBytes = audioFile.length().coerceAtLeast(1L)
                var processedBytes = 0L
                var lastPercent = -1
                val buffer = ByteArray(8_000)
                FileInputStream(audioFile).use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        processedBytes += read
                        val accepted = recognizer.acceptWaveForm(buffer, read)
                        if (accepted) {
                            val json = recognizer.result
                            words += VoskResultParser.parseWords(json)
                            VoskResultParser.parseText(json).takeIf { it.isNotBlank() }?.let { fallbackTexts += it }
                        }
                        val fraction = (processedBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0)
                        val percent = (fraction * 100).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(
                                (0.36f + fraction.toFloat() * 0.64f).coerceIn(0f, 1f),
                                "Đang nhận dạng giọng nói... $percent%",
                            )
                        }
                    }
                }
                val finalJson = recognizer.finalResult
                words += VoskResultParser.parseWords(finalJson)
                VoskResultParser.parseText(finalJson).takeIf { it.isNotBlank() }?.let { fallbackTexts += it }
                var cues = VoskSegmenter.segment(words, durationMs)
                if (cues.isEmpty() && fallbackTexts.isNotEmpty()) {
                    val text = fallbackTexts.joinToString(" ").replace(Regex("""\s+"""), " ").trim()
                    if (text.isNotBlank()) {
                        cues = listOf(SubtitleCue(0L, durationMs.coerceAtLeast(1_500L), text))
                    }
                }
                onProgress(1f, "Đã nhận dạng ${cues.size} câu từ giọng nói.")
                SpeechRecognitionResult(cues = cues, detectedLanguage = language)
            } catch (error: CancellationException) {
                throw error
            } catch (error: PipelineException) {
                throw error
            } catch (error: Exception) {
                throw PipelineException("Không thể nhận dạng giọng nói trên thiết bị: ${error.message ?: "lỗi không xác định"}", error)
            } finally {
                runCatching { recognizer?.close() }
                runCatching { model?.close() }
            }
        }
    }
}
