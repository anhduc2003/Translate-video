package com.translatevideo.app.domain.subtitle

import com.translatevideo.app.domain.model.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CueNormalizerTest {
    @Test
    fun clampsCuesToDurationAndDropsEmptyText() {
        val cues = listOf(
            SubtitleCue(-500, 1_000, "  Hello  "),
            SubtitleCue(1_000, 1_000, "Zero length"),
            SubtitleCue(2_000, 9_000, "   "),
            SubtitleCue(4_000, 8_000, "Late"),
        )
        val result = CueNormalizer.normalize(cues, durationMs = 5_000)
        assertEquals(3, result.size)
        assertEquals(0, result[0].startMs)
        assertEquals(1_000, result[0].endMs)
        assertEquals("Hello", result[0].text)
        assertTrue(result.all { it.startMs >= 0 && it.endMs <= 5_000 })
    }

    @Test
    fun trimsOverlapWhenPreviousCueIsLongEnough() {
        val cues = listOf(
            SubtitleCue(0, 2_000, "First"),
            SubtitleCue(1_500, 3_000, "Second"),
        )
        val result = CueNormalizer.normalize(cues, durationMs = 5_000)
        assertEquals(2, result.size)
        assertEquals(1_500, result[0].endMs)
        assertEquals(1_500, result[1].startMs)
        assertEquals(3_000, result[1].endMs)
    }

    @Test
    fun mergesTinyOverlappingCues() {
        val cues = listOf(
            SubtitleCue(0, 500, "Hello"),
            SubtitleCue(200, 1_200, "world"),
        )
        val result = CueNormalizer.normalize(cues, durationMs = 5_000)
        assertEquals(1, result.size)
        assertEquals("Hello world", result[0].text)
        assertEquals(1_200, result[0].endMs)
    }

    @Test
    fun splitsLongCueByCharactersAndDuration() {
        val text = "Một hai ba bốn năm sáu bảy tám chín mười " +
            "mười một mười hai mười ba mười bốn mười lăm mười sáu"
        val cues = listOf(SubtitleCue(0, 10_000, text))
        val result = CueNormalizer.normalize(cues, durationMs = 10_000, maxChars = 30, maxDurationMs = 4_000)
        assertTrue(result.size >= 3)
        assertTrue(result.all { it.text.length <= 40 })
        assertTrue(result.all { it.endMs - it.startMs <= 4_000 })
        assertEquals(0, result.first().startMs)
        assertEquals(10_000, result.last().endMs)
        assertEquals(text, result.joinToString(" ") { it.text })
        for (i in 1 until result.size) {
            assertTrue(result[i].startMs >= result[i - 1].endMs)
        }
    }

    @Test
    fun keepsShortCueIntact() {
        val cues = listOf(SubtitleCue(1_000, 2_500, "Xin chào"))
        assertEquals(cues, CueNormalizer.normalize(cues, durationMs = 5_000))
    }

    @Test
    fun preservesAllTextWhenShortCueNeedsSplitting() {
        val text = List(30) { "word" }.joinToString(" ")
        val cues = listOf(SubtitleCue(0, 300, text))
        val result = CueNormalizer.normalize(cues, durationMs = 5_000)
        assertTrue(result.size >= 2)
        assertEquals(text, result.joinToString(" ") { it.text })
        assertEquals(0, result.first().startMs)
        assertEquals(300, result.last().endMs)
        assertTrue(result.all { it.endMs > it.startMs })
        for (i in 1 until result.size) {
            assertTrue(result[i].startMs >= result[i - 1].endMs)
        }
    }
}
