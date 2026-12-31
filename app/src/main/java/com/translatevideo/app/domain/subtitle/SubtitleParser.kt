package com.translatevideo.app.domain.subtitle

import com.translatevideo.app.domain.model.SubtitleCue
import java.util.Locale

object SubtitleParser {
    fun parse(content: String): List<SubtitleCue> {
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val trimmed = normalized.trimStart()
        return when {
            trimmed.startsWith("WEBVTT", ignoreCase = true) -> parseVtt(normalized)
            trimmed.contains("[Events]", ignoreCase = true) || trimmed.contains("[Script Info]", ignoreCase = true) -> parseAss(normalized)
            else -> parseSrt(normalized)
        }.sortedBy { it.startMs }
    }

    fun parseSrt(content: String): List<SubtitleCue> {
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split(Regex("\n\\s*\n"))
        val cues = mutableListOf<SubtitleCue>()
        val timingRegex = Regex(
            """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""",
        )
        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val timingIndex = lines.indexOfFirst { timingRegex.containsMatchIn(it) }
            if (timingIndex < 0) continue
            val match = timingRegex.find(lines[timingIndex]) ?: continue
            val startMs = timestampMs(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
            val endMs = timestampMs(match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8])
            val text = cleanText(lines.drop(timingIndex + 1).joinToString(" "))
            if (text.isNotBlank()) {
                cues += SubtitleCue(startMs = startMs, endMs = endMs, text = text)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    fun parseVtt(content: String): List<SubtitleCue> {
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split(Regex("\n\\s*\n"))
        val cues = mutableListOf<SubtitleCue>()
        val timingRegex = Regex(
            """((?:\d{1,2}:)?\d{2}:\d{2}\.\d{3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}\.\d{3})""",
        )
        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val first = lines.first().trim()
            if (first.startsWith("WEBVTT") || first.startsWith("NOTE") || first.startsWith("STYLE") || first.startsWith("REGION")) {
                continue
            }
            val timingIndex = lines.indexOfFirst { timingRegex.containsMatchIn(it) }
            if (timingIndex < 0) continue
            val match = timingRegex.find(lines[timingIndex]) ?: continue
            val startMs = vttTimestampMs(match.groupValues[1])
            val endMs = vttTimestampMs(match.groupValues[2])
            val text = cleanText(lines.drop(timingIndex + 1).joinToString(" "))
            if (text.isNotBlank()) {
                cues += SubtitleCue(startMs = startMs, endMs = endMs, text = text)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    fun parseAss(content: String): List<SubtitleCue> {
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val cues = mutableListOf<SubtitleCue>()
        var inEvents = false
        for (rawLine in normalized.lines()) {
            val line = rawLine.trim()
            if (line.startsWith("[") && line.endsWith("]")) {
                inEvents = line.equals("[Events]", ignoreCase = true)
                continue
            }
            if (!inEvents) continue
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = line.substringAfter(':').trimStart()
            val parts = payload.split(",", limit = 10)
            if (parts.size < 10) continue
            val startMs = assTimestampMs(parts[1].trim())
            val endMs = assTimestampMs(parts[2].trim())
            val text = cleanText(parts[9])
            if (text.isNotBlank()) {
                cues += SubtitleCue(startMs = startMs, endMs = endMs, text = text)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    fun cleanText(raw: String): String {
        var text = raw
        text = text.replace(Regex("\\{[^}]*\\}"), " ")
        text = text.replace(Regex("<[^>]+>"), " ")
        text = text.replace("\\N", " ").replace("\\n", " ").replace("\\h", " ")
        text = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        text = text.replace(Regex("\\s+"), " ").trim()
        return text
    }

    private fun timestampMs(hours: String, minutes: String, seconds: String, millis: String): Long {
        val ms = millis.padEnd(3, '0').take(3).toLong()
        return hours.toLong() * 3_600_000L +
            minutes.toLong() * 60_000L +
            seconds.toLong() * 1_000L +
            ms
    }

    private fun vttTimestampMs(value: String): Long {
        val parts = value.split(":")
        return when (parts.size) {
            3 -> timestampMs(parts[0], parts[1], parts[2].substringBefore('.'), parts[2].substringAfter('.', "0"))
            2 -> timestampMs("0", parts[0], parts[1].substringBefore('.'), parts[1].substringAfter('.', "0"))
            else -> 0L
        }
    }

    private fun assTimestampMs(value: String): Long {
        val match = Regex("""(\d+):(\d{2}):(\d{2})[.](\d{1,3})""").find(value) ?: return 0L
        return timestampMs(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
    }
}

object SubtitleWriter {
    fun toSrt(cues: List<SubtitleCue>, wrap: Boolean = true, maxCharsPerLine: Int = 44): String {
        val builder = StringBuilder()
        cues.forEachIndexed { index, cue ->
            val text = if (wrap) wrapText(cue.text, maxCharsPerLine).joinToString("\n") else cue.text
            builder.append(index + 1).append('\n')
            builder.append(formatTimestamp(cue.startMs)).append(" --> ").append(formatTimestamp(cue.endMs)).append('\n')
            builder.append(text).append("\n\n")
        }
        return builder.toString().trimEnd() + "\n"
    }

    fun formatTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun wrapText(text: String, maxCharsPerLine: Int = 44): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxCharsPerLine) return listOf(clean)
        val words = clean.split(" ")
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= maxCharsPerLine) {
                current.append(' ').append(word)
            } else {
                lines += current.toString()
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines
    }
}
