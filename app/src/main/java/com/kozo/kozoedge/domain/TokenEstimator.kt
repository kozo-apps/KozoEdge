package com.kozo.kozoedge.domain

import kotlin.math.ceil

/**
 * Lightweight, deterministic token estimator used for live token-budget indicators
 * and context-window trimming even when no native LiteRT-LM engine is loaded in RAM.
 */
object TokenEstimator {
    private const val CHARS_PER_TOKEN = 4.0
    const val TURN_OVERHEAD_TOKENS = 6

    fun estimateTextTokens(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return ceil(trimmed.length / CHARS_PER_TOKEN).toInt().coerceAtLeast(1)
    }

    fun estimateMessageTokens(content: String): Int {
        return estimateTextTokens(content) + TURN_OVERHEAD_TOKENS
    }
}
