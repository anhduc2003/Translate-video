package com.translatevideo.app.domain.pipeline

import com.translatevideo.app.domain.model.AppSettings
import com.translatevideo.app.domain.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsRatePlannerAndLanguageTest {
    @Test
    fun planKeepsBaseRateWhenTextFitsSlot() {
        assertEquals(1.0f, TtsRatePlanner.plan("Xin chào", slotMs = 2_000, baseRate = 1.0f), 0.001f)
    }

    @Test
    fun planSpeedsUpLongTextWithinMaxRate() {
        val longText = "Đây là một câu phụ đề tiếng Việt rất dài cần được đọc nhanh hơn để vừa với khoảng thời gian ngắn"
        val rate = TtsRatePlanner.plan(longText, slotMs = 1_000, baseRate = 1.0f, maxRate = 2.0f)
        assertTrue(rate > 1.0f)
        assertTrue(rate <= 2.0f)
    }

    @Test
    fun refineReturnsNullWhenClipFitsAndIncreasesRateWhenOver() {
        assertNull(TtsRatePlanner.refine(1.0f, actualDurationMs = 1_000, slotMs = 1_000))
        val refined = TtsRatePlanner.refine(1.0f, actualDurationMs = 2_000, slotMs = 1_000, maxRate = 2.0f)
        assertNotNull(refined)
        assertTrue(refined!! > 1.0f && refined <= 2.0f)
        assertNull(TtsRatePlanner.refine(2.0f, actualDurationMs = 2_000, slotMs = 1_000, maxRate = 2.0f))
    }

    @Test
    fun mapsLanguageCodesAndBcp47Tags() {
        assertEquals(SourceLanguage.VIETNAMESE, SourceLanguage.fromCode("vi"))
        assertEquals(SourceLanguage.VIETNAMESE, SourceLanguage.fromCode("vie"))
        assertEquals(SourceLanguage.VIETNAMESE, SourceLanguage.fromCode("vi-VN"))
        assertEquals(SourceLanguage.ENGLISH, SourceLanguage.fromCode("en-US"))
        assertEquals(SourceLanguage.CHINESE, SourceLanguage.fromCode("zh-Hans"))
        assertEquals(SourceLanguage.JAPANESE, SourceLanguage.fromCode("jpn"))
        assertEquals(SourceLanguage.KOREAN, SourceLanguage.fromCode("ko"))
        assertEquals(SourceLanguage.FRENCH, SourceLanguage.fromCode("fra"))
        assertEquals(SourceLanguage.GERMAN, SourceLanguage.fromCode("ger"))
        assertEquals(SourceLanguage.SPANISH, SourceLanguage.fromCode("es"))
        assertEquals(SourceLanguage.ENGLISH, SourceLanguage.fromCode("english"))
        assertEquals(SourceLanguage.CHINESE, SourceLanguage.fromCode("Chinese"))
        assertEquals(SourceLanguage.GERMAN, SourceLanguage.fromCode("german"))
        assertEquals(SourceLanguage.SPANISH, SourceLanguage.fromCode("spanish"))
        assertEquals(SourceLanguage.VIETNAMESE, SourceLanguage.fromCode("vietnamese"))
        assertEquals(SourceLanguage.JAPANESE, SourceLanguage.fromCode("japanese"))
        assertEquals(SourceLanguage.KOREAN, SourceLanguage.fromCode("korean"))
        assertEquals(SourceLanguage.FRENCH, SourceLanguage.fromCode("french"))
        assertNull(SourceLanguage.fromCode("auto"))
        assertNull(SourceLanguage.fromCode("und"))
        assertNull(SourceLanguage.fromCode(null))
    }

    @Test
    fun aiConfigurationRequiresKeyOrLocalEndpoint() {
        assertFalse(AppSettings().aiConfigured)
        assertTrue(AppSettings(hasApiKey = true).aiConfigured)
        assertTrue(AppSettings(aiBaseUrl = "http://10.0.2.2:11434/v1", hasApiKey = false).aiConfigured)
        assertTrue(AppSettings(aiBaseUrl = "http://localhost:11434/v1", hasApiKey = false).aiConfigured)
        assertFalse(AppSettings(aiBaseUrl = "http://10.0.2.2.evil.example/v1", hasApiKey = false).aiConfigured)
        assertFalse(AppSettings(aiBaseUrl = "https://api.openai.com/v1", hasApiKey = false).aiConfigured)
    }
}
