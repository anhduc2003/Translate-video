package com.translatevideo.app.domain.pipeline

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

object TranslationJsonParser {
    fun parse(content: String, expectedCount: Int): List<String> {
        if (expectedCount <= 0) return emptyList()
        val candidate = extractJsonCandidate(content)
        val parsed = runCatching { JsonParser.parseString(candidate) }.getOrNull()
        val values = when (parsed) {
            is JsonObject -> extractFromObject(parsed)
            is JsonArray -> extractFromArray(parsed)
            else -> emptyList()
        }
        if (values.size == expectedCount) {
            return values.map { cleanTranslation(it) }
        }
        val lines = content.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { it.replace(Regex("""^\d+[.):\-]\s*"""), "").trim('"', '\'', ' ') }
            .filter { it.isNotBlank() }
        if (lines.size == expectedCount) {
            return lines.map { cleanTranslation(it) }
        }
        throw IllegalArgumentException("AI trả về ${values.size} câu, cần ${expectedCount} câu. Vui lòng thử lại.")
    }

    private fun extractJsonCandidate(content: String): String {
        val fenced = Regex("""```(?:json)?\s*([\s\S]*?)```""").find(content)?.groupValues?.getOrNull(1)?.trim()
        if (!fenced.isNullOrBlank()) return fenced
        val trimmed = content.trim()
        if (runCatching { JsonParser.parseString(trimmed) }.isSuccess) return trimmed
        val objectStart = trimmed.indexOf('{')
        val arrayStart = trimmed.indexOf('[')
        return when {
            objectStart >= 0 && (arrayStart < 0 || objectStart < arrayStart) -> {
                val objectEnd = trimmed.lastIndexOf('}')
                if (objectEnd > objectStart) trimmed.substring(objectStart, objectEnd + 1) else trimmed
            }
            arrayStart >= 0 -> {
                val arrayEnd = trimmed.lastIndexOf(']')
                if (arrayEnd > arrayStart) trimmed.substring(arrayStart, arrayEnd + 1) else trimmed
            }
            else -> trimmed
        }
    }

    private fun extractFromObject(obj: JsonObject): List<String> {
        val array = obj.getAsJsonArray("translations")
            ?: obj.getAsJsonArray("subtitles")
            ?: obj.getAsJsonArray("result")
            ?: return emptyList()
        return extractFromArray(array)
    }

    private fun extractFromArray(array: JsonArray): List<String> {
        val result = mutableListOf<String>()
        for (element in array) {
            val value = extractValue(element)
            if (value != null) result += value
        }
        return result
    }

    private fun extractValue(element: JsonElement): String? {
        if (element.isJsonPrimitive) return element.asString
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            for (key in listOf("text", "translation", "translated", "vi", "value")) {
                val value = obj.get(key)
                if (value != null && value.isJsonPrimitive) return value.asString
            }
        }
        return null
    }

    private fun cleanTranslation(raw: String): String {
        var text = raw.trim()
        if (text.length >= 2) {
            val first = text.first()
            val last = text.last()
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                text = text.substring(1, text.length - 1).trim()
            }
        }
        return text.replace(Regex("""\s+"""), " ").trim()
    }
}
