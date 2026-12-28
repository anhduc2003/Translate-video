package com.translatevideo.app.engine.translate

import com.google.mlkit.common.MlKitException
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.pipeline.TranslatorEngine
import com.translatevideo.app.engine.util.awaitResult
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

class MlKitTranslator : TranslatorEngine {
    override suspend fun translate(
        texts: List<String>,
        sourceLanguage: SourceLanguage,
        onProgress: (Float) -> Unit,
    ): List<String> {
        if (texts.isEmpty()) return emptyList()
        val sourceCode = sourceLanguage.mlkitLanguage
            ?: throw PipelineException("Ngôn ngữ ${sourceLanguage.label} chưa được hỗ trợ dịch trên thiết bị. Hãy chọn AI trực tuyến trong Cài đặt.")
        if (sourceCode == TranslateLanguage.VIETNAMESE) return texts

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(TranslateLanguage.VIETNAMESE)
            .build()
        val translator = Translation.getClient(options)
        try {
            onProgress(0f)
            try {
                translator.downloadModelIfNeeded().awaitResult()
            } catch (error: MlKitException) {
                throw PipelineException(
                    "Không thể chuẩn bị mô hình dịch tiếng Việt trên thiết bị. Cần kết nối mạng một lần để tải mô hình, sau đó có thể dịch ngoại tuyến.",
                    error,
                )
            }
            val cache = mutableMapOf<String, String>()
            val result = ArrayList<String>(texts.size)
            texts.forEachIndexed { index, raw ->
                coroutineContext.ensureActive()
                val text = raw.trim()
                if (text.isEmpty()) {
                    result += ""
                } else {
                    val translated = cache.getOrPut(text) {
                        try {
                            translator.translate(text).awaitResult()
                        } catch (error: MlKitException) {
                            throw PipelineException("Không thể dịch câu phụ đề trên thiết bị: ${error.message ?: "lỗi ML Kit"}", error)
                        }
                    }
                    result += translated.replace(Regex("""\s+"""), " ").trim().ifBlank { text }
                }
                onProgress(0.05f + 0.95f * (index + 1) / texts.size)
            }
            return result
        } finally {
            runCatching { translator.close() }
        }
    }
}
