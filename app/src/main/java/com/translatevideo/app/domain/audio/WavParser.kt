package com.translatevideo.app.domain.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.min

data class PcmAudio(
    val sampleRate: Int,
    val channels: Int,
    val samples: FloatArray,
) {
    val frameCount: Int get() = if (channels > 0) samples.size / channels else 0
    val durationMs: Long get() = if (sampleRate > 0) frameCount * 1000L / sampleRate else 0L
}

object WavParser {
    fun read(file: File): PcmAudio = read(file.readBytes())

    fun read(bytes: ByteArray): PcmAudio {
        require(bytes.size >= 12) { "Tệp WAV không hợp lệ." }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(readFourCc(bytes, 0) == "RIFF" && readFourCc(bytes, 8) == "WAVE") { "Tệp WAV không hợp lệ." }

        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val chunkId = readFourCc(bytes, offset)
            val chunkSize = buffer.getInt(offset + 4)
            val payloadStart = offset + 8
            val remaining = bytes.size - payloadStart
            val safeSize = if (chunkSize <= 0 || chunkSize > remaining) remaining else chunkSize
            when (chunkId) {
                "fmt " -> {
                    require(safeSize >= 16) { "Định dạng WAV không hợp lệ." }
                    audioFormat = buffer.getShort(payloadStart).toInt() and 0xFFFF
                    channels = buffer.getShort(payloadStart + 2).toInt() and 0xFFFF
                    sampleRate = buffer.getInt(payloadStart + 4)
                    bitsPerSample = buffer.getShort(payloadStart + 14).toInt() and 0xFFFF
                    if (audioFormat == 0xFFFE && safeSize >= 26) {
                        audioFormat = buffer.getShort(payloadStart + 24).toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    dataOffset = payloadStart
                    dataSize = safeSize
                }
            }
            val advance = 8L + safeSize + (safeSize % 2)
            if (advance <= 0) break
            offset = (offset + advance).coerceAtMost(bytes.size.toLong()).toInt()
        }

        require(audioFormat == 1 || audioFormat == 3) { "Chỉ hỗ trợ WAV PCM hoặc float." }
        require(channels in 1..8) { "Số kênh WAV không hợp lệ." }
        require(sampleRate in 8_000..192_000) { "Tần số lấy mẫu WAV không hợp lệ." }
        require(bitsPerSample == 8 || bitsPerSample == 16 || bitsPerSample == 24 || bitsPerSample == 32) {
            "Độ sâu bit WAV không được hỗ trợ: $bitsPerSample"
        }
        require(audioFormat != 3 || bitsPerSample == 32) { "WAV float phải là 32-bit." }
        require(dataOffset >= 0 && dataSize > 0) { "Tệp WAV không có dữ liệu âm thanh." }

        val bytesPerSample = bitsPerSample / 8
        val frameSize = bytesPerSample * channels
        val frameCount = dataSize / frameSize
        require(frameCount > 0) { "Tệp WAV không có dữ liệu âm thanh." }
        val samples = FloatArray(frameCount * channels)
        var cursor = dataOffset
        for (frame in 0 until frameCount) {
            for (channel in 0 until channels) {
                val value = when {
                    audioFormat == 3 -> Float.fromBits(buffer.getInt(cursor))
                    bitsPerSample == 8 -> ((bytes[cursor].toInt() and 0xFF) - 128) / 128f
                    bitsPerSample == 16 -> buffer.getShort(cursor) / 32768f
                    bitsPerSample == 24 -> {
                        val b0 = bytes[cursor].toInt() and 0xFF
                        val b1 = bytes[cursor + 1].toInt() and 0xFF
                        val b2 = bytes[cursor + 2].toInt() and 0xFF
                        var value24 = b0 or (b1 shl 8) or (b2 shl 16)
                        if ((value24 and 0x800000) != 0) value24 = value24 or -0x1000000
                        value24 / 8388608f
                    }
                    else -> buffer.getInt(cursor) / 2147483648f
                }
                samples[frame * channels + channel] = value
                cursor += bytesPerSample
            }
        }
        return PcmAudio(sampleRate = sampleRate, channels = channels, samples = samples)
    }

    fun toMono(audio: PcmAudio): FloatArray {
        if (audio.channels == 1) return audio.samples.copyOf()
        val frames = audio.frameCount
        val mono = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0f
            val base = frame * audio.channels
            for (channel in 0 until audio.channels) {
                sum += audio.samples[base + channel]
            }
            mono[frame] = sum / audio.channels
        }
        return mono
    }

    fun resample(samples: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        if (fromRate == toRate || samples.isEmpty()) return samples.copyOf()
        val outputSize = (samples.size.toLong() * toRate / fromRate).toInt().coerceAtLeast(1)
        val output = FloatArray(outputSize)
        val ratio = fromRate.toDouble() / toRate.toDouble()
        val lastIndex = samples.lastIndex
        for (i in 0 until outputSize) {
            val position = i * ratio
            val index0 = floor(position).toInt().coerceIn(0, lastIndex)
            val index1 = min(index0 + 1, lastIndex)
            val fraction = (position - floor(position)).toFloat()
            output[i] = samples[index0] + (samples[index1] - samples[index0]) * fraction
        }
        return output
    }

    private fun readFourCc(bytes: ByteArray, offset: Int): String {
        return String(bytes, offset, 4, Charsets.US_ASCII)
    }
}
