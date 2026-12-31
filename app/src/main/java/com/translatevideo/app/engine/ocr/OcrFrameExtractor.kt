package com.translatevideo.app.engine.ocr

import com.translatevideo.app.domain.pipeline.MediaEngine
import com.translatevideo.app.domain.pipeline.PipelineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File

class OcrFrameExtractor(private val mediaEngine: MediaEngine) {
    suspend fun extractFrames(
        inputVideo: File,
        outputDir: File,
        fps: Float = 2.0f,
        onProgress: (Float) -> Unit = {},
    ): List<File> = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val pattern = File(outputDir, "frame_%04d.jpg").absolutePath
        val args = listOf(
            "-y", "-hide_banner",
            "-i", inputVideo.absolutePath,
            "-vf", "fps=$fps,scale=640:-2",
            "-q:v", "2",
            pattern,
        )
        try {
            mediaEngine.runFfmpegInternal(args, durationMs = 0L, onProgress)
        } catch (error: Exception) {
            throw PipelineException("Không trích xuất khung hình để OCR: ${error.message ?: "lỗi không xác định"}", error)
        }
        val frames = outputDir.listFiles()
            ?.filter { file -> file.name.startsWith("frame_") && (file.name.endsWith(".jpg") || file.name.endsWith(".png")) }
            ?.sortedBy { it.name }
            ?: emptyList()
        return@withContext frames
    }
}
