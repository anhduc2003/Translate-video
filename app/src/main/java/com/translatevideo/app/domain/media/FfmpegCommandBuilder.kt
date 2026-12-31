package com.translatevideo.app.domain.media

import com.translatevideo.app.domain.model.AudioMode
import com.translatevideo.app.domain.model.DubbingQuality
import com.translatevideo.app.domain.model.SubtitleHandlingMode
import com.translatevideo.app.domain.model.SubtitleMode
import com.translatevideo.app.domain.model.SubtitleSize
import java.util.Locale

data class ExportSpec(
    val inputPath: String,
    val dubWavPath: String,
    val subtitlePath: String?,
    val fontsDir: String,
    val outputPath: String,
    val durationMs: Long,
    val videoCodec: String?,
    val width: Int,
    val height: Int,
    val sourceBitrate: Long?,
    val hasOriginalAudio: Boolean,
    val audioMode: AudioMode,
    val originalVolumePercent: Int,
    val subtitleMode: SubtitleMode,
    val subtitleSize: SubtitleSize,
    val subtitleHandling: SubtitleHandlingMode = SubtitleHandlingMode.KEEP,
    val dubbingQuality: DubbingQuality = DubbingQuality.STANDARD,
    val redactedVideoPath: String? = null,
)

object FfmpegCommandBuilder {
    private val COPY_COMPATIBLE_CODECS = setOf("h264", "hevc", "mpeg4")

    fun build(spec: ExportSpec): List<String> {
        val burnIn = spec.subtitleMode == SubtitleMode.BURN_IN || spec.subtitleMode == SubtitleMode.BOTH
        val softSubtitle = spec.subtitleMode == SubtitleMode.SOFT || spec.subtitleMode == SubtitleMode.BOTH
        if ((burnIn || softSubtitle) && spec.subtitlePath.isNullOrBlank()) {
            throw IllegalArgumentException("Thiếu tệp phụ đề tiếng Việt để xuất video.")
        }

        val inputForExport = spec.redactedVideoPath.takeIf { it.isNotBlank() } ?: spec.inputPath

        val args = mutableListOf<String>()
        args += listOf("-y", "-hide_banner", "-i", inputForExport)
        args += listOf("-i", spec.dubWavPath)
        if (softSubtitle) {
            args += listOf("-i", spec.subtitlePath!!)
        }

        val mixWithOriginal = spec.audioMode == AudioMode.MIX && spec.hasOriginalAudio
        if (mixWithOriginal) {
            val volume = String.format(Locale.US, "%.2f", spec.originalVolumePercent.coerceIn(0, 100) / 100.0)
            val filter = "[0:a:0]volume=$volume,aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo[bg];" +
                "[1:a:0]volume=1.0,aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo[dub];" +
                "[bg][dub]amix=inputs=2:duration=longest:dropout_transition=0:normalize=0,alimiter=limit=0.95[aout]"
            args += listOf("-filter_complex", filter)
            args += listOf("-map", "0:v:0", "-map", "[aout]")
        } else {
            args += listOf("-map", "0:v:0", "-map", "1:a:0")
        }
        if (softSubtitle) {
            args += listOf("-map", "2:s:0")
        }

        val needsEncode = burnIn || !isCopyCompatible(spec.videoCodec)
        if (burnIn) {
            val subtitleFilter = "subtitles=filename='${escapeFilterPath(spec.subtitlePath!!)}':" +
                "fontsdir='${escapeFilterPath(spec.fontsDir)}':" +
                "force_style='${subtitleStyle(spec.subtitleSize)}'"
            val videoFilter = "scale=w='min(1920,iw)':h='min(1920,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2," +
                subtitleFilter
            args += listOf("-vf", videoFilter)
        } else if (needsEncode) {
            args += listOf("-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2")
        }
        if (needsEncode) {
            val bitrateKbps = if (burnIn) {
                defaultBitrateKbps(spec.height)
            } else {
                spec.sourceBitrate?.let { (it / 1000L).toInt().coerceIn(1_500, 6_000) } ?: defaultBitrateKbps(spec.height)
            }
            val qualityArgs = when (spec.dubbingQuality) {
                DubbingQuality.HIGH -> listOf("-preset", "medium", "-crf", "20")
                DubbingQuality.STANDARD -> listOf("-preset", "veryfast", "-crf", "23")
            }
            args += listOf(
                "-c:v", "libx264",
            )
            args += qualityArgs
            args += listOf(
                "-pix_fmt", "yuv420p",
                "-g", "48",
            )
        } else {
            args += listOf("-c:v", "copy")
        }

        args += listOf("-c:a", "aac", "-b:a", "192k", "-ar", "44100", "-ac", "2")
        args += listOf("-metadata:s:a:0", "language=vie")
        args += listOf("-metadata:s:a:0", "title=Tiếng Việt (lồng tiếng)")

        if (softSubtitle) {
            args += listOf("-c:s", "mov_text")
            args += listOf("-metadata:s:s:0", "language=vie")
            args += listOf("-metadata:s:s:0", "title=Tiếng Việt")
        }

        args += listOf("-map_metadata", "0")
        args += listOf("-movflags", "+faststart")
        args += listOf("-max_muxing_queue_size", "2048")
        if (spec.durationMs > 0L) {
            args += listOf("-t", formatSeconds(spec.durationMs))
        }
        args += spec.outputPath
        return args
    }

    fun isCopyCompatible(codec: String?): Boolean {
        return codec?.lowercase() in COPY_COMPATIBLE_CODECS
    }

    fun defaultBitrateKbps(height: Int): Int {
        return when {
            height >= 1080 -> 5_000
            height >= 720 -> 3_000
            else -> 1_800
        }
    }

    fun subtitleStyle(size: SubtitleSize): String {
        return "FontName=Be Vietnam Pro,FontSize=${size.fontSize}," +
            "PrimaryColour=&H00FFFFFF,OutlineColour=&H00101010,BackColour=&H80000000," +
            "BorderStyle=1,Outline=1.4,Shadow=0.6,MarginV=32,Alignment=2,Bold=1"
    }

    fun escapeFilterPath(path: String): String {
        return path.replace("\\", "\\\\").replace("'", "\\'")
    }

    fun formatSeconds(ms: Long): String {
        return String.format(Locale.US, "%.3f", ms.coerceAtLeast(0L) / 1000.0)
    }
}
