package com.translatevideo.app.engine.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.translatevideo.app.domain.model.SubtitleCue
import com.translatevideo.app.domain.pipeline.OcrEngine
import com.translatevideo.app.domain.pipeline.OcrResult
import com.translatevideo.app.engine.util.awaitResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MlKitOcrEngine(private val context: Context) : OcrEngine {
    private val recognizer: TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun recognize(
        framesDir: File,
        outputSrt: File,
        onProgress: (Float) -> Unit,
    ): OcrResult = withContext(Dispatchers.Default) {
        val frames = framesDir.listFiles()
            ?.filter { file -> file.extension.equals("jpg", ignoreCase = true) || file.extension.equals("png", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?: emptyList()

        if (frames.isEmpty()) {
            outputSrt.writeText("")
            return@withContext OcrResult(emptyList(), 0f)
        }

        val cues = mutableListOf<SubtitleCue>()
        var processed = 0
        for ((index, frame) in frames.withIndex()) {
            val bitmap = BitmapFactory.decodeFile(frame.absolutePath) ?: continue
            val text = try {
                recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitResult().text.trim()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ""
            } finally {
                bitmap.recycle()
            }
            if (text.isNotBlank()) {
                // Frame index * 1000ms approximation; caller should pass real timestamps if available.
                val startMs = index.toLong() * 1000L
                val endMs = startMs + 1000L
                cues += SubtitleCue(startMs, endMs, text)
            }
            processed++
            onProgress(processed.toFloat() / frames.size)
        }

        outputSrt.parentFile?.mkdirs()
        outputSrt.writeText(SubtitleWriter.toSrt(cues))
        val confidence = if (cues.isEmpty()) 0f else 0.85f
        return@withContext OcrResult(cues, confidence)
    }

    private object SubtitleWriter {
        fun toSrt(cues: List<SubtitleCue>): String {
            val builder = StringBuilder()
            cues.forEachIndexed { index, cue ->
                builder.append(index + 1).append('\n')
                builder.append(formatTimestamp(cue.startMs)).append(" --> ").append(formatTimestamp(cue.endMs)).append('\n')
                builder.append(cue.text).append("\n\n")
            }
            return builder.toString().trimEnd() + "\n"
        }

        private fun formatTimestamp(ms: Long): String {
            val safe = ms.coerceAtLeast(0)
            val hours = safe / 3_600_000L
            val minutes = (safe % 3_600_000L) / 60_000L
            val seconds = (safe % 60_000L) / 1_000L
            val millis = safe % 1_000L
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
        }
    }
}
