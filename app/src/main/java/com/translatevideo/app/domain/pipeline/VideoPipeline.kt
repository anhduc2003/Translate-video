package com.translatevideo.app.domain.pipeline

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.gson.Gson
import com.translatevideo.app.domain.audio.DubClip
import com.translatevideo.app.domain.audio.DubMixer
import com.translatevideo.app.domain.audio.WavParser
import com.translatevideo.app.domain.media.ExportSpec
import com.translatevideo.app.domain.model.CuePair
import com.translatevideo.app.domain.model.PipelineProgress
import com.translatevideo.app.domain.model.PipelineRequest
import com.translatevideo.app.domain.model.PipelineResult
import com.translatevideo.app.domain.model.PipelineStage
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.model.SpeechEngine
import com.translatevideo.app.domain.model.SubtitleCue
import com.translatevideo.app.domain.model.SubtitleSource
import com.translatevideo.app.domain.model.TranslationEngine
import com.translatevideo.app.domain.model.TtsEngineType
import com.translatevideo.app.domain.subtitle.CueNormalizer
import com.translatevideo.app.domain.subtitle.SubtitleParser
import com.translatevideo.app.domain.subtitle.SubtitleWriter
import com.translatevideo.app.engine.fonts.FontManager
import com.translatevideo.app.engine.network.ApiException
import com.translatevideo.app.engine.network.OpenAiClient
import com.translatevideo.app.engine.stt.VoskModelManager
import com.translatevideo.app.engine.stt.VoskSpeechRecognizer
import com.translatevideo.app.engine.translate.AiTranslator
import com.translatevideo.app.engine.translate.MlKitTranslator
import com.translatevideo.app.engine.tts.AndroidTtsEngine
import com.translatevideo.app.engine.tts.CloudTtsEngine
import com.translatevideo.app.util.formatDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.min

