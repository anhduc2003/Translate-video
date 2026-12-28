package com.translatevideo.app.engine.translate

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.pipeline.LanguageDetector
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class MlKitLanguageDetector : LanguageDetector {
    private val client = LanguageIdentification.getClient()

    override suspend fun detect(text: String): SourceLanguage? {
        val sample = text.trim().take(800)
        if (sample.isBlank()) return null
        return suspendCancellableCoroutine { continuation ->
            client.identifyLanguage(sample)
                .addOnSuccessListener { tag ->
                    if (continuation.isActive) continuation.resume(SourceLanguage.fromCode(tag))
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(null)
                }
        }
    }
}
