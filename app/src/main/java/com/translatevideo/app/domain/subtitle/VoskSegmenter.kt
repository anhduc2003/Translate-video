package com.translatevideo.app.domain.subtitle

import com.google.gson.JsonParser
import com.translatevideo.app.domain.model.SubtitleCue
import com.translatevideo.app.domain.model.WordToken
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToLong

object VoskResultParser {
    fun parseWords(json: String): List<WordToken> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            val array = root.getAsJsonArray("result") ?: return emptyList()
            array.mapNotNull { element ->
                val obj = element.asJsonObject
                val word = obj.get("word")?.asString?.trim().orEmpty()
                if (word.isBlank()) return@mapNotNull null
                val start = obj.get("start")?.asDouble ?: 0.0
                val end = obj.get("end")?.asDouble ?: start
                val conf = obj.get("conf")?.asDouble?.toFloat() ?: 1f
                WordToken(
                    word = word,
                    startMs = (start * 1000.0).roundToLong().coerceAtLeast(0L),
                    endMs = (end * 1000.0).roundToLong().coerceAtLeast((start * 1000.0).roundToLong()),
                    confidence = conf,
                )
            }
        }.getOrDefault(emptyList())
    }

    fun parseText(json: String): String {
        if (json.isBlank()) return ""
        return runCatching {
            JsonParser.parseString(json).asJsonObject.get("text")?.asString.orEmpty().trim()
        }.getOrDefault("")
    }
}

object VoskSegmenter {
    fun segment(
        words: List<WordToken>,
        durationMs: Long,
        maxGapMs: Long = 700L,
        maxDurationMs: Long = 6_000L,
        maxChars: Int = 90,
    ): List<SubtitleCue> {
        val usable = words
            .filter { it.word.isNotBlank() }
            .map { word ->
                val start = word.startMs.coerceAtLeast(0L)
                val end = if (durationMs > 0) word.endMs.coerceIn(start, durationMs) else word.endMs.coerceAtLeast(start)
                word.copy(word = word.word.trim(), startMs = start, endMs = end)
            }
            .sortedBy { it.startMs }
        if (usable.isEmpty()) return emptyList()

        data class Draft(val startMs: Long, val endMs: Long, val text: String)

        val drafts = mutableListOf<Draft>()
        var currentStart = usable.first().startMs
        var currentEnd = usable.first().endMs
        val currentWords = mutableListOf<String>()

        fun flush() {
            if (currentWords.isEmpty()) return
            var text = currentWords.joinToString(" ").replace(Regex("\\s+"), " ").trim()
            if (text.isNotEmpty()) {
                text = text.replaceFirstChar { char ->
                    if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString()
                }
                val last = text.last()
                if (last.isLetterOrDigit()) text += "."
            }
            drafts += Draft(currentStart, currentEnd, text)
            currentWords.clear()
        }

        for (word in usable) {
            if (currentWords.isEmpty()) {
                currentStart = word.startMs
                currentEnd = word.endMs
                currentWords += word.word
                continue
            }
            val gap = word.startMs - currentEnd
            val projectedDuration = word.endMs - currentStart
            val projectedLength = currentWords.sumOf { it.length } + currentWords.size + word.word.length
            val previousText = currentWords.lastOrNull().orEmpty()
            val sentenceEnded = previousText.endsWith(".") || previousText.endsWith("?") || previousText.endsWith("!")
            if (gap > maxGapMs || projectedDuration > maxDurationMs || projectedLength > maxChars || (sentenceEnded && currentWords.size >= 4)) {
                flush()
                currentStart = word.startMs
                currentEnd = word.endMs
                currentWords += word.word
            } else {
                currentWords += word.word
                currentEnd = maxOf(currentEnd, word.endMs)
            }
        }
        flush()

        val cues = mutableListOf<SubtitleCue>()
        drafts.forEachIndexed { index, draft ->
            val nextStart = drafts.getOrNull(index + 1)?.startMs
            var end = draft.endMs + 180L
            if (nextStart != null) end = min(end, nextStart - 40L)
            if (durationMs > 0) end = min(end, durationMs)
            end = maxOf(end, draft.startMs + 250L)
            if (durationMs > 0) end = min(end, durationMs)
            if (end > draft.startMs) {
                cues += SubtitleCue(draft.startMs, end, draft.text)
            }
        }
        return cues
    }
}
