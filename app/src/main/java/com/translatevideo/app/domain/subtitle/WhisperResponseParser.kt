package com.translatevideo.app.domain.subtitle

import com.google.gson.JsonParser
import com.translatevideo.app.domain.model.SubtitleCue
import kotlin.math.max
import kotlin.math.roundToLong

data class WhisperResult(
    val language: String?,
    val cues: List<SubtitleCue>,
)

object WhisperResponseParser {
    fun parse(responseJson: String, offsetMs: Long = 0L, chunkDurationMs: Long = 0L): WhisperResult {
        val root = runCatching { JsonParser.parseString(responseJson).asJsonObject }.getOrNull()
            ?: return WhisperResult(null, emptyList())
        val language = root.get("language")?.takeIf { !it.isJsonNull }?.asString
        val segments = root.getAsJsonArray("segments")
        val cues = mutableListOf<SubtitleCue>()
        if (segments != null && segments.size() > 0) {
            for (element in segments) {
                val obj = runCatching { element.asJsonObject }.getOrNull() ?: continue
                val text = SubtitleParser.cleanText(obj.get("text")?.asString.orEmpty())
                if (text.isBlank()) continue
                val start = ((obj.get("start")?.asDouble ?: 0.0) * 1000.0).roundToLong() + offsetMs
                val end = ((obj.get("end")?.asDouble ?: 0.0) * 1000.0).roundToLong() + offsetMs
                if (end > start) cues += SubtitleCue(start, max(start + 200L, end), text)
            }
        }
        if (cues.isEmpty()) {
            val text = SubtitleParser.cleanText(root.get("text")?.asString.orEmpty())
            if (text.isNotBlank()) {
                val duration = if (chunkDurationMs > 0) chunkDurationMs else max(2_000L, text.length * 70L)
                cues += splitPlainText(text, offsetMs, offsetMs + duration)
            }
        }
        return WhisperResult(language, cues.sortedBy { it.startMs })
    }

    private fun splitPlainText(text: String, startMs: Long, endMs: Long): List<SubtitleCue> {
        val sentences = Regex("""[^.!?。！？]+[.!?。！？]?""").findAll(text)
            .map { it.value.trim() }
            .filter { it.isNotBlank() }
            .toList()
            .ifEmpty { listOf(text) }
        val totalChars = sentences.sumOf { it.length }.coerceAtLeast(1)
        val totalDuration = max(500L, endMs - startMs)
        var cursor = startMs
        val result = mutableListOf<SubtitleCue>()
        sentences.forEachIndexed { index, sentence ->
            val isLast = index == sentences.lastIndex
            val duration = if (isLast) endMs - cursor else (totalDuration * sentence.length / totalChars).coerceAtLeast(300L)
            val end = if (isLast) endMs else (cursor + duration).coerceAtMost(endMs)
            if (end > cursor) {
                result += SubtitleCue(cursor, end, sentence)
                cursor = end
            }
        }
        return result
    }
}
