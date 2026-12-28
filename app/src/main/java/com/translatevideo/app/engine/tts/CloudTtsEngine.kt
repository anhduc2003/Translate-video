package com.translatevideo.app.engine.tts

import com.translatevideo.app.domain.pipeline.MediaEngine
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.pipeline.TtsEngine
import com.translatevideo.app.engine.network.ApiException
import com.translatevideo.app.engine.network.OpenAiClient
import java.io.File

class CloudTtsEngine(
    private val client: OpenAiClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val voice: String,
    private val mediaEngine: MediaEngine,
) : TtsEngine {
    override suspend fun synthesize(text: String, output: File, rate: Float, pitch: Float): File {
        output.parentFile?.mkdirs()
        val audio = try {
            client.speech(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                voice = voice,
                input = text,
                speed = rate,
                preferredFormat = "wav",
            )
        } catch (error: ApiException) {
            throw PipelineException(error.message ?: "Tạo giọng đọc bằng AI thất bại.", error)
        }
        if (audio.bytes.isEmpty()) {
            throw PipelineException("Dịch vụ giọng đọc AI trả về tệp âm thanh rỗng.")
        }
        val looksLikeWav = audio.bytes.size >= 12 && String(audio.bytes, 0, 4, Charsets.US_ASCII) == "RIFF"
        if (audio.format == "wav" && looksLikeWav) {
            output.writeBytes(audio.bytes)
        } else {
            val temp = File(output.parentFile, output.nameWithoutExtension + ".source." + audio.format)
            temp.writeBytes(audio.bytes)
            try {
                mediaEngine.convertToWav(temp, output)
            } finally {
                runCatching { temp.delete() }
            }
        }
        if (!output.exists() || output.length() <= 0L) {
            throw PipelineException("Không tạo được tệp giọng đọc AI.")
        }
        return output
    }

    override fun close() = Unit
}
