package com.translatevideo.app.engine.network

import com.google.gson.Gson
import com.translatevideo.app.domain.pipeline.PipelineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class OpenAiClientTest {
    @Test
    fun normalizesBaseUrlsAndBuildsEndpoints() {
        assertEquals("https://api.openai.com/v1", OpenAiClient.normalizeBaseUrl("https://api.openai.com/v1/"))
        assertEquals("https://api.openai.com/v1", OpenAiClient.normalizeBaseUrl("https://api.openai.com/v1/chat/completions"))
        assertEquals("https://api.openai.com/v1", OpenAiClient.normalizeBaseUrl("https://api.openai.com/v1/audio/speech"))
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiClient.endpoint("https://api.openai.com/v1/", "chat/completions"),
        )
        assertEquals(
            "https://api.groq.com/openai/v1/audio/transcriptions",
            OpenAiClient.endpoint("https://api.groq.com/openai/v1", "/audio/transcriptions"),
        )
    }

    @Test
    fun blankBaseUrlThrowsFriendlyError() {
        assertThrows(PipelineException::class.java) {
            OpenAiClient.endpoint("   ", "chat/completions")
        }
    }

    @Test
    fun cancellingChatCompletionCancelsUnderlyingCall() = runBlocking {
        val server = ServerSocket(0)
        thread(start = true, isDaemon = true) {
            runCatching {
                server.accept().use { socket ->
                    socket.getInputStream().read(ByteArray(4096))
                    Thread.sleep(30_000)
                }
            }
        }
        val client = OpenAiClient(
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build(),
            Gson(),
        )
        try {
            val job = launch(Dispatchers.IO) {
                client.chatCompletion(
                    baseUrl = "http://127.0.0.1:${server.localPort}/v1",
                    apiKey = "test",
                    model = "test",
                    systemPrompt = "system",
                    userPrompt = "user",
                )
            }
            delay(300)
            val started = System.currentTimeMillis()
            withTimeout(5_000) { job.cancelAndJoin() }
            val elapsed = System.currentTimeMillis() - started
            assertTrue("Cancellation took ${elapsed}ms", elapsed < 2_000)
        } finally {
            server.close()
        }
    }
}