class VideoPipeline(
    private val context: Context,
    private val mediaEngine: MediaEngine,
    private val modelManager: VoskModelManager,
    private val fontManager: FontManager,
    private val languageDetector: LanguageDetector,
    private val openAiClient: OpenAiClient,
    private val gson: Gson,
) {
    suspend fun run(
        request: PipelineRequest,
        onProgress: (PipelineProgress) -> Unit,
    ): PipelineResult {
        val settings = request.settings
        val jobDir = File(request.jobDir).apply { mkdirs() }
        cleanTempFiles(jobDir)

        fun emit(
            stage: PipelineStage,
            stageProgress: Float,
            message: String,
            cueCount: Int? = null,
            translatedCueCount: Int? = null,
        ) {
            onProgress(
                PipelineProgress(
                    stage = stage,
                    stageProgress = stageProgress.coerceIn(0f, 1f),
                    overallProgress = PipelineStage.overall(stage, stageProgress),
                    message = message,
                    cueCount = cueCount,
                    translatedCueCount = translatedCueCount,
                ),
            )
        }

        emit(PipelineStage.PREPARING, 0.1f, "Đang đọc thông tin video...")
        var inputPath = request.inputPath
        val mediaInfo = try {
            mediaEngine.probe(inputPath)
        } catch (error: PipelineException) {
            val fallback = copySourceToLocal(request, jobDir)
            if (fallback != null) {
                inputPath = fallback.absolutePath
                mediaEngine.probe(inputPath)
            } else {
                throw error
            }
        }
        if (!mediaInfo.hasVideo) {
            throw PipelineException("Tệp đã chọn không chứa luồng video hợp lệ.")
        }
        if (mediaInfo.durationMs <= 0L) {
            throw PipelineException("Không xác định được thời lượng của video.")
        }
        val durationMs = mediaInfo.durationMs
        val fontsDir = fontManager.ensureFonts()
        emit(PipelineStage.PREPARING, 1f, "Đã chuẩn bị video • ${formatDuration(durationMs)}")

        coroutineContext.ensureActive()
        var subtitleSource = SubtitleSource.UNKNOWN
        var cues: List<SubtitleCue> = emptyList()
        var detectedLanguage: SourceLanguage? = null

        val textSubtitleStreams = mediaInfo.subtitleStreams.filter { it.isTextBased }
        val preferredStream = textSubtitleStreams.firstOrNull { it.isVietnamese } ?: textSubtitleStreams.firstOrNull()
        if (preferredStream != null) {
            emit(PipelineStage.TRANSCRIBING, 0.05f, "Đang trích xuất phụ đề có sẵn trong video...")
            val embeddedSrt = File(jobDir, "embedded.srt")
            val extracted = mediaEngine.extractSubtitle(inputPath, preferredStream.index, embeddedSrt)
            if (extracted) {
                val parsed = SubtitleParser.parse(embeddedSrt.readText())
                val normalized = CueNormalizer.normalize(parsed, durationMs)
                if (normalized.isNotEmpty()) {
                    cues = normalized
                    subtitleSource = SubtitleSource.EMBEDDED
                    detectedLanguage = SourceLanguage.fromCode(preferredStream.language)
                    emit(
                        PipelineStage.TRANSCRIBING,
                        1f,
                        "Đã trích xuất ${cues.size} câu phụ đề có sẵn.",
                        cueCount = cues.size,
                    )
                }
            }
        }

        if (cues.isEmpty()) {
            if (!mediaInfo.hasAudio) {
                throw PipelineException("Video không có phụ đề văn bản và cũng không có âm thanh để nhận dạng giọng nói.")
            }
            if (settings.speechEngine == SpeechEngine.AI) {
                requireAi(settings)
                emit(PipelineStage.TRANSCRIBING, 0.05f, "Đang trích xuất âm thanh cho AI...")
                val mp3 = File(jobDir, "audio.mp3")
                mediaEngine.extractAudioMp3(inputPath, mp3, durationMs) { fraction ->
                    emit(
                        PipelineStage.TRANSCRIBING,
                        0.05f + fraction * 0.15f,
                        "Đang trích xuất âm thanh... ${(fraction * 100).toInt()}%",
                    )
                }
                val chunks = if (mp3.length() > MAX_WHISPER_BYTES) {
                    mediaEngine.splitAudio(mp3, File(jobDir, "chunks"), WHISPER_CHUNK_SECONDS)
                } else {
                    listOf(mp3)
                }
                val allCues = mutableListOf<SubtitleCue>()
                var whisperLanguage: String? = null
                chunks.forEachIndexed { index, chunk ->
                    coroutineContext.ensureActive()
                    val offsetMs = index * WHISPER_CHUNK_SECONDS * 1000L
                    val chunkDurationMs = if (chunks.size == 1) {
                        durationMs
                    } else {
                        min(WHISPER_CHUNK_SECONDS * 1000L, durationMs - offsetMs).coerceAtLeast(1_000L)
                    }
                    val base = 0.20f + 0.75f * index / chunks.size
                    val span = 0.75f / chunks.size
                    emit(
                        PipelineStage.TRANSCRIBING,
                        base,
                        "AI đang nhận dạng giọng nói (phần ${index + 1}/${chunks.size})...",
                    )
                    val result = try {
                        openAiClient.transcribe(
                            baseUrl = settings.aiBaseUrl,
                            apiKey = request.apiKey,
                            model = settings.aiWhisperModel,
                            audioFile = chunk,
                            language = settings.sourceLanguage,
                            offsetMs = offsetMs,
                            chunkDurationMs = chunkDurationMs,
                        ) { fraction ->
                            emit(
                                PipelineStage.TRANSCRIBING,
                                base + span * fraction,
                                "AI đang nhận dạng giọng nói (phần ${index + 1}/${chunks.size})...",
                            )
                        }
                    } catch (error: ApiException) {
                        throw PipelineException(error.message ?: "Nhận dạng giọng nói bằng AI thất bại.", error)
                    }
                    whisperLanguage = whisperLanguage ?: result.language
                    allCues += result.cues
                }
                cues = CueNormalizer.normalize(allCues, durationMs)
                if (cues.isEmpty()) {
                    throw PipelineException("AI không nhận dạng được lời thoại nào trong video.")
                }
                subtitleSource = SubtitleSource.SPEECH_AI
                detectedLanguage = SourceLanguage.fromCode(whisperLanguage)
                emit(
                    PipelineStage.TRANSCRIBING,
                    1f,
                    "AI đã nhận dạng ${cues.size} câu từ giọng nói.",
                    cueCount = cues.size,
                )
            } else {
                val speechLanguage = if (settings.sourceLanguage == SourceLanguage.AUTO) {
                    SourceLanguage.ENGLISH
                } else {
                    settings.sourceLanguage
                }
                emit(PipelineStage.TRANSCRIBING, 0.02f, "Đang chuẩn bị nhận dạng giọng nói trên thiết bị...")
                val pcm = File(jobDir, "audio.pcm")
                mediaEngine.extractAudioPcm(inputPath, pcm, durationMs) { fraction ->
                    emit(
                        PipelineStage.TRANSCRIBING,
                        0.02f + fraction * 0.10f,
                        "Đang trích xuất âm thanh... ${(fraction * 100).toInt()}%",
                    )
                }
                val recognizer = VoskSpeechRecognizer(modelManager)
                val result = recognizer.transcribe(pcm, speechLanguage, durationMs) { fraction, message ->
                    emit(PipelineStage.TRANSCRIBING, 0.12f + fraction * 0.88f, message)
                }
                cues = CueNormalizer.normalize(result.cues, durationMs)
                if (cues.isEmpty()) {
                    throw PipelineException(
                        "Không nhận dạng được lời thoại nào trong video. Hãy thử chọn đúng ngôn ngữ nguồn hoặc dùng AI trực tuyến.",
                    )
                }
                subtitleSource = SubtitleSource.SPEECH_ON_DEVICE
                detectedLanguage = result.detectedLanguage ?: speechLanguage
                emit(
                    PipelineStage.TRANSCRIBING,
                    1f,
                    "Đã nhận dạng ${cues.size} câu từ giọng nói.",
                    cueCount = cues.size,
                )
            }
        }

        coroutineContext.ensureActive()
        val sourceLanguage = when {
            settings.sourceLanguage != SourceLanguage.AUTO -> settings.sourceLanguage
            detectedLanguage != null -> detectedLanguage
            else -> languageDetector.detect(cues.take(12).joinToString(" ") { it.text }) ?: SourceLanguage.ENGLISH
        } ?: SourceLanguage.ENGLISH

        emit(
            PipelineStage.TRANSLATING,
            0f,
            "Đang dịch ${cues.size} câu sang tiếng Việt...",
            cueCount = cues.size,
            translatedCueCount = 0,
        )
        val translations: List<String> = if (sourceLanguage == SourceLanguage.VIETNAMESE) {
            emit(
                PipelineStage.TRANSLATING,
                1f,
                "Phụ đề đã là tiếng Việt, bỏ qua bước dịch.",
                cueCount = cues.size,
                translatedCueCount = cues.size,
            )
            cues.map { it.text }
        } else {
            val translator: TranslatorEngine = when (settings.translationEngine) {
                TranslationEngine.ON_DEVICE -> MlKitTranslator()
                TranslationEngine.AI -> {
                    requireAi(settings)
                    AiTranslator(openAiClient, settings.aiBaseUrl, request.apiKey, settings.aiChatModel)
                }
            }
            val translated = try {
                translator.translate(cues.map { it.text }, sourceLanguage) { fraction ->
                    emit(
                        PipelineStage.TRANSLATING,
                        fraction,
                        "Đang dịch sang tiếng Việt... ${(fraction * 100).toInt()}%",
                        cueCount = cues.size,
                        translatedCueCount = (fraction * cues.size).toInt().coerceIn(0, cues.size),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: PipelineException) {
                throw error
            } catch (error: Exception) {
                throw PipelineException("Dịch sang tiếng Việt thất bại: ${error.message ?: "lỗi không xác định"}", error)
            }
            if (translated.size != cues.size) {
                throw PipelineException("Số câu đã dịch (${translated.size}) không khớp với phụ đề gốc (${cues.size}).")
            }
            emit(
                PipelineStage.TRANSLATING,
                1f,
                "Đã dịch ${cues.size} câu sang tiếng Việt.",
                cueCount = cues.size,
                translatedCueCount = cues.size,
            )
            translated
        }

        val cuePairs = cues.mapIndexed { index, cue ->
            CuePair(
                index = index,
                startMs = cue.startMs,
                endMs = cue.endMs,
                original = cue.text,
                translated = translations[index].trim().ifBlank { cue.text },
            )
        }
        val originalSrt = File(jobDir, "original.srt")
        originalSrt.writeText(SubtitleWriter.toSrt(cues))
        val viSrt = File(jobDir, "vi.srt")
        viSrt.writeText(
            SubtitleWriter.toSrt(
                cuePairs.map { SubtitleCue(it.startMs, it.endMs, it.translated) },
            ),
        )

        coroutineContext.ensureActive()
        emit(
            PipelineStage.SYNTHESIZING,
            0f,
            "Đang chuẩn bị giọng đọc tiếng Việt...",
            cueCount = cues.size,
            translatedCueCount = cues.size,
        )
        val ttsEngine: TtsEngine = when (settings.ttsEngine) {
            TtsEngineType.ON_DEVICE -> AndroidTtsEngine(context, settings.voiceName)
            TtsEngineType.AI -> {
                requireAi(settings)
                CloudTtsEngine(
                    client = openAiClient,
                    baseUrl = settings.aiBaseUrl,
                    apiKey = request.apiKey,
                    model = settings.aiTtsModel,
                    voice = settings.aiTtsVoice,
                    mediaEngine = mediaEngine,
                )
            }
        }
        val ttsDir = File(jobDir, "tts").apply { mkdirs() }
        val clips = mutableListOf<DubClip>()
        try {
            cuePairs.forEachIndexed { index, cue ->
                coroutineContext.ensureActive()
                val text = cue.translated.trim()
                if (text.isEmpty()) return@forEachIndexed
                val nextStart = cuePairs.getOrNull(index + 1)?.startMs
                var slotEnd = nextStart?.let { it - 60L } ?: durationMs
                slotEnd = min(slotEnd, durationMs)
                if (slotEnd <= cue.startMs + 150L) {
                    slotEnd = min(durationMs, cue.startMs + 150L)
                }
                val slotMs = (slotEnd - cue.startMs).coerceAtLeast(150L)
                var rate = TtsRatePlanner.plan(text, slotMs, settings.speechRate)
                val clipFile = File(ttsDir, String.format(Locale.US, "clip_%05d.wav", index))
                ttsEngine.synthesize(text, clipFile, rate, settings.pitch)
                var clipDuration = readClipDuration(clipFile)
                val refinedRate = TtsRatePlanner.refine(rate, clipDuration, slotMs)
                if (refinedRate != null) {
                    rate = refinedRate
                    ttsEngine.synthesize(text, clipFile, rate, settings.pitch)
                    clipDuration = readClipDuration(clipFile)
                }
                clips += DubClip(startMs = cue.startMs, slotEndMs = slotEnd, wavFile = clipFile)
                val fraction = (index + 1).toFloat() / cuePairs.size
                emit(
                    PipelineStage.SYNTHESIZING,
                    fraction * 0.90f,
                    "Đang lồng tiếng câu ${index + 1}/${cuePairs.size}...",
                    cueCount = cues.size,
                    translatedCueCount = cues.size,
                )
            }
        } finally {
            ttsEngine.close()
        }

        emit(
            PipelineStage.SYNTHESIZING,
            0.92f,
            "Đang ghép các đoạn lồng tiếng...",
            cueCount = cues.size,
            translatedCueCount = cues.size,
        )
        val dubWav = File(jobDir, "dub.wav")
        DubMixer.mix(clips, durationMs, dubWav)
        if (!dubWav.exists() || dubWav.length() <= 44L) {
            throw PipelineException("Không thể tạo tệp âm thanh lồng tiếng.")
        }
        emit(
            PipelineStage.SYNTHESIZING,
            1f,
            "Đã tạo ${clips.size} đoạn lồng tiếng.",
            cueCount = cues.size,
            translatedCueCount = cues.size,
        )

        coroutineContext.ensureActive()
        emit(
            PipelineStage.EXPORTING,
            0f,
            "Đang xuất video hoàn chỉnh...",
            cueCount = cues.size,
            translatedCueCount = cues.size,
        )
        val outputFile = File(jobDir, "output.mp4")
        val spec = ExportSpec(
            inputPath = inputPath,
            dubWavPath = dubWav.absolutePath,
            subtitlePath = viSrt.absolutePath,
            fontsDir = fontsDir.absolutePath,
            outputPath = outputFile.absolutePath,
            durationMs = durationMs,
            videoCodec = mediaInfo.videoCodec,
            width = mediaInfo.width,
            height = mediaInfo.height,
            sourceBitrate = mediaInfo.bitrate,
            hasOriginalAudio = mediaInfo.hasAudio,
            audioMode = settings.audioMode,
            originalVolumePercent = settings.originalVolumePercent,
            subtitleMode = settings.subtitleMode,
            subtitleSize = settings.subtitleSize,
        )
        mediaEngine.exportVideo(spec, durationMs) { fraction ->
            emit(
                PipelineStage.EXPORTING,
                0.02f + fraction * 0.96f,
                "Đang xuất video... ${(fraction * 100).toInt()}%",
                cueCount = cues.size,
                translatedCueCount = cues.size,
            )
        }
        if (!outputFile.exists() || outputFile.length() <= 0L) {
            throw PipelineException("Không tạo được video đầu ra.")
        }
        emit(
            PipelineStage.EXPORTING,
            1f,
            "Đã xuất video hoàn chỉnh.",
            cueCount = cues.size,
            translatedCueCount = cues.size,
        )
        val voiceLabel = when (settings.ttsEngine) {
            TtsEngineType.ON_DEVICE -> "Giọng tiếng Việt trên thiết bị"
            TtsEngineType.AI -> settings.aiTtsVoice
        }
        return PipelineResult(
            outputFile = outputFile.absolutePath,
            cues = cuePairs,
            detectedLanguage = sourceLanguage,
            subtitleSource = subtitleSource,
            voiceName = voiceLabel,
            durationMs = durationMs,
            fileSizeBytes = outputFile.length(),
        )
    }

    private fun readClipDuration(clipFile: File): Long {
        return try {
            WavParser.read(clipFile).durationMs
        } catch (error: Exception) {
            throw PipelineException("Không đọc được tệp giọng đọc đã tạo: ${error.message ?: "định dạng WAV không hợp lệ"}", error)
        }
    }

    private fun requireAi(settings: com.translatevideo.app.domain.model.AppSettings) {
        if (!settings.aiConfigured) {
            throw PipelineException(
                "Chưa cấu hình API key cho AI trực tuyến. Vào Cài đặt để nhập khóa hoặc chọn xử lý trên thiết bị.",
            )
        }
    }

    private suspend fun copySourceToLocal(request: PipelineRequest, jobDir: File): File? = withContext(Dispatchers.IO) {
        if (!request.sourceUri.startsWith("content://")) return@withContext null
        val destination = File(jobDir, "input.mp4")
        try {
            val input = context.contentResolver.openInputStream(Uri.parse(request.sourceUri)) ?: return@withContext null
            input.use { source ->
                FileOutputStream(destination).use { output -> source.copyTo(output, 1024 * 1024) }
            }
            destination.takeIf { it.length() > 0L }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    }

    private fun cleanTempFiles(jobDir: File) {
        TEMP_NAMES.forEach { name -> runCatching { File(jobDir, name).deleteRecursively() } }
    }

    companion object {
        private const val TAG = "VideoPipeline"
        private const val MAX_WHISPER_BYTES = 24L * 1024L * 1024L
        private const val WHISPER_CHUNK_SECONDS = 600
        private val TEMP_NAMES = listOf(
            "audio.pcm",
            "audio.mp3",
            "chunks",
            "tts",
            "dub.wav",
            "original.srt",
            "vi.srt",
            "embedded.srt",
            "output.mp4",
        )
    }
}
