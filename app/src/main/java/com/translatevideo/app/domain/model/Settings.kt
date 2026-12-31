package com.translatevideo.app.domain.model

data class VoskModelSpec(
    val directoryName: String,
    val url: String,
    val approximateSizeMb: Int,
)

enum class SourceLanguage(
    val code: String,
    val label: String,
    val voskModel: VoskModelSpec? = null,
    val mlkitLanguage: String? = null,
) {
    AUTO("auto", "Tự động", null, null),
    VIETNAMESE(
        "vi",
        "Tiếng Việt",
        VoskModelSpec(
            "vosk-model-small-vn-0.4",
            "https://alphacephei.com/vosk/models/vosk-model-small-vn-0.4.zip",
            33,
        ),
        "vi",
    ),
    ENGLISH(
        "en",
        "Tiếng Anh",
        VoskModelSpec(
            "vosk-model-small-en-us-0.15",
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
            41,
        ),
        "en",
    ),
    CHINESE(
        "zh",
        "Tiếng Trung",
        VoskModelSpec(
            "vosk-model-small-cn-0.22",
            "https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip",
            42,
        ),
        "zh",
    ),
    JAPANESE(
        "ja",
        "Tiếng Nhật",
        VoskModelSpec(
            "vosk-model-small-ja-0.22",
            "https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip",
            48,
        ),
        "ja",
    ),
    KOREAN(
        "ko",
        "Tiếng Hàn",
        VoskModelSpec(
            "vosk-model-small-ko-0.22",
            "https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip",
            82,
        ),
        "ko",
    ),
    FRENCH(
        "fr",
        "Tiếng Pháp",
        VoskModelSpec(
            "vosk-model-small-fr-0.22",
            "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip",
            41,
        ),
        "fr",
    ),
    GERMAN(
        "de",
        "Tiếng Đức",
        VoskModelSpec(
            "vosk-model-small-de-0.15",
            "https://alphacephei.com/vosk/models/vosk-model-small-de-0.15.zip",
            45,
        ),
        "de",
    ),
    SPANISH(
        "es",
        "Tiếng Tây Ban Nha",
        VoskModelSpec(
            "vosk-model-small-es-0.42",
            "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip",
            39,
        ),
        "es",
    ),
    ;

    val isVietnamese: Boolean get() = this == VIETNAMESE

    companion object {
        fun fromCode(code: String?): SourceLanguage? {
            if (code.isNullOrBlank()) return null
            val normalized = code.trim().lowercase()
            return entries.firstOrNull { it != AUTO && it.code == normalized }
                ?: when {
                    normalized.startsWith("chinese") || normalized.startsWith("mandarin") ||
                        normalized.startsWith("zh") || normalized == "chi" || normalized == "zho" -> CHINESE
                    normalized.startsWith("english") || normalized.startsWith("en") || normalized == "eng" -> ENGLISH
                    normalized.startsWith("vietnamese") || normalized.startsWith("vi") || normalized == "vie" -> VIETNAMESE
                    normalized.startsWith("japanese") || normalized.startsWith("ja") || normalized == "jpn" -> JAPANESE
                    normalized.startsWith("korean") || normalized.startsWith("ko") || normalized == "kor" -> KOREAN
                    normalized.startsWith("french") || normalized.startsWith("franc") ||
                        normalized.startsWith("fr") || normalized == "fre" || normalized == "fra" -> FRENCH
                    normalized.startsWith("german") || normalized.startsWith("deutsch") ||
                        normalized.startsWith("de") || normalized == "ger" || normalized == "deu" -> GERMAN
                    normalized.startsWith("spanish") || normalized.startsWith("espa") ||
                        normalized.startsWith("es") || normalized == "spa" -> SPANISH
                    else -> null
                }
        }
    }
}

enum class TranslationEngine(val label: String) {
    ON_DEVICE("Trên thiết bị"),
    AI("AI trực tuyến"),
}

enum class SpeechEngine(val label: String) {
    ON_DEVICE("Trên thiết bị"),
    AI("AI trực tuyến"),
}

enum class TtsEngineType(val label: String) {
    ON_DEVICE("Giọng thiết bị"),
    AI("Giọng AI"),
}

enum class OcrEngineType(val label: String) {
    NONE("Không OCR"),
    ML_KIT("ML Kit Text Recognition"),
    TESSERACT("Tesseract OCR"),
}

enum class SubtitleHandlingMode(val label: String) {
    KEEP("Giữ nguyên phụ đề gốc"),
    BLUR("Che mờ khu vực phụ đề"),
    HIDE("Xóa/hide khu vực phụ đề"),
    REPLACE("Thay thế toàn bộ bởi phụ đề mới"),
}

enum class DubbingQuality(val label: String) {
    STANDARD("Chuẩn"),
    HIGH("Chất lượng cao"),
}

enum class AudioMode(val label: String) {
    MIX("Lồng tiếng + giữ âm gốc"),
    REPLACE("Thay thế âm gốc"),
}

enum class SubtitleMode(val label: String) {
    BURN_IN("Ghi cứng vào video"),
    SOFT("Track phụ đề mềm"),
    BOTH("Ghi cứng + track mềm"),
    NONE("Không xuất phụ đề"),
}

enum class SubtitleSize(val label: String, val fontSize: Int) {
    SMALL("Nhỏ", 16),
    MEDIUM("Vừa", 19),
    LARGE("Lớn", 23),
}

data class AppSettings(
    val sourceLanguage: SourceLanguage = SourceLanguage.AUTO,
    val translationEngine: TranslationEngine = TranslationEngine.ON_DEVICE,
    val speechEngine: SpeechEngine = SpeechEngine.ON_DEVICE,
    val ttsEngine: TtsEngineType = TtsEngineType.ON_DEVICE,
    val ocrEngine: OcrEngineType = OcrEngineType.NONE,
    val subtitleHandling: SubtitleHandlingMode = SubtitleHandlingMode.KEEP,
    val dubbingQuality: DubbingQuality = DubbingQuality.STANDARD,
    val audioMode: AudioMode = AudioMode.MIX,
    val originalVolumePercent: Int = 18,
    val subtitleMode: SubtitleMode = SubtitleMode.BURN_IN,
    val subtitleSize: SubtitleSize = SubtitleSize.MEDIUM,
    val voiceName: String? = null,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val aiBaseUrl: String = "https://api.openai.com/v1",
    val aiChatModel: String = "gpt-4o-mini",
    val aiWhisperModel: String = "whisper-1",
    val aiTtsModel: String = "gpt-4o-mini-tts",
    val aiTtsVoice: String = "nova",
    val hasApiKey: Boolean = false,
) {
    val usesAi: Boolean
        get() = translationEngine == TranslationEngine.AI ||
            speechEngine == SpeechEngine.AI ||
            ttsEngine == TtsEngineType.AI

    val aiConfigured: Boolean
        get() = aiBaseUrl.isNotBlank() && (hasApiKey || aiBaseUrl.isLocalEndpoint())

    private fun String.isLocalEndpoint(): Boolean {
        val uri = runCatching { java.net.URI(trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "10.0.2.2" || host == "localhost" || host == "127.0.0.1"
    }
}
