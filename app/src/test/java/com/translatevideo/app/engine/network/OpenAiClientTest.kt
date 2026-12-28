package com.translatevideo.app.engine.network

import com.translatevideo.app.domain.pipeline.PipelineException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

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
}
