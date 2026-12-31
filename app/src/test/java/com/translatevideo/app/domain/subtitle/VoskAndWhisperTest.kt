package com.translatevideo.app.domain.subtitle

import com.translatevideo.app.domain.model.WordToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoskAndWhisperTest {
    @Test
    fun parsesVoskWordsJson() {
        val json = """
            {"result":[{"conf":0.92,"start":0.5,"end":0.9,"word":"hello"},{"conf":0.8,"start":1.0,"end":1.4,"word":"world"}],"text":"hello world"}
        """.trimIndent()
        val words = VoskResultParser.parseWords(json)
        assertEquals(2, words.size)
        assertEquals(WordToken("hello", 500, 900, 0.92f), words[0])
        assertEquals(WordToken("world", 1_000, 1_400, 0.8f), words[1])
        assertEquals("hello world", VoskResultParser.parseText(json))
    }

    @Test
    fun segmentsWordsOnPausesAndCapitalizes() {
        val words = listOf(
            WordToken("hello", 0, 400),
            WordToken("world", 450, 900),
            WordToken("again", 1_800, 2_200),
        )
        val cues = VoskSegmenter.segment(words, durationMs = 5_000)
        assertEquals(2, cues.size)
        assertEquals("Hello world.", cues[0].text)
        assertEquals(0, cues[0].startMs)
        assertTrue(cues[0].endMs <= 1_800)
        assertEquals("Again.", cues[1].text)
        assertEquals(1_800, cues[1].startMs)
    }

    @Test
    fun splitsWordsWhenCueGetsTooLong() {
        val words = (0 until 12).map { index ->
            WordToken("word$index", index * 500L, index * 500L + 400L)
        }
        val cues = VoskSegmenter.segment(words, durationMs = 10_000, maxDurationMs = 2_000, maxChars = 40)
        assertTrue(cues.size >= 3)
        assertTrue(cues.all { it.endMs - it.startMs <= 2_300 })
    }

    @Test
    fun parsesWhisperVerboseJsonWithOffset() {
        val json = """
            {"language":"en","segments":[{"start":0.0,"end":2.5,"text":" Hello there. "},{"start":3.0,"end":4.2,"text":"General Kenobi."}]}
        """.trimIndent()
        val result = WhisperResponseParser.parse(json, offsetMs = 600_000, chunkDurationMs = 600_000)
        assertEquals("en", result.language)
        assertEquals(2, result.cues.size)
        assertEquals(600_000, result.cues[0].startMs)
        assertEquals(602_500, result.cues[0].endMs)
        assertEquals("Hello there.", result.cues[0].text)
        assertEquals(603_000, result.cues[1].startMs)
    }

    @Test
    fun fallsBackToPlainTextWhenSegmentsMissing() {
        val json = """{"text":"First sentence. Second sentence! Third one?"}"""
        val result = WhisperResponseParser.parse(json, offsetMs = 1_000, chunkDurationMs = 10_000)
        assertEquals(3, result.cues.size)
        assertEquals(1_000, result.cues.first().startMs)
        assertEquals(11_000, result.cues.last().endMs)
        assertEquals("First sentence.", result.cues[0].text)
        assertTrue(result.cues.all { it.endMs > it.startMs })
    }
}
