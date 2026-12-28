package com.translatevideo.app.domain.audio

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToLong

data class DubClip(
    val startMs: Long,
    val slotEndMs: Long,
    val wavFile: File,
)

object DubMixer {
    fun mix(
        clips: List<DubClip>,
        durationMs: Long,
        outputWav: File,
        targetSampleRate: Int = 44_100,
        fadeInMs: Int = 8,
        fadeOutMs: Int = 24,
    ): Long {
        outputWav.parentFile?.mkdirs()
        val sorted = clips.sortedBy { it.startMs }
        val fadeInSamples = (targetSampleRate * fadeInMs / 1000).coerceAtLeast(1)
        val fadeOutSamples = (targetSampleRate * fadeOutMs / 1000).coerceAtLeast(1)
        var cursorSamples = 0L
        var dataBytes = 0L

        BufferedOutputStream(FileOutputStream(outputWav)).use { out ->
            out.write(ByteArray(44))
            val silence = ByteArray(8192)

            fun writeSilence(sampleCount: Long) {
                var remainingBytes = sampleCount * 2L
                while (remainingBytes > 0) {
                    val chunk = min(remainingBytes, silence.size.toLong()).toInt()
                    out.write(silence, 0, chunk)
                    remainingBytes -= chunk
                    dataBytes += chunk
                }
            }

            for (clip in sorted) {
                val startSample = (clip.startMs.coerceAtLeast(0L) * targetSampleRate / 1000.0).roundToLong()
                val slotEndSample = (clip.slotEndMs.coerceAtLeast(clip.startMs) * targetSampleRate / 1000.0).roundToLong()
                val maxSamples = (slotEndSample - startSample).coerceAtLeast(0L)
                if (maxSamples <= 0L) continue
                if (startSample > cursorSamples) {
                    writeSilence(startSample - cursorSamples)
                    cursorSamples = startSample
                }
                val skipSamples = (cursorSamples - startSample).coerceAtLeast(0L)
                if (skipSamples >= maxSamples) continue

                val audio = runCatching { WavParser.read(clip.wavFile) }.getOrNull() ?: continue
                val mono = WavParser.resample(WavParser.toMono(audio), audio.sampleRate, targetSampleRate)
                val startIndex = skipSamples.toInt()
                if (startIndex >= mono.size) continue
                val available = mono.size - startIndex
                val writeCount = min(available.toLong(), maxSamples - skipSamples).toInt()
                if (writeCount <= 0) continue

                val fadeIn = if (skipSamples == 0L) min(fadeInSamples, writeCount / 2) else 0
                val fadeOut = min(fadeOutSamples, writeCount / 2)
                val buffer = ByteArray(8192)
                var bufferPos = 0
                for (i in 0 until writeCount) {
                    var sample = mono[startIndex + i]
                    var gain = 1f
                    if (fadeIn > 0 && i < fadeIn) gain *= i.toFloat() / fadeIn
                    if (fadeOut > 0 && i >= writeCount - fadeOut) {
                        gain *= (writeCount - 1 - i).toFloat() / fadeOut
                    }
                    sample = (sample * gain).coerceIn(-1f, 1f)
                    val value = (sample * 32767f).toInt().toShort()
                    buffer[bufferPos++] = (value.toInt() and 0xFF).toByte()
                    buffer[bufferPos++] = ((value.toInt() shr 8) and 0xFF).toByte()
                    if (bufferPos == buffer.size) {
                        out.write(buffer)
                        dataBytes += bufferPos
                        bufferPos = 0
                    }
                }
                if (bufferPos > 0) {
                    out.write(buffer, 0, bufferPos)
                    dataBytes += bufferPos
                }
                cursorSamples = startSample + skipSamples + writeCount
            }

            val targetSamples = if (durationMs > 0L) {
                (durationMs * targetSampleRate / 1000.0).roundToLong()
            } else {
                cursorSamples + targetSampleRate / 2L
            }
            val totalSamples = maxOf(cursorSamples, targetSamples)
            if (totalSamples > cursorSamples) {
                writeSilence(totalSamples - cursorSamples)
            }
            out.flush()

            val header = buildHeader(targetSampleRate, dataBytes)
            RandomAccessFile(outputWav, "rw").use { raf ->
                raf.seek(0)
                raf.write(header)
            }
            return totalSamples * 1000L / targetSampleRate
        }
    }

    private fun buildHeader(sampleRate: Int, dataBytes: Long): ByteArray {
        val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt((36L + dataBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(1)
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2)
        buffer.putShort(2)
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        return buffer.array()
    }
}
