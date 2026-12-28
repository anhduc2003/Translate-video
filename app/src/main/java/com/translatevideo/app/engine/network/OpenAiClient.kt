package com.translatevideo.app.engine.network

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.pipeline.PipelineException
import com.translatevideo.app.domain.subtitle.WhisperResponseParser
import com.translatevideo.app.domain.subtitle.WhisperResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(val statusCode: Int, message: String) : Exception(message)

data class SpeechAudio(
    val bytes: ByteArray,
    val format: String,
)

class OpenAiClient(
    private val client: OkHttpClient,
    private val gson: com.google.gson.Gson,
) {
    private val longClient: OkHttpClient by lazy {
        client.newBuilder()
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(10, TimeUnit.MINUTES)
            .callTimeout(12, TimeUnit.MINUTES)
            .build()
    }

    suspend fun chatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.2,
    ): String = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            addProperty("model", model)
            addProperty("temperature", temperature)
            add("messages", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "system")
                    addProperty("content", systemPrompt)
                })
                add(JsonObject().apply {
                    addProperty("role", "user")
                    addProperty("content", userPrompt)
                })
            })
        }
        val request = Request.Builder()
            .url(endpoint(baseUrl, "chat/completions"))
            .applyAuth(apiKey)
            .header("Accept", "application/json")
            .post(gson.toJson(body).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val responseBody = executeWithRetry(request) { bodyText, code ->
            val root = runCatching { JsonParser.parseString(bodyText).asJsonObject }.getOrNull()
            val choices = root?.getAsJsonArray("choices")
            val first = choices?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            val message = first?.getAsJsonObject("message")
            val content = message?.get("content")
            when {
                content != null && content.isJsonPrimitive -> content.asString
                content != null && content.isJsonArray -> content.asJsonArray.joinToString("") { part ->
                    if (part.isJsonObject) part.asJsonObject.get("text")?.asString.orEmpty() else part.asString
                }
                first?.get("text")?.isJsonPrimitive == true -> first.get("text").asString
                else -> throw ApiException(code, "Phản hồi AI không có nội dung hợp lệ.")
            }
        }
        responseBody.trim()
    }

    suspend fun transcribe(
        baseUrl: String,
        apiKey: String,
        model: String,
        audioFile: File,
        language: SourceLanguage,
        offsetMs: Long,
        chunkDurationMs: Long,
        onProgress: (Float) -> Unit = {},
    ): WhisperResult = withContext(Dispatchers.IO) {
        val attempts = listOf(
            TranscriptRequest(verbose = true, includeGranularities = true),
            TranscriptRequest(verbose = true, includeGranularities = false),
            TranscriptRequest(verbose = false, includeGranularities = false),
        )
        var lastError: ApiException? = null
        for ((index, attempt) in attempts.withIndex()) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", audioFile.name, audioFile.asRequestBody(MP3_MEDIA_TYPE))
                .addFormDataPart("model", model)
                .addFormDataPart("response_format", if (attempt.verbose) "verbose_json" else "json")
                .apply {
                    if (attempt.includeGranularities) {
                        addFormDataPart("timestamp_granularities[]", "segment")
                    }
                    if (language != SourceLanguage.AUTO) {
                        addFormDataPart("language", language.code)
                    }
                }
                .build()
            val request = Request.Builder()
                .url(endpoint(baseUrl, "audio/transcriptions"))
                .applyAuth(apiKey)
                .header("Accept", "application/json")
                .post(multipart)
                .build()
            try {
                val bodyText = executeWithRetry(request = request, client = longClient) { body, _ -> body }
                onProgress(1f)
                return@withContext WhisperResponseParser.parse(bodyText, offsetMs, chunkDurationMs)
            } catch (error: ApiException) {
                lastError = error
                if (error.statusCode == 400 || error.statusCode == 422) {
                    if (index < attempts.lastIndex) continue
                }
                throw error
            }
        }
        throw lastError ?: ApiException(500, "Không thể nhận dạng giọng nói bằng AI.")
    }

    suspend fun speech(
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        input: String,
        speed: Float,
        preferredFormat: String = "wav",
    ): SpeechAudio = withContext(Dispatchers.IO) {
        suspend fun requestFormat(format: String): ByteArray {
            val body = JsonObject().apply {
                addProperty("model", model)
                addProperty("voice", voice)
                addProperty("input", input)
                addProperty("response_format", format)
                addProperty("speed", speed.coerceIn(0.25f, 4.0f))
            }
            val request = Request.Builder()
                .url(endpoint(baseUrl, "audio/speech"))
                .applyAuth(apiKey)
                .header("Accept", "audio/*")
                .post(gson.toJson(body).toRequestBody(JSON_MEDIA_TYPE))
                .build()
            return executeBytesWithRetry(longClient, request)
        }
        try {
            SpeechAudio(requestFormat(preferredFormat), preferredFormat)
        } catch (error: ApiException) {
            if (preferredFormat == "wav" && (error.statusCode == 400 || error.statusCode == 422)) {
                SpeechAudio(requestFormat("mp3"), "mp3")
            } else {
                throw error
            }
        }
    }

    private suspend fun executeWithRetry(
        request: Request,
        client: OkHttpClient = this.client,
        parser: (String, Int) -> String,
    ): String {
        var lastError: ApiException? = null
        for (attempt in 0..2) {
            try {
                val body = executeOnce(client, request)
                return parser(body, 200)
            } catch (error: ApiException) {
                lastError = error
                if (error.statusCode !in RETRYABLE_CODES || attempt == 2) throw error
                delay(1_200L * (attempt + 1))
            }
        }
        throw lastError ?: ApiException(500, "Yêu cầu AI thất bại.")
    }

    private suspend fun executeBytesWithRetry(client: OkHttpClient, request: Request): ByteArray {
        var lastError: ApiException? = null
        for (attempt in 0..2) {
            try {
                return executeBytesOnce(client, request)
            } catch (error: ApiException) {
                lastError = error
                if (error.statusCode !in RETRYABLE_CODES || attempt == 2) throw error
                delay(1_200L * (attempt + 1))
            }
        }
        throw lastError ?: ApiException(500, "Yêu cầu AI thất bại.")
    }

    private suspend fun executeOnce(client: OkHttpClient, request: Request): String =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    continuation.resumeWithException(
                        ApiException(0, "Không kết nối được tới dịch vụ AI. Kiểm tra mạng và địa chỉ API."),
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    try {
                        response.use { result ->
                            val body = result.body?.string().orEmpty()
                            if (!continuation.isActive) return
                            if (!result.isSuccessful) {
                                continuation.resumeWithException(
                                    ApiException(result.code, friendlyError(result.code, body)),
                                )
                            } else {
                                continuation.resume(body)
                            }
                        }
                    } catch (error: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                ApiException(0, "Không kết nối được tới dịch vụ AI. Kiểm tra mạng và địa chỉ API."),
                            )
                        }
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }

    private suspend fun executeBytesOnce(client: OkHttpClient, request: Request): ByteArray =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    continuation.resumeWithException(
                        ApiException(0, "Không kết nối được tới dịch vụ AI. Kiểm tra mạng và địa chỉ API."),
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    try {
                        response.use { result ->
                            if (!result.isSuccessful) {
                                val body = result.body?.string().orEmpty()
                                if (continuation.isActive) {
                                    continuation.resumeWithException(
                                        ApiException(result.code, friendlyError(result.code, body)),
                                    )
                                }
                            } else {
                                val bytes = result.body?.bytes() ?: ByteArray(0)
                                if (continuation.isActive) continuation.resume(bytes)
                            }
                        }
                    } catch (error: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                ApiException(0, "Không kết nối được tới dịch vụ AI. Kiểm tra mạng và địa chỉ API."),
                            )
                        }
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }

    private fun friendlyError(code: Int, body: String): String {
        if (code == 0) return "Không kết nối được tới dịch vụ AI. Kiểm tra mạng và địa chỉ API."
        val apiMessage = runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            val error = root.get("error")
            when {
                error != null && error.isJsonObject -> error.asJsonObject.get("message")?.asString
                error != null && error.isJsonPrimitive -> error.asString
                root.get("message")?.isJsonPrimitive == true -> root.get("message").asString
                root.get("detail")?.isJsonPrimitive == true -> root.get("detail").asString
                else -> null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }?.take(300)
        val prefix = when (code) {
            0 -> "Không kết nối được tới dịch vụ AI."
            400, 422 -> "Yêu cầu AI không hợp lệ"
            401, 403 -> "API key không hợp lệ hoặc không có quyền truy cập"
            404 -> "Không tìm thấy mô hình hoặc endpoint AI"
            413 -> "Tệp âm thanh quá lớn so với giới hạn của API"
            429 -> "API đang giới hạn tần suất, vui lòng thử lại sau"
            in 500..599 -> "Máy chủ AI đang gặp lỗi"
            else -> "Dịch vụ AI trả về lỗi $code"
        }
        return if (apiMessage != null) "$prefix: $apiMessage" else "$prefix (mã $code)."
    }

    private fun Request.Builder.applyAuth(apiKey: String): Request.Builder {
        if (apiKey.isNotBlank()) header("Authorization", "Bearer ${apiKey.trim()}")
        return this
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val MP3_MEDIA_TYPE = "audio/mpeg".toMediaType()
        private val RETRYABLE_CODES = setOf(0, 408, 429, 500, 502, 503, 504)

        fun normalizeBaseUrl(baseUrl: String): String {
            var base = baseUrl.trim().trimEnd('/')
            for (suffix in listOf("/chat/completions", "/audio/transcriptions", "/audio/speech")) {
                if (base.endsWith(suffix)) {
                    base = base.removeSuffix(suffix).trimEnd('/')
                }
            }
            return base
        }

        fun endpoint(baseUrl: String, path: String): String {
            val base = normalizeBaseUrl(baseUrl)
            if (base.isBlank()) throw PipelineException("Chưa cấu hình địa chỉ API AI trong Cài đặt.")
            return "$base/${path.trimStart('/')}"
        }
    }

    private data class TranscriptRequest(
        val verbose: Boolean,
        val includeGranularities: Boolean,
    )
}
