package dev.irodori.tts.core

/** One display/selection unit. All tokens concatenated always equal the source text. */
data class TokenSpan(val start: Int, val end: Int, val text: String)

object TokenBoundaryHeuristic {
    private val delimiters = setOf(
        '。', '、', '！', '？', '!', '?', '．', '.', '，', ',', '：', ':', '；', ';',
        '「', '」', '『', '』', '（', '）', '(', ')', '【', '】', '[', ']', '…', '・',
    )

    private fun classOf(ch: Char): Int = when {
        ch == '\n' || ch == '\r' -> 0
        ch.isWhitespace() || ch == '\u3000' -> 1
        ch in delimiters -> 2
        ch.isLetterOrDigit() && ch.code < 0x3000 -> 3
        else -> 4
    }

    /**
     * Development / fallback segmentation only. Keeps every character (including spaces,
     * newlines and punctuation) and never merges across punctuation or whitespace.
     */
    fun split(text: String): List<TokenSpan> {
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<TokenSpan>()
        var start = 0
        var index = 1
        while (index <= text.length) {
            val boundary = index == text.length ||
                classOf(text[index - 1]) != classOf(text[index]) ||
                classOf(text[index]) <= 2
            if (boundary) {
                result += TokenSpan(start, index, text.substring(start, index))
                start = index
            }
            index++
        }
        return result
    }

    /** Repairs an arbitrary token list so it covers [text] exactly (gaps become tokens). */
    fun normalize(text: String, raw: List<TokenSpan>): List<TokenSpan> {
        if (raw.isEmpty()) return split(text)
        val sorted = raw.sortedBy { it.start }
        val out = mutableListOf<TokenSpan>()
        var cursor = 0
        for (token in sorted) {
            val s = token.start.coerceIn(0, text.length)
            val e = token.end.coerceIn(s, text.length)
            if (s < cursor) return split(text)
            if (s > cursor) out += TokenSpan(cursor, s, text.substring(cursor, s))
            if (e > s) out += TokenSpan(s, e, text.substring(s, e))
            cursor = e
        }
        if (cursor < text.length) out += TokenSpan(cursor, text.length, text.substring(cursor))
        return if (out.joinToString("") { it.text } == text) out else split(text)
    }
}
