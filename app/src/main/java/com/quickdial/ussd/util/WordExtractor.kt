package com.quickdial.ussd.util

import com.quickdial.ussd.model.DialerProfile
import com.quickdial.ussd.model.ExtractDirection

object WordExtractor {

    fun extract(rawText: String, profile: DialerProfile): String {
        val cleaned = rawText.trim()
        if (!profile.useExtractor || profile.anchorWord.isBlank()) {
            return cleaned
        }
        return extractWords(
            rawText = cleaned,
            anchor = profile.anchorWord.trim(),
            direction = profile.extractDirection,
            count = profile.wordCount.coerceAtLeast(1)
        )
    }

    /**
     * Grabs up to [count] consecutive words immediately AFTER or BEFORE [anchor].
     * Example: "Your balance is 250.50 Tk remaining", anchor="is", AFTER, count=2 -> "250.50 Tk"
     */
    fun extractWords(
        rawText: String,
        anchor: String,
        direction: ExtractDirection,
        count: Int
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

        val safeCount = count.coerceAtLeast(1)
        val grabbed = when (direction) {
            ExtractDirection.AFTER -> {
                val start = matchIdx + 1
                if (start >= tokens.size) emptyList()
                else {
                    val endExclusive = (start + safeCount).coerceAtMost(tokens.size)
                    tokens.subList(start, endExclusive)
                }
            }
            ExtractDirection.BEFORE -> {
                val endExclusive = matchIdx
                if (endExclusive <= 0) emptyList()
                else {
                    val start = (endExclusive - safeCount).coerceAtLeast(0)
                    tokens.subList(start, endExclusive)
                }
            }
        }

        return if (grabbed.isNotEmpty()) {
            grabbed.joinToString(" ")
        } else {
            rawText.trim()
        }
    }
}
