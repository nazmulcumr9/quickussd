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
            wordCount = profile.wordCount.coerceAtLeast(1)
        )
    }

    /**
     * Grabs [wordCount] consecutive words immediately AFTER or BEFORE [anchor].
     * Supports single-word or multi-word anchors (e.g. "Tk" or "balance is").
     */
    fun extractWords(
        rawText: String,
        anchor: String,
        direction: ExtractDirection,
        wordCount: Int
    ): String {
        val cleanedRaw = rawText.trim()
        val cleanedAnchor = anchor.trim()
        if (cleanedRaw.isBlank() || cleanedAnchor.isBlank()) return cleanedRaw

        val count = wordCount.coerceAtLeast(1)
        val tokens = cleanedRaw.split(Regex("\\s+")).filter { it.isNotBlank() }
        val anchorTokens = cleanedAnchor.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || anchorTokens.isEmpty()) return cleanedRaw

        fun normalize(t: String): String =
            t.lowercase().trim(',', '.', ':', ';', '!', '?', '(', ')', '"', '\'')

        val normalizedAnchor = anchorTokens.map { normalize(it) }

        // 1. Exact phrase/word match first (prevents "is" matching inside "this")
        var matchStart = -1
        var matchEnd = -1
        if (tokens.size >= anchorTokens.size) {
            for (i in 0..(tokens.size - anchorTokens.size)) {
                var allMatch = true
                for (j in anchorTokens.indices) {
                    if (normalize(tokens[i + j]) != normalizedAnchor[j]) {
                        allMatch = false
                        break
                    }
                }
                if (allMatch) {
                    matchStart = i
                    matchEnd = i + anchorTokens.size - 1
                    break
                }
            }
        }

        // 2. Fallback: substring match for single-word anchor (e.g. "Tk" in "Tk.540")
        if (matchStart == -1 && anchorTokens.size == 1) {
            val target = normalizedAnchor[0]
            val idx = tokens.indexOfFirst { it.lowercase().contains(target) }
            if (idx != -1) {
                matchStart = idx
                matchEnd = idx
            }
        }

        if (matchStart == -1) return cleanedRaw

        val resultTokens = when (direction) {
            ExtractDirection.AFTER -> {
                val start = matchEnd + 1
                if (start >= tokens.size) emptyList()
                else tokens.subList(start, minOf(tokens.size, start + count))
            }
            ExtractDirection.BEFORE -> {
                val end = matchStart
                if (end <= 0) emptyList()
                else tokens.subList(maxOf(0, end - count), end)
            }
        }

        return if (resultTokens.isNotEmpty()) {
            resultTokens.joinToString(" ").trim(',', ';')
        } else {
            cleanedRaw
        }
    }
}
