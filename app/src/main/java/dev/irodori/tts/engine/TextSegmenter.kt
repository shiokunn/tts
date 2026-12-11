package dev.irodori.tts.engine

/**
 * Splits a composed TTS prompt (leading `[global tags]` + body) into segments
 * short enough for speech.cpp's per-request duration limit (60 s), preferring
 * sentence boundaries. Scoped tags (`<whisper>`…) opened in one segment are
 * closed at its end and reopened in the next, and bracket tags are never cut.
 *
 * Pure text logic (no Android types) so it is unit-testable on the JVM.
 */
object TextSegmenter {

    /**
     * Default body budget in characters. Japanese narration runs roughly
     * 5–7 chars/sec, so 140 chars stays well under 60 s even with a large
     * duration scale; the engine additionally halves any segment that the
     * native side still rejects as out_of_range.
     */
    const val MAX_CHARS = 140

    private val scopedRegex = Regex("<(/?)([A-Za-z][A-Za-z0-9_-]*)>")
    private val leadingBracket = Regex("^\\[([^\\[\\]]+)]\\s*")
    private val bracketTag = Regex("\\[[^\\[\\]]+]")
    private val sentenceEnders = setOf('。', '！', '？', '!', '?')
    private val closers = setOf('」', '』', '）', ')', '】', '…')
    private val commaLike = setOf('、', '，', ',', ';', '；', ' ')

    /**
     * Splits [composed] into synthesis-ready segments, each carrying the global
     * tag prefix. Returns a single-element list when the body already fits.
     */
    fun split(composed: String, maxChars: Int = MAX_CHARS): List<String> {
        val (prefix, body) = extractPrefix(composed)
        if (body.length <= maxChars) return listOf(composed)

        val pieces = splitPieces(body, maxChars)
        val packed = mutableListOf<String>()
        var current = StringBuilder()
        for (piece in pieces) {
            if (current.isNotEmpty() && current.length + piece.length > maxChars) {
                packed += current.toString()
                current = StringBuilder()
            }
            current.append(piece)
        }
        if (current.isNotEmpty()) packed += current.toString()

        return rebalance(prefix, packed)
    }

    private fun extractPrefix(composed: String): Pair<String, String> {
        val tags = mutableListOf<String>()
        var rest = composed
        while (true) {
            val match = leadingBracket.find(rest) ?: break
            // A lone leading bracket with nothing after it is body, not a prefix.
            if (match.range.last + 1 >= rest.length) break
            tags += match.groupValues[1].trim()
            rest = rest.substring(match.range.last + 1)
        }
        val prefix = tags.filter { it.isNotEmpty() }.joinToString(" ") { "[$it]" }
        return prefix to rest
    }

    private fun splitPieces(body: String, maxChars: Int): List<String> {
        val forbidden = bracketTag.findAll(body).map { it.range }.toList()
        fun insideForbidden(index: Int): Boolean =
            forbidden.any { index > it.first && index <= it.last }

        // 1) Sentence pieces.
        val sentences = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < body.length) {
            val ch = body[i]
            val isBoundary = (ch in sentenceEnders || ch == '\n') && !insideForbidden(i)
            if (isBoundary) {
                var end = i + 1
                while (end < body.length && body[end] in closers) end++
                if (end > start) sentences += body.substring(start, end)
                start = end
                i = end
            } else {
                i++
            }
        }
        if (start < body.length) sentences += body.substring(start)

        // 2) Overlong sentences: cut at the last comma-like delimiter that fits.
        val result = mutableListOf<String>()
        for (sentence in sentences) {
            var rest = sentence
            while (rest.length > maxChars) {
                var cut = -1
                var j = minOf(maxChars, rest.length - 1)
                while (j > 0) {
                    if (rest[j] in commaLike && !insideForbidden(j)) {
                        cut = j + 1
                        break
                    }
                    j--
                }
                if (cut <= 0) {
                    cut = maxChars
                    val badRange = forbidden.firstOrNull { cut > it.first && cut <= it.last }
                    if (badRange != null) {
                        cut = if (badRange.first > 0) badRange.first else badRange.last + 1
                    }
                    cut = cut.coerceIn(1, rest.length - 1)
                }
                result += rest.substring(0, cut)
                rest = rest.substring(cut)
            }
            if (rest.isNotEmpty()) result += rest
        }
        return result
    }

    /** Closes/reopens scoped tags across segment boundaries and re-adds the prefix. */
    private fun rebalance(prefix: String, segments: List<String>): List<String> {
        val openStack = mutableListOf<String>()
        return segments.map { segment ->
            val openers = openStack.joinToString("") { "<$it>" }
            // Scan this segment updating the stack for subsequent segments.
            val snapshot = openStack.toMutableList()
            for (match in scopedRegex.findAll(segment)) {
                val closing = match.groupValues[1] == "/"
                val name = match.groupValues[2]
                if (!closing) {
                    snapshot += name
                } else {
                    val idx = snapshot.indexOfLast { it.equals(name, ignoreCase = true) }
                    if (idx >= 0) snapshot.removeAt(idx)
                }
            }
            val closers = snapshot.reversed().joinToString("") { "</$it>" }
            openStack.clear()
            openStack.addAll(snapshot)
            val head = when {
                prefix.isBlank() -> openers
                openers.isEmpty() -> "$prefix "
                else -> "$prefix $openers"
            }
            (head + segment + closers).trim()
        }
    }
}
