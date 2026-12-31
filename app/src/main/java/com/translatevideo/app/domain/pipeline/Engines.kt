package com.translatevideo.app.domain.pipeline

import com.translatevideo.app.domain.media.ExportSpec
import com.translatevideo.app.domain.model.MediaInfo
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.model.SubtitleCue
import java.io.File

class PipelineException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class SpeechRecognitionResult(
    val cues: List<SubtitleCue>,
    val detectedLanguage: SourceLanguage?,
)

data class OcrResult(
    val cues: List<SubtitleCue>,
    val confidence: Float = 1f,
)

interface MediaEngine {
    suspend fun probe(inputPath: String): MediaInfo
    suspend fun extractSubtitle(inputPath: String, streamIndex: Int, output: File): Boolean
    suspend fun extractAudioPcm(inputPath: String, output: File, durationMs: Long, onProgress: (Float) -> Unit)
    suspend fun extractAudioMp3(inputPath: String, output: File, durationMs: Long, onProgress: (Float) -> Unit)
    suspend fun splitAudio(input: File, outputDir: File, segmentSeconds: Int): List<File>
    suspend fun convertToWav(input: File, output: File)
    suspend fun exportVideo(spec: ExportSpec, durationMs: Long, onProgress: (Float) -> Unit): File
    suspend fun runFfmpegInternal(args: List<String>, durationMs: Long, onProgress: (Float) -> Unit)
    suspend fun redactSubtitles(
        input: File,
        output: File,
        mode: SubtitleRedactionMode,
        regions: List<RedactionRegion>,
        onProgress: (Float) -> Unit = {},
    ): File
    suspend fun runFfmpegInternal(args: List<String>, durationMs: Long, onProgress: (Float) -> Unit)
    suspend fun redactSubtitles(
        input: File,
        output: File,
        mode: SubtitleRedactionMode,
        regions: List<RedactionRegion>,
        onProgress: (Float) -> Unit = {},
    ): File
}

interface SpeechRecognizerEngine {
    suspend fun transcribe(
        audioFile: File,
        language: SourceLanguage,
        durationMs: Long,
        onProgress: (Float, String) -> Unit,
    ): SpeechRecognitionResult
}

interface TranslatorEngine {
    suspend fun translate(
        texts: List<String>,
        sourceLanguage: SourceLanguage,
        onProgress: (Float) -> Unit,
    ): List<String>
}

interface ContextualTranslator {
    suspend fun translateWithContext(
        texts: List<String>,
        sourceLanguage: SourceLanguage,
        previousTranslations: List<String>,
        nextTranslations: List<String>,
        onProgress: (Float) -> Unit,
    ): List<String>
}

interface TtsEngine {
    suspend fun synthesize(text: String, output: File, rate: Float, pitch: Float): File
    fun close()
}

interface LanguageDetector {
    suspend fun detect(text: String): SourceLanguage?
}

interface OcrEngine {
    suspend fun recognize(
        framesDir: File,
        outputSrt: File,
        onProgress: (Float) -> Unit,
    ): OcrResult
}

interface SubtitleRedactor {
    suspend fun redact(
        input: File,
        output: File,
        mode: SubtitleRedactionMode,
        regions: List<RedactionRegion>,
        onProgress: (Float) -> Unit,
    ): File
}

enum class SubtitleRedactionMode(val label: String) {
    BLUR("Che mờ"),
    PIXELATE("Làm mờ pixel"),
    COVER("Che phủ"),
    NONE("Không"),
}

data class RedactionRegion(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val startMs: Long,
    val endMs: Long,
)
