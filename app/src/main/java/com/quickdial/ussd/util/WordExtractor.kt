package com.quickdial.ussd.util

import com.quickdial.ussd.model.DialerProfile
import com.quickdial.ussd.model.ExtractDirection

object WordExtractor {

    fun extract(rawText: String, profile: DialerProfile): String {
        val cleaned = rawText.trim()
        if (!profile.useExtractor || profile.anchorWord.isBlank()) {
            return cleaned
        }
        return extractWord(
            rawText = cleaned,
            anchor = profile.anchorWord.trim(),
            direction = profile.extractDirection,
            wordPosition = profile.wordIndex.coerceAtLeast(1)
        )
    }

    fun extractWord(
        rawText: String,
        anchor: String,
        direction: ExtractDirection,
        wordPosition: Int
    ): String {
        if (rawText.isBlank() || anchor.isBlank()) return rawText.trim()

        val tokens = rawText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return rawText.trim()

        val anchorLower = anchor.lowercase()
        val matchIdx = tokens.indexOfFirst { token ->
            val stripped = token.lowercase().trim(',', '.', ':', ';', '!', '?', '(', ')')
            stripped == anchorLower || token.lowercase().contains(anchorLower)
        }

        if (matchIdx == -1) {
            return rawText.trim()
        }

        val targetIdx = when (direction) {
            ExtractDirection.AFTER -> matchIdx + wordPosition
            ExtractDirection.BEFORE -> matchIdx - wordPosition
        }

        return if (targetIdx in tokens.indices) {
            tokens[targetIdx].trim(',', ';')
        } else {
            rawText.trim()
        }
    }
}
