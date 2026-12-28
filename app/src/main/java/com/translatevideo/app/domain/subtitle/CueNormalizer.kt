package com.translatevideo.app.domain.subtitle

import com.translatevideo.app.domain.model.SubtitleCue
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

object CueNormalizer {
    fun normalize(
        cues: List<SubtitleCue>,
        durationMs: Long,
        maxChars: Int = 110,
        maxDurationMs: Long = 7_000L,
        minDurationMs: Long = 350L,
    ): List<SubtitleCue> {
        if (cues.isEmpty()) return emptyList()
        val limit = if (durationMs > 0) durationMs else Long.MAX_VALUE
        val cleaned = cues.mapNotNull { cue ->
            val text = SubtitleParser.cleanText(cue.text)
            if (text.isBlank()) return@mapNotNull null
            var start = cue.startMs.coerceIn(0L, limit)
            var end = cue.endMs.coerceIn(0L, limit)
            if (end <= start) {
                end = min(limit, start + minDurationMs)
            }
            if (end <= start) return@mapNotNull null
            SubtitleCue(start, end, text)
        }.sortedWith(compareBy<SubtitleCue> { it.startMs }.thenBy { it.endMs })

        val nonOverlapping = mutableListOf<SubtitleCue>()
        for (cue in cleaned) {
            var current = cue
            val last = nonOverlapping.lastOrNull()
            if (last != null && current.startMs < last.endMs) {
                val trimmedEnd = current.startMs
                if (trimmedEnd - last.startMs >= 300L) {
                    nonOverlapping[nonOverlapping.lastIndex] = last.copy(endMs = trimmedEnd)
                } else {
                    val mergedText = (last.text + " " + current.text).trim()
                    val mergedEnd = max(last.endMs, current.endMs)
                    if (mergedText.length <= maxChars && mergedEnd - last.startMs <= maxDurationMs) {
                        nonOverlapping[nonOverlapping.lastIndex] = last.copy(endMs = mergedEnd, text = mergedText)
                        continue
                    }
                    current = current.copy(startMs = last.endMs)
                    if (current.endMs <= current.startMs) continue
                }
            }
            nonOverlapping += current
        }

        val result = mutableListOf<SubtitleCue>()
        for (cue in nonOverlapping) {
            result += splitIfNeeded(cue, maxChars, maxDurationMs, minDurationMs)
        }
        return result.sortedBy { it.startMs }
    }

    private fun splitIfNeeded(
        cue: SubtitleCue,
        maxChars: Int,
        maxDurationMs: Long,
        minDurationMs: Long,
    ): List<SubtitleCue> {
        val duration = cue.endMs - cue.startMs
        if (cue.text.length <= maxChars && duration <= maxDurationMs) return listOf(cue)
        val words = cue.text.split(" ").filter { it.isNotBlank() }
        if (words.size <= 1) return listOf(cue)

        val byChars = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= maxChars) {
                current.append(' ').append(word)
            } else {
                byChars += current.toString()
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) byChars += current.toString()

        val targetCount = max(byChars.size, ceil(duration.toDouble() / maxDurationMs.toDouble()).toInt()).coerceAtLeast(1)
        val chunks = byChars.toMutableList()
        while (chunks.size < targetCount) {
            val index = chunks.indices.maxByOrNull { chunks[it].length } ?: break
            val wordsInChunk = chunks[index].split(" ")
            if (wordsInChunk.size <= 1) break
            val mid = wordsInChunk.size / 2
            val first = wordsInChunk.subList(0, mid).joinToString(" ")
            val second = wordsInChunk.subList(mid, wordsInChunk.size).joinToString(" ")
            chunks[index] = first
            chunks.add(index + 1, second)
        }
        if (chunks.size <= 1) return listOf(cue)
        if (duration < chunks.size) return listOf(cue)
        val minChunkDuration = min(minDurationMs, max(1L, duration / chunks.size)).coerceAtLeast(1L)

        val totalChars = chunks.sumOf { it.length }.coerceAtLeast(1)
        val result = mutableListOf<SubtitleCue>()
        var cursor = cue.startMs
        var remainingChars = totalChars
        chunks.forEachIndexed { index, chunk ->
            val isLast = index == chunks.lastIndex
            val remainingDuration = cue.endMs - cursor
            val remainingChunks = chunks.size - index
            val proportional = (duration.toDouble() * chunk.length / totalChars).roundToLong()
            val chunkDuration = if (isLast) {
                remainingDuration
            } else {
                max(minChunkDuration, proportional).coerceAtMost(
                    max(minChunkDuration, remainingDuration - minChunkDuration * (remainingChunks - 1)),
                )
            }
            val end = if (isLast) cue.endMs else min(cue.endMs, cursor + chunkDuration)
            if (end > cursor) {
                result += SubtitleCue(cursor, end, chunk)
                cursor = end
            }
            remainingChars -= chunk.length
        }
        return if (result.isEmpty()) listOf(cue) else result
    }
}
