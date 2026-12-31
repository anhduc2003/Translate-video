package com.translatevideo.app.domain.media

import com.translatevideo.app.domain.model.AudioMode
import com.translatevideo.app.domain.model.SubtitleMode
import com.translatevideo.app.domain.model.SubtitleSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegCommandBuilderTest {
    private fun spec(
        videoCodec: String? = "h264",
        hasOriginalAudio: Boolean = true,
        audioMode: AudioMode = AudioMode.MIX,
        subtitleMode: SubtitleMode = SubtitleMode.BURN_IN,
        subtitleSize: SubtitleSize = SubtitleSize.MEDIUM,
        height: Int = 1080,
        sourceBitrate: Long? = 4_000_000L,
        durationMs: Long = 12_500L,
        subtitlePath: String? = "/tmp/job/vi.srt",
    ) = ExportSpec(
        inputPath = "/tmp/job/input.mp4",
        dubWavPath = "/tmp/job/dub.wav",
        subtitlePath = subtitlePath,
        fontsDir = "/tmp/job/fonts",
        outputPath = "/tmp/job/output.mp4",
        durationMs = durationMs,
        videoCodec = videoCodec,
        width = 1920,
        height = height,
        sourceBitrate = sourceBitrate,
        hasOriginalAudio = hasOriginalAudio,
        audioMode = audioMode,
        originalVolumePercent = 18,
        subtitleMode = subtitleMode,
        subtitleSize = subtitleSize,
    )

    private fun List<String>.valueAfter(flag: String): String {
        val index = indexOf(flag)
        assertTrue("Thiếu cờ $flag trong $this", index >= 0 && index + 1 < size)
        return this[index + 1]
    }

    @Test
    fun mixAndBurnInBuildsExpectedCommand() {
        val args = FfmpegCommandBuilder.build(spec())
        assertEquals("/tmp/job/output.mp4", args.last())
        assertEquals("-y", args.first())
        assertTrue(args.valueAfter("-filter_complex").contains("volume=0.18"))
        assertTrue(args.valueAfter("-filter_complex").contains("amix=inputs=2"))
        assertTrue(args.valueAfter("-filter_complex").contains("alimiter=limit=0.95"))
        val maps = args.withIndex().filter { it.value == "-map" }.map { args[it.index + 1] }
        assertEquals(listOf("0:v:0", "[aout]"), maps)
        val vf = args.valueAfter("-vf")
        assertTrue(vf.contains("scale=w='min(1920,iw)'"))
        assertTrue(vf.contains("subtitles=filename='/tmp/job/vi.srt'"))
        assertTrue(vf.contains("fontsdir='/tmp/job/fonts'"))
        assertTrue(vf.contains("FontName=Be Vietnam Pro,FontSize=19"))
        assertEquals("libx264", args.valueAfter("-c:v"))
        assertEquals("veryfast", args.valueAfter("-preset"))
        assertEquals("23", args.valueAfter("-crf"))
        assertFalse(args.contains("-b:v"))
        assertEquals("12.500", args.valueAfter("-t"))
        assertFalse(args.contains("-c:s"))
        assertEquals("aac", args.valueAfter("-c:a"))
        assertEquals("+faststart", args.valueAfter("-movflags"))
    }

    @Test
    fun replaceWithSoftSubtitleCopiesVideoAndMuxesMovText() {
        val args = FfmpegCommandBuilder.build(
            spec(audioMode = AudioMode.REPLACE, subtitleMode = SubtitleMode.SOFT),
        )
        assertFalse(args.contains("-filter_complex"))
        assertFalse(args.contains("-vf"))
        assertEquals("copy", args.valueAfter("-c:v"))
        assertEquals("mov_text", args.valueAfter("-c:s"))
        val maps = args.withIndex().filter { it.value == "-map" }.map { args[it.index + 1] }
        assertEquals(listOf("0:v:0", "1:a:0", "2:s:0"), maps)
        assertTrue(args.contains("language=vie"))
    }

    @Test
    fun bothSubtitlesBurnInAndAddSoftTrack() {
        val args = FfmpegCommandBuilder.build(
            spec(videoCodec = "hevc", subtitleMode = SubtitleMode.BOTH, subtitleSize = SubtitleSize.LARGE),
        )
        assertEquals("libx264", args.valueAfter("-c:v"))
        assertEquals("mov_text", args.valueAfter("-c:s"))
        assertTrue(args.valueAfter("-vf").contains("FontSize=23"))
        val maps = args.withIndex().filter { it.value == "-map" }.map { args[it.index + 1] }
        assertTrue(maps.contains("2:s:0"))
    }

    @Test
    fun noOriginalAudioMapsDubDirectlyEvenInMixMode() {
        val args = FfmpegCommandBuilder.build(
            spec(hasOriginalAudio = false, subtitleMode = SubtitleMode.NONE),
        )
        assertFalse(args.contains("-filter_complex"))
        assertFalse(args.contains("-c:s"))
        assertFalse(args.contains("-vf"))
        val maps = args.withIndex().filter { it.value == "-map" }.map { args[it.index + 1] }
        assertEquals(listOf("0:v:0", "1:a:0"), maps)
        assertEquals("copy", args.valueAfter("-c:v"))
    }

    @Test
    fun incompatibleCodecIsTranscodedWithEvenDimensions() {
        val args = FfmpegCommandBuilder.build(
            spec(videoCodec = "vp9", subtitleMode = SubtitleMode.NONE, sourceBitrate = 9_000_000L),
        )
        assertEquals("libx264", args.valueAfter("-c:v"))
        assertEquals("veryfast", args.valueAfter("-preset"))
        assertEquals("23", args.valueAfter("-crf"))
        assertFalse(args.contains("-b:v"))
        assertEquals("scale=trunc(iw/2)*2:trunc(ih/2)*2", args.valueAfter("-vf"))
    }

    @Test
    fun burnInAlwaysReencodesEvenForH264() {
        val args = FfmpegCommandBuilder.build(spec(videoCodec = "h264", subtitleMode = SubtitleMode.BURN_IN))
        assertEquals("libx264", args.valueAfter("-c:v"))
        assertTrue(args.valueAfter("-vf").contains("subtitles="))
    }

    @Test
    fun missingSubtitleFileThrowsForSubtitleModes() {
        assertThrows(IllegalArgumentException::class.java) {
            FfmpegCommandBuilder.build(spec(subtitleMode = SubtitleMode.BURN_IN, subtitlePath = null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FfmpegCommandBuilder.build(spec(subtitleMode = SubtitleMode.SOFT, subtitlePath = null))
        }
        val args = FfmpegCommandBuilder.build(spec(subtitleMode = SubtitleMode.NONE, subtitlePath = null))
        assertFalse(args.contains("-c:s"))
    }

    @Test
    fun helpersBehaveAsExpected() {
        assertEquals("12.500", FfmpegCommandBuilder.formatSeconds(12_500))
        assertEquals(5_000, FfmpegCommandBuilder.defaultBitrateKbps(1080))
        assertEquals(3_000, FfmpegCommandBuilder.defaultBitrateKbps(720))
        assertEquals(1_800, FfmpegCommandBuilder.defaultBitrateKbps(480))
        assertTrue(FfmpegCommandBuilder.isCopyCompatible("H264"))
        assertTrue(FfmpegCommandBuilder.isCopyCompatible("hevc"))
        assertFalse(FfmpegCommandBuilder.isCopyCompatible("vp9"))
        assertFalse(FfmpegCommandBuilder.isCopyCompatible("av1"))
        assertFalse(FfmpegCommandBuilder.isCopyCompatible(null))
        assertEquals("a\\'b\\\\c", FfmpegCommandBuilder.escapeFilterPath("a'b\\c"))
    }
}
