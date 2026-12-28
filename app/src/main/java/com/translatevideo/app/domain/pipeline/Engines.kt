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

interface MediaEngine {
    suspend fun probe(inputPath: String): MediaInfo
    suspend fun extractSubtitle(inputPath: String, streamIndex: Int, output: File): Boolean
    suspend fun extractAudioPcm(inputPath: String, output: File, durationMs: Long, onProgress: (Float) -> Unit)
    suspend fun extractAudioMp3(inputPath: String, output: File, durationMs: Long, onProgress: (Float) -> Unit)
    suspend fun splitAudio(input: File, outputDir: File, segmentSeconds: Int): List<File>
    suspend fun convertToWav(input: File, output: File)
    suspend fun exportVideo(spec: ExportSpec, durationMs: Long, onProgress: (Float) -> Unit): File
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

interface TtsEngine {
    suspend fun synthesize(text: String, output: File, rate: Float, pitch: Float): File
    fun close()
}

interface LanguageDetector {
    suspend fun detect(text: String): SourceLanguage?
}
