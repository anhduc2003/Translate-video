package com.translatevideo.app.engine.ffmpeg

import android.content.Context
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.FFmpegSessionCompleteCallback
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.Level
import com.arthenica.ffmpegkit.LogCallback
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.StatisticsCallback
import com.translatevideo.app.domain.media.ExportSpec
import com.translatevideo.app.domain.media.FfmpegCommandBuilder
import com.translatevideo.app.domain.model.MediaInfo
import com.translatevideo.app.domain.model.SubtitleMode
import com.translatevideo.app.domain.model.SubtitleStreamInfo
import com.translatevideo.app.domain.pipeline.MediaEngine
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.pipeline.RedactionRegion
import com.translatevideo.app.domain.pipeline.SubtitleRedactionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToLong

class FfmpegMediaEngine(private val context: Context) : MediaEngine {
    init {
        runCatching {
            FFmpegKitConfig.setLogLevel(Level.AV_LOG_ERROR)
            FFmpegKitConfig.setSessionHistorySize(12)
        }
    }

    override suspend fun probe(inputPath: String): MediaInfo = withContext(Dispatchers.IO) {
        val session = FFprobeKit.getMediaInformation(inputPath)
        val info = session.mediaInformation
        if (!ReturnCode.isSuccess(session.returnCode) || info == null) {
            val logs = session.allLogsAsString.orEmpty().takeLast(800)
            throw PipelineException("Không đọc được thông tin video. Tệp có thể bị hỏng hoặc không được hỗ trợ.\n$logs")
        }
        val streams = info.streams ?: emptyList()
        val videoStream = streams.firstOrNull { it.type == "video" }
        val audioStream = streams.firstOrNull { it.type == "audio" }
        val subtitleStreams = streams
            .filter { it.type == "subtitle" }
            .mapNotNull { stream ->
                val index = stream.index?.toInt() ?: return@mapNotNull null
                val tags = stream.tags
                SubtitleStreamInfo(
                    index = index,
                    codec = stream.codec.orEmpty(),
                    language = tags?.optString("language")?.takeIf { it.isNotBlank() },
                    title = tags?.optString("title")?.takeIf { it.isNotBlank() },
                )
            }
        val durationSeconds = info.duration?.toDoubleOrNull()
            ?: videoStream?.getStringProperty("duration")?.toDoubleOrNull()
            ?: 0.0
        val durationMs = (durationSeconds * 1000.0).roundToLong().coerceAtLeast(0L)
        val bitrate = info.bitrate?.toLongOrNull() ?: videoStream?.bitrate?.toLongOrNull()
        MediaInfo(
            durationMs = durationMs,
            videoCodec = videoStream?.codec,
            width = videoStream?.width?.toInt() ?: 0,
            height = videoStream?.height?.toInt() ?: 0,
            bitrate = bitrate,
            hasVideo = videoStream != null,
            hasAudio = audioStream != null,
            subtitleStreams = subtitleStreams,
        )
    }

    override suspend fun extractSubtitle(inputPath: String, streamIndex: Int, output: File): Boolean {
        output.parentFile?.mkdirs()
        val args = listOf(
            "-y", "-hide_banner",
            "-i", inputPath,
            "-map", "0:$streamIndex",
            "-c:s", "srt",
            output.absolutePath,
        )
        return try {
            runFfmpeg(args, durationMs = 0L) {}
            coroutineContext.ensureActive()
            output.exists() && output.length() > 0L
        } catch (error: PipelineException) {
            Log.w(TAG, "Không trích xuất được phụ đề nhúng: ${error.message}")
            false
        }
    }

    override suspend fun extractAudioPcm(
        inputPath: String,
        output: File,
        durationMs: Long,
        onProgress: (Float) -> Unit,
    ) {
        output.parentFile?.mkdirs()
        val args = listOf(
            "-y", "-hide_banner",
            "-i", inputPath,
            "-vn",
            "-map", "0:a:0",
            "-ac", "1",
            "-ar", "16000",
            "-f", "s16le",
            "-acodec", "pcm_s16le",
            output.absolutePath,
        )
        runFfmpeg(args, durationMs, onProgress)
    }

    override suspend fun extractAudioMp3(
        inputPath: String,
        output: File,
        durationMs: Long,
        onProgress: (Float) -> Unit,
    ) {
        output.parentFile?.mkdirs()
        val args = listOf(
            "-y", "-hide_banner",
            "-i", inputPath,
            "-vn",
            "-map", "0:a:0",
            "-ac", "1",
            "-ar", "16000",
            "-c:a", "libmp3lame",
            "-b:a", "64k",
            output.absolutePath,
        )
        runFfmpeg(args, durationMs, onProgress)
    }

    override suspend fun splitAudio(input: File, outputDir: File, segmentSeconds: Int): List<File> {
        outputDir.mkdirs()
        val pattern = File(outputDir, "chunk_%03d.mp3").absolutePath
        val args = listOf(
            "-y", "-hide_banner",
            "-i", input.absolutePath,
            "-f", "segment",
            "-segment_time", segmentSeconds.toString(),
            "-c", "copy",
            pattern,
        )
        runFfmpeg(args, durationMs = 0L) {}
        val chunks = outputDir.listFiles { file -> file.isFile && file.name.startsWith("chunk_") && file.name.endsWith(".mp3") }
            ?.sortedBy { it.name }
            .orEmpty()
        return chunks.ifEmpty { listOf(input) }
    }

