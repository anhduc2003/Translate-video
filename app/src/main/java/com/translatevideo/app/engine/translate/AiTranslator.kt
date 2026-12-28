package com.translatevideo.app.engine.translate

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.pipeline.TranslationJsonParser
import com.translatevideo.app.domain.pipeline.TranslatorEngine
import com.translatevideo.app.engine.network.ApiException
import com.translatevideo.app.engine.network.OpenAiClient
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

class AiTranslator(
    private val client: OpenAiClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : TranslatorEngine {
    override suspend fun translate(
        texts: List<String>,
        sourceLanguage: SourceLanguage,
        onProgress: (Float) -> Unit,
    ): List<String> {
        if (texts.isEmpty()) return emptyList()
        val result = ArrayList<String>(texts.size)
        val batches = buildBatches(texts)
        var processed = 0
        for (batch in batches) {
            coroutineContext.ensureActive()
            val payload = JsonArray().apply {
                batch.forEachIndexed { index, text ->
                    add(JsonObject().apply {
                        addProperty("id", processed + index)
                        addProperty("text", text)
                    })
                }
            }
            val languageHint = if (sourceLanguage == SourceLanguage.AUTO) {
                "Detect the source language automatically."
            } else {
                "The source language is ${sourceLanguage.label} (${sourceLanguage.code})."
            }
            val systemPrompt = "You are a professional subtitle translator and dubbing script writer. " +
                "Translate every subtitle cue into natural, conversational Vietnamese suitable for voice-over. " +
                "Preserve meaning, tone, names, numbers, and punctuation. Keep each translation concise enough " +
                "to be spoken naturally in its time slot. Do not merge, split, omit, or reorder cues. " +
                "Return ONLY valid JSON, with no markdown fences or commentary."
            val userPrompt = "$languageHint\n" +
                "Translate the following subtitle cues into Vietnamese. " +
                "Return a JSON object with a 'translations' array containing one object per cue in the same order: " +
                "{\"translations\":[{\"id\":0,\"text\":\"Bản dịch tiếng Việt\"}]}.\n\n" +
                payload.toString()
            val content = try {
                client.chatCompletion(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                )
            } catch (error: ApiException) {
                throw PipelineException(error.message ?: "Dịch bằng AI thất bại.", error)
            }
            val translations = try {
                TranslationJsonParser.parse(content, batch.size)
            } catch (error: IllegalArgumentException) {
                throw PipelineException(error.message ?: "AI trả về dữ liệu không hợp lệ.", error)
            }
            result += translations
            processed += batch.size
            onProgress(processed.toFloat() / texts.size)
        }
        return result
    }

    private fun buildBatches(texts: List<String>): List<List<String>> {
        val batches = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var currentChars = 0
        for (text in texts) {
            val length = text.length
            if (current.isNotEmpty() && (current.size >= MAX_BATCH_ITEMS || currentChars + length > MAX_BATCH_CHARS)) {
                batches += current
                current = mutableListOf()
                currentChars = 0
            }
            current += text
            currentChars += length
        }
        if (current.isNotEmpty()) batches += current
        return batches
    }

    companion object {
        private const val MAX_BATCH_ITEMS = 20
        private const val MAX_BATCH_CHARS = 3_000
    }
}
