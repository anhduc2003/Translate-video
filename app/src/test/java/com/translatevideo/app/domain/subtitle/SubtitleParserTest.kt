package com.translatevideo.app.domain.subtitle

import com.translatevideo.app.domain.model.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleParserTest {
    @Test
    fun parsesSrtWithBomCrLfTagsAndMultilineText() {
        val srt = "\uFEFF1\r\n00:00:01,000 --> 00:00:03,500\r\n<i>Hello</i> &amp; welcome\r\nLine two\r\n\r\n" +
            "2\r\n00:00:04.000 --> 00:00:05.250\r\n{\\an8}Second cue\r\n"
        val cues = SubtitleParser.parse(srt)
        assertEquals(2, cues.size)
        assertEquals(SubtitleCue(1_000, 3_500, "Hello & welcome Line two"), cues[0])
        assertEquals(SubtitleCue(4_000, 5_250, "Second cue"), cues[1])
    }

    @Test
    fun parsesVttWithNotesCueSettingsAndVoiceTags() {
        val vtt = """
            WEBVTT

            NOTE this is a comment

            cue-1
            00:01.000 --> 00:02.500 align:start position:10%
            <v Speaker>Hello</v> <c.highlight>world</c>

            00:00:03.000 --> 00:00:04.000
            Second &amp; last
        """.trimIndent()
        val cues = SubtitleParser.parse(vtt)
        assertEquals(2, cues.size)
        assertEquals(SubtitleCue(1_000, 2_500, "Hello world"), cues[0])
        assertEquals(SubtitleCue(3_000, 4_000, "Second & last"), cues[1])
    }

    @Test
    fun parsesAssDialogueLines() {
        val ass = """
            [Script Info]
            Title: Test

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.50,Default,,0,0,0,,{\i1}Hello\Nworld
            Comment: 0,0:00:04.00,0:00:05.00,Default,,0,0,0,,Ignored
            Dialogue: 0,0:00:06.25,0:00:08.00,Default,,0,0,0,,Second, with comma
        """.trimIndent()
        val cues = SubtitleParser.parse(ass)
        assertEquals(2, cues.size)
        assertEquals(SubtitleCue(1_000, 3_500, "Hello world"), cues[0])
        assertEquals(SubtitleCue(6_250, 8_000, "Second, with comma"), cues[1])
    }

    @Test
    fun writerRoundTripsThroughParser() {
        val cues = listOf(
            SubtitleCue(0, 1_500, "Xin chào Việt Nam"),
            SubtitleCue(2_000, 4_250, "Đây là phụ đề tiếng Việt có dấu"),
        )
        val srt = SubtitleWriter.toSrt(cues)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:01,500"))
        assertTrue(srt.contains("00:00:02,000 --> 00:00:04,250"))
        assertEquals(cues, SubtitleParser.parse(srt))
    }

    @Test
    fun wrapsLongTextAtWordBoundaries() {
        val text = "Đây là một câu phụ đề tiếng Việt khá dài để kiểm tra việc tự động xuống dòng cho vừa khung hình"
        val lines = SubtitleWriter.wrapText(text, maxCharsPerLine = 30)
        assertTrue(lines.size >= 2)
        assertTrue(lines.all { it.length <= 30 })
        assertEquals(text, lines.joinToString(" "))
    }

    @Test
    fun cleanTextRemovesFormattingAndCollapsesWhitespace() {
        assertEquals(
            "Hello world & more",
            SubtitleParser.cleanText("{\\an8}<b>Hello</b>\n  world &amp; more"),
        )
    }
}