    override suspend fun convertToWav(input: File, output: File) {
        output.parentFile?.mkdirs()
        val args = listOf(
            "-y", "-hide_banner",
            "-i", input.absolutePath,
            "-vn",
            "-ac", "1",
            "-ar", "44100",
            "-c:a", "pcm_s16le",
            output.absolutePath,
        )
        runFfmpeg(args, durationMs = 0L) {}
    }

    override suspend fun exportVideo(
        spec: ExportSpec,
        durationMs: Long,
        onProgress: (Float) -> Unit,
    ): File {
        val burnIn = spec.subtitleMode == SubtitleMode.BURN_IN || spec.subtitleMode == SubtitleMode.BOTH
        if (burnIn) {
            runCatching { FFmpegKitConfig.setFontDirectory(context, spec.fontsDir, null) }
        }
        val args = FfmpegCommandBuilder.build(spec)
        runFfmpeg(args, durationMs, onProgress)
        val output = File(spec.outputPath)
        if (!output.exists() || output.length() <= 0L) {
            throw PipelineException("FFmpeg không tạo được tệp video đầu ra.")
        }
        return output
    }

    override suspend fun redactSubtitles(
        input: File,
        output: File,
        mode: SubtitleRedactionMode,
        regions: List<RedactionRegion>,
        onProgress: (Float) -> Unit,
    ): File {
        output.parentFile?.mkdirs()
        val filter = when (mode) {
            SubtitleRedactionMode.BLUR ->
                "boxblur=luma_radius=12:luma_power=2:enable='between(t,0,999999)'"
            SubtitleRedactionMode.PIXELATE ->
                "scale=iw/16:ih/16:flags=neighbor,scale=iw*16:ih*16:flags=neighbor:enable='between(t,0,999999)'"
            SubtitleRedactionMode.COVER ->
                "drawbox=color=black@0.95:t=fill:enable='between(t,0,999999)'"
            SubtitleRedactionMode.NONE -> null
        }
        val args = mutableListOf<String>()
        args += listOf("-y", "-hide_banner", "-i", input.absolutePath)
        if (filter != null) {
            args += listOf("-vf", filter)
        }
        args += listOf("-c:v", "libopenh264", "-b:v", "2500k", "-pix_fmt", "yuv420p", "-c:a", "copy", "-movflags", "+faststart")
        args += output.absolutePath
        runFfmpeg(args, durationMs = 0L, onProgress)
        return output
    }

    private suspend fun runFfmpeg(
        args: List<String>,
        durationMs: Long,
        onProgress: (Float) -> Unit,
    ) {
        coroutineContext.ensureActive()
        suspendCancellableCoroutine<Unit> { continuation ->
            val logs = Collections.synchronizedList(mutableListOf<String>())
            var session: FFmpegSession? = null
            val completeCallback = FFmpegSessionCompleteCallback { finished ->
                if (!continuation.isActive) return@FFmpegSessionCompleteCallback
                if (ReturnCode.isSuccess(finished.returnCode)) {
                    continuation.resumeWith(Result.success(Unit))
                } else {
                    val tail = synchronized(logs) { logs.takeLast(14).joinToString("\n") }
                        .takeLast(1600)
                        .ifBlank { finished.allLogsAsString.orEmpty().trim().takeLast(1600) }
                    val stack = finished.failStackTrace.orEmpty().trim().takeLast(600)
                    val code = finished.returnCode?.value ?: -1
                    val message = when {
                        tail.isNotBlank() -> "FFmpeg thất bại (mã $code):\n$tail"
                        stack.isNotBlank() -> "FFmpeg thất bại (mã $code):\n$stack"
                        else -> "FFmpeg thất bại (mã $code)."
                    }
                    continuation.resumeWith(Result.failure(PipelineException(message)))
                }
            }
            val logCallback = LogCallback { log ->
                val message = log.message?.trim().orEmpty()
                if (message.isNotEmpty()) {
                    synchronized(logs) {
                        logs += message
                        if (logs.size > 80) logs.removeAt(0)
                    }
                }
            }
            val statisticsCallback = StatisticsCallback { statistics ->
                if (durationMs > 0L && statistics.time > 0.0) {
                    val fraction = (statistics.time / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
                    onProgress(fraction)
                }
            }
            val startedSession = FFmpegKit.executeWithArgumentsAsync(
                args.toTypedArray(),
                completeCallback,
                logCallback,
                statisticsCallback,
            )
            session = startedSession
            if (!continuation.isActive) {
                runCatching { FFmpegKit.cancel(startedSession.sessionId) }
            }
            continuation.invokeOnCancellation {
                session?.let { activeSession ->
                    runCatching { FFmpegKit.cancel(activeSession.sessionId) }
                }
            }
        }
    }

    override suspend fun runFfmpegInternal(args: List<String>, durationMs: Long, onProgress: (Float) -> Unit) {
        runFfmpeg(args, durationMs, onProgress)
    }

    companion object {
        private const val TAG = "FfmpegMediaEngine"
    }
}
