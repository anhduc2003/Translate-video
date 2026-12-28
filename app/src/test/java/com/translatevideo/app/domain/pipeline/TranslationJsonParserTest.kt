package com.translatevideo.app.domain.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TranslationJsonParserTest {
    @Test
    fun parsesObjectWithTranslationsArray() {
        val content = """{"translations":[{"id":0,"text":"Xin chào"},{"id":1,"text":"Tạm biệt"}]}"""
        assertEquals(listOf("Xin chào", "Tạm biệt"), TranslationJsonParser.parse(content, 2))
    }

    @Test
    fun parsesFencedJsonAndPlainStringArray() {
        val content = "```json\n[\"Một\", \"Hai\", \"Ba\"]\n```"
        assertEquals(listOf("Một", "Hai", "Ba"), TranslationJsonParser.parse(content, 3))
    }

    @Test
    fun parsesObjectsWithTranslationKeyAndCleansWhitespace() {
        val content = """{"subtitles":[{"translation":"  Câu   một  "},{"translation":"Câu hai"}]}"""
        assertEquals(listOf("Câu một", "Câu hai"), TranslationJsonParser.parse(content, 2))
    }

    @Test
    fun fallsBackToNumberedLines() {
        val content = "1. Xin chào\n2) Tạm biệt\n3: Hẹn gặp lại"
        assertEquals(listOf("Xin chào", "Tạm biệt", "Hẹn gặp lại"), TranslationJsonParser.parse(content, 3))
    }

    @Test
    fun parsesUnfencedArrayOfTranslationObjects() {
        val content = """[{"text":"Một"},{"text":"Hai"}]"""
        assertEquals(listOf("Một", "Hai"), TranslationJsonParser.parse(content, 2))
    }

    @Test
    fun parsesSingleElementArrayWithoutTreatingJsonAsText() {
        val content = """[{"text":"Một"}]"""
        assertEquals(listOf("Một"), TranslationJsonParser.parse(content, 1))
    }

    @Test
    fun throwsWhenCountDoesNotMatch() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            TranslationJsonParser.parse("""{"translations":["Chỉ một câu"]}""", 2)
        }
        assertEquals(true, error.message!!.contains("cần 2 câu"))
    }
}
