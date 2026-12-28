package com.translatevideo.app.domain.pipeline

import kotlin.math.min

object TtsRatePlanner {
    private const val CHARS_PER_SECOND = 14.0

    fun plan(text: String, slotMs: Long, baseRate: Float, maxRate: Float = 2.0f): Float {
        val safeBase = baseRate.coerceIn(0.5f, 1.5f)
        if (slotMs <= 0L || text.isBlank()) return safeBase
        val estimatedMs = text.length / CHARS_PER_SECOND * 1000.0
        if (estimatedMs <= slotMs) return safeBase
        val factor = estimatedMs / slotMs.toDouble() * 1.02
        return (safeBase * factor).toFloat().coerceIn(safeBase, maxRate.coerceAtLeast(safeBase))
    }

    fun refine(currentRate: Float, actualDurationMs: Long, slotMs: Long, maxRate: Float = 2.0f): Float? {
        if (slotMs <= 0L || actualDurationMs <= slotMs * 1.02) return null
        val factor = actualDurationMs.toDouble() / slotMs.toDouble() * 1.03
        val next = min(maxRate.coerceAtLeast(currentRate), (currentRate * factor).toFloat())
        return if (next > currentRate + 0.01f) next else null
    }
}
