package dev.irodori.tts.core

/**
 * A tag that is embedded in the spoken text.
 *
 * [start]/[end] cover the complete syntax. For a scoped tag this includes both
 * `<name>` and `</name>`. Removing a scoped tag removes only the two markers so the
 * enclosed sentence is preserved.
 */
data class InlineTag(
    val label: String,
    val start: Int,
    val end: Int,
    val scoped: Boolean,
    val tagName: String? = null,
    val raw: String = "",
)

/**
 * Parser for the two tag forms used by Irodori-TTS.
 *
 * - `[calm, measured]` bracket tags
 * - `<whisper>...</whisper>` scoped tags
 *
 * The parser never rewrites the text. It only reports ranges, so unknown and future tags
 * survive editing, history restore and serialization.
 */
object TagParser {

    private val bracket = Regex("\\[([^\\[\\]]+)]")
    private val scoped = Regex("<(/?)([A-Za-z][A-Za-z0-9_-]*)>")

    fun parse(text: String): List<InlineTag> {
        val result = mutableListOf<InlineTag>()

        bracket.findAll(text).forEach { match ->
            val label = match.groupValues[1].trim()
            if (label.isNotEmpty()) {
                result += InlineTag(
                    label = label,
                    start = match.range.first,
                    end = match.range.last + 1,
                    scoped = false,
                    raw = match.value,
                )
            }
        }

        data class OpenTag(val name: String, val start: Int, val openEnd: Int)
        val stack = ArrayDeque<OpenTag>()
        scoped.findAll(text).forEach { match ->
            val closing = match.groupValues[1] == "/"
            val name = match.groupValues[2]
            if (!closing) {
                stack.addLast(OpenTag(name, match.range.first, match.range.last + 1))
            } else {
                val openIndex = stack.indexOfLast { it.name.equals(name, ignoreCase = true) }
                if (openIndex >= 0) {
                    val open = stack.removeAt(openIndex)
                    result += InlineTag(
                        label = name,
                        start = open.start,
                        end = match.range.last + 1,
                        scoped = true,
                        tagName = name,
                        raw = text.substring(open.start, match.range.last + 1),
                    )
                }
            }
        }

        return result.sortedBy { it.start }
    }

    /**
     * Removes one tag occurrence while keeping the sentence around it intact.
     * For bracket tags one adjacent space is removed as well to avoid a double gap.
     */
    fun remove(text: String, tag: InlineTag): String {
        if (tag.scoped) {
            val name = tag.tagName ?: return text
            val close = "</$name>"
            val open = "<$name>"
            var result = text
            val closeStart = tag.end - close.length
            if (closeStart >= 0 && result.regionMatches(closeStart, close, 0, close.length, ignoreCase = true)) {
                result = result.removeRange(closeStart, tag.end)
            }
            if (tag.start + open.length <= result.length &&
                result.regionMatches(tag.start, open, 0, open.length, ignoreCase = true)
            ) {
                result = result.removeRange(tag.start, tag.start + open.length)
            }
            return result
        }

        var start = tag.start.coerceIn(0, text.length)
        var end = tag.end.coerceIn(start, text.length)
        if (end < text.length && text[end] == ' ') {
            end += 1
        } else if (start > 0 && text[start - 1] == ' ') {
            start -= 1
        }
        if (start >= end) return text
        return text.removeRange(start, end)
    }

    /** Normalizes a user-entered global tag to the bare `calm, measured` form. */
    fun normalizeGlobalTag(value: String): String? {
        val normalized = value.trim().trim('[', ']', ' ', '　')
        return normalized.takeIf { it.isNotEmpty() }
    }

    /**
     * Serializes global chips and the raw body into the existing bracket-tag prompt.
     * Global tags are placed first; body text (including its inline tags) is untouched.
     */
    fun composePrompt(text: String, globalTags: List<String>): String {
        val prefix = globalTags.mapNotNull(::normalizeGlobalTag)
            .distinct()
            .joinToString(" ") { "[$it]" }
        return when {
            prefix.isBlank() -> text
            text.isBlank() -> prefix
            else -> "$prefix $text"
        }
    }
}
