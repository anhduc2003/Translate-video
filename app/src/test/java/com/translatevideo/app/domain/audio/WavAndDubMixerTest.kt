package com.translatevideo.app.domain.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class WavAndDubMixerTest {
    private fun wavBytes(
        audioFormat: Int,
        bitsPerSample: Int,
        channels: Int,
        sampleRate: Int,
        data: ByteArray,
    ): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + data.size)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(audioFormat.toShort())
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * bitsPerSample / 8)
        header.putShort((channels * bitsPerSample / 8).toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(data.size)
        return header.array() + data
    }

    private fun pcm16(vararg samples: Float): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buffer.putShort((it * 32767f).toInt().toShort()) }
        return buffer.array()
    }

    private fun writeWav(file: File, sampleRate: Int, channels: Int, samples: FloatArray) {
        file.parentFile?.mkdirs()
        file.writeBytes(wavBytes(1, 16, channels, sampleRate, pcm16(*samples)))
    }

    @Test
    fun parses16BitMonoAndStereo() {
        val mono = WavParser.read(wavBytes(1, 16, 1, 16_000, pcm16(0f, 0.5f, -0.5f, 1f)))
        assertEquals(16_000, mono.sampleRate)
        assertEquals(1, mono.channels)
        assertEquals(4, mono.frameCount)
        assertEquals(0f, mono.samples[0], 0.001f)
        assertEquals(0.5f, mono.samples[1], 0.001f)
        assertEquals(-0.5f, mono.samples[2], 0.001f)
        assertEquals(1f, mono.samples[3], 0.001f)

        val stereo = WavParser.read(wavBytes(1, 16, 2, 8_000, pcm16(0.2f, -0.2f, 0.4f, -0.4f)))
        assertEquals(2, stereo.channels)
        assertEquals(2, stereo.frameCount)
        val monoMix = WavParser.toMono(stereo)
        assertEquals(0f, monoMix[0], 0.001f)
        assertEquals(0f, monoMix[1], 0.001f)
    }

    @Test
    fun parses8Bit24BitAndFloatWav() {
        val eight = WavParser.read(wavBytes(1, 8, 1, 8_000, byteArrayOf(128.toByte(), 192.toByte(), 64.toByte())))
        assertEquals(0f, eight.samples[0], 0.01f)
        assertEquals(0.5f, eight.samples[1], 0.01f)
        assertEquals(-0.5f, eight.samples[2], 0.01f)

        val data24 = byteArrayOf(
            0, 0, 0,
            0, 0, 0x40,
            0, 0, 0xC0.toByte(),
        )
        val twentyFour = WavParser.read(wavBytes(1, 24, 1, 8_000, data24))
        assertEquals(0f, twentyFour.samples[0], 0.001f)
        assertEquals(0.5f, twentyFour.samples[1], 0.001f)
        assertEquals(-0.5f, twentyFour.samples[2], 0.001f)

        val floatBuffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        floatBuffer.putFloat(0.25f)
        floatBuffer.putFloat(-0.75f)
        val floatWav = WavParser.read(wavBytes(3, 32, 1, 8_000, floatBuffer.array()))
        assertEquals(0.25f, floatWav.samples[0], 0.001f)
        assertEquals(-0.75f, floatWav.samples[1], 0.001f)
    }

    @Test
    fun resamplesLinearly() {
        val input = floatArrayOf(0f, 1f, 0f, -1f)
        val output = WavParser.resample(input, 8_000, 16_000)
        assertEquals(8, output.size)
        val expected = floatArrayOf(0f, 0.5f, 1f, 0.5f, 0f, -0.5f, -1f, -1f)
        expected.forEachIndexed { index, value ->
            assertEquals(value, output[index], 0.001f)
        }
    }

    @Test
    fun rejectsInvalidWav() {
        assertThrows(IllegalArgumentException::class.java) { WavParser.read(ByteArray(4)) }
        assertThrows(IllegalArgumentException::class.java) {
            WavParser.read(wavBytes(1, 16, 1, 8_000, ByteArray(0)))
        }
    }

    @Test
    fun mixerPlacesClipsAtTimingsAndPadsToDuration() {
        val dir = File(System.getProperty("java.io.tmpdir"), "vidub-test-" + System.nanoTime())
        dir.mkdirs()
        try {
            val clipA = File(dir, "a.wav")
            val clipB = File(dir, "b.wav")
            writeWav(clipA, 8_000, 1, FloatArray(4_000) { 0.5f })
            writeWav(clipB, 8_000, 1, FloatArray(2_000) { 0.25f })
            val output = File(dir, "dub.wav")
            val duration = DubMixer.mix(
                clips = listOf(
                    DubClip(startMs = 100, slotEndMs = 600, wavFile = clipA),
                    DubClip(startMs = 700, slotEndMs = 900, wavFile = clipB),
                ),
                durationMs = 1_000,
                outputWav = output,
                targetSampleRate = 8_000,
            )
            assertEquals(1_000, duration)
            val mixed = WavParser.read(output)
            assertEquals(8_000, mixed.sampleRate)
            assertEquals(1, mixed.channels)
            assertEquals(8_000, mixed.frameCount)
            assertEquals(0f, mixed.samples[50], 0.01f)
            assertEquals(0.5f, mixed.samples[1_600], 0.02f)
            assertEquals(0f, mixed.samples[5_200], 0.01f)
            assertEquals(0.25f, mixed.samples[6_400], 0.02f)
            assertEquals(0f, mixed.samples[7_600], 0.01f)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mixerTrimsClipToSlotEnd() {
        val dir = File(System.getProperty("java.io.tmpdir"), "vidub-test-" + System.nanoTime())
        dir.mkdirs()
        try {
            val clip = File(dir, "long.wav")
            writeWav(clip, 8_000, 1, FloatArray(8_000) { 0.8f })
            val output = File(dir, "dub.wav")
            DubMixer.mix(
                clips = listOf(DubClip(startMs = 0, slotEndMs = 300, wavFile = clip)),
                durationMs = 600,
                outputWav = output,
                targetSampleRate = 8_000,
            )
            val mixed = WavParser.read(output)
            assertEquals(4_800, mixed.frameCount)
            assertEquals(0.8f, mixed.samples[1_600], 0.02f)
            assertTrue(abs(mixed.samples[3_200]) < 0.01f)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mixerWritesSilenceWhenThereAreNoClips() {
        val dir = File(System.getProperty("java.io.tmpdir"), "vidub-test-" + System.nanoTime())
        dir.mkdirs()
        try {
            val output = File(dir, "silence.wav")
            val duration = DubMixer.mix(emptyList(), durationMs = 500, outputWav = output, targetSampleRate = 8_000)
            assertEquals(500, duration)
            val mixed = WavParser.read(output)
            assertEquals(4_000, mixed.frameCount)
            assertTrue(mixed.samples.all { it == 0f })
        } finally {
            dir.deleteRecursively()
        }
    }
}
