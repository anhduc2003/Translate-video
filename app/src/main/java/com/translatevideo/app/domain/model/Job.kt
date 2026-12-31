package com.translatevideo.app.domain.model

enum class JobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class SubtitleSource(val label: String) {
    EMBEDDED("Phụ đề có sẵn trong video"),
    SPEECH_ON_DEVICE("Nhận dạng giọng nói trên thiết bị"),
    SPEECH_AI("Nhận dạng giọng nói bằng AI"),
    UNKNOWN("Chưa xác định"),
}

enum class PipelineStage(val stepIndex: Int, val label: String, val weight: Float) {
    PREPARING(0, "Chuẩn bị", 0.05f),
    TRANSCRIBING(1, "Nhận dạng phụ đề", 0.30f),
    TRANSLATING(2, "Dịch tiếng Việt", 0.25f),
    SYNTHESIZING(3, "Lồng tiếng", 0.25f),
    EXPORTING(4, "Xuất video", 0.15f),
    DONE(5, "Hoàn tất", 0f),
    ;

    companion object {
        fun overall(stage: PipelineStage, stageProgress: Float): Float {
            if (stage == DONE) return 1f
            var base = 0f
            for (candidate in entries) {
                if (candidate == DONE) break
                if (candidate == stage) {
                    return (base + candidate.weight * stageProgress.coerceIn(0f, 1f)).coerceIn(0f, 1f)
                }
                base += candidate.weight
            }
            return 1f
        }
    }
}

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class CuePair(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val original: String,
    val translated: String,
)

data class WordToken(
    val word: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float = 1f,
)

data class SubtitleStreamInfo(
    val index: Int,
    val codec: String,
    val language: String?,
    val title: String?,
) {
    val isTextBased: Boolean
        get() = codec.lowercase() in TEXT_CODECS

    val isVietnamese: Boolean
        get() = language?.lowercase()?.let { it == "vi" || it == "vie" || it.startsWith("vi-") } == true

    companion object {
        val TEXT_CODECS = setOf(
            "subrip",
            "srt",
            "ass",
            "ssa",
            "mov_text",
            "webvtt",
            "text",
            "microdvd",
            "jacosub",
            "sami",
            "realtext",
            "vplayer",
            "subviewer",
            "subviewer1",
            "mpl2",
            "pjs",
            "stl",
        )
    }
}

data class MediaInfo(
    val durationMs: Long,
    val videoCodec: String?,
    val width: Int,
    val height: Int,
    val bitrate: Long?,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val subtitleStreams: List<SubtitleStreamInfo>,
)

data class PipelineProgress(
    val stage: PipelineStage,
    val stageProgress: Float,
    val overallProgress: Float,
    val message: String,
    val cueCount: Int? = null,
    val translatedCueCount: Int? = null,
)

data class PipelineRequest(
    val jobId: String,
    val title: String,
    val sourceUri: String,
    val inputPath: String,
    val jobDir: String,
    val settings: AppSettings,
    val apiKey: String,
)

data class PipelineResult(
    val outputFile: String,
    val cues: List<CuePair>,
    val detectedLanguage: SourceLanguage,
    val subtitleSource: SubtitleSource,
    val voiceName: String?,
    val durationMs: Long,
    val fileSizeBytes: Long,
)

data class Job(
    val id: String,
    val title: String,
    val sourceUri: String,
    val localInputPath: String?,
    val outputPath: String?,
    val outputUri: String?,
    val status: JobStatus,
    val stage: PipelineStage,
    val progress: Float,
    val statusMessage: String?,
    val errorMessage: String?,
    val durationMs: Long,
    val sourceLanguage: String?,
    val subtitleSource: SubtitleSource?,
    val cueCount: Int,
    val translatedCueCount: Int,
    val voiceName: String?,
    val cues: List<CuePair>,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,
    val fileSizeBytes: Long?,
) {
    val isActive: Boolean get() = status == JobStatus.QUEUED || status == JobStatus.RUNNING
    val isCompleted: Boolean get() = status == JobStatus.COMPLETED
}
