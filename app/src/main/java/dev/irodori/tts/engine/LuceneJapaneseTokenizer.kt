package dev.irodori.tts.engine

import dev.irodori.tts.core.TokenBoundaryHeuristic
import dev.irodori.tts.core.TokenSpan
import java.io.StringReader
import org.apache.lucene.analysis.ja.JapaneseTokenizer
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute
import org.apache.lucene.analysis.tokenattributes.OffsetAttribute

/**
 * Lightweight dictionary-based Japanese tokenizer backed by Lucene's kuromoji IPADIC
 * implementation (Apache-2.0, dictionaries bundled in the artifact).
 *
 * Selected after comparing candidates: Atilika Kuromoji 0.9.0 has a known Android NIO
 * read bug and is unmaintained; Sudachi Java carries a much larger dictionary and
 * higher runtime memory; Lucene kuromoji 8.11.4 ships a compact dictionary (~9.5 MB
 * compiled resources, ~10 MB total jars with lucene-core/analyzers-common), loads in
 * well under a second and tokenizes a short sentence in a few milliseconds on the
 * reference device.
 *
 * The tokenizer instance is not thread-safe and is guarded by a lock. It is only
 * constructed on first use (when STEP2 opens); the class keeps no per-text state.
 */
class LuceneJapaneseTokenizer {
    private val tokenizer: JapaneseTokenizer = JapaneseTokenizer(
        null,
        false,
        JapaneseTokenizer.Mode.NORMAL,
    )
    private val termAttr = tokenizer.addAttribute(CharTermAttribute::class.java)
    private val offsetAttr = tokenizer.addAttribute(OffsetAttribute::class.java)

    @Synchronized
    fun tokenize(text: String): List<TokenSpan> {
        if (text.isEmpty()) return emptyList()
        tokenizer.setReader(StringReader(text))
        val raw = mutableListOf<TokenSpan>()
        tokenizer.reset()
        try {
            while (tokenizer.incrementToken()) {
                val s = offsetAttr.startOffset()
                val e = offsetAttr.endOffset()
                if (s < 0 || e > text.length || s > e) {
                    throw IllegalStateException("tokenizer offsets out of range")
                }
                raw += TokenSpan(s, e, termAttr.subSequence(0, termAttr.length).toString())
            }
            tokenizer.end()
        } finally {
            tokenizer.close()
        }
        // Some analyzer paths omit whitespace; normalize fills gaps with exact source slices
        // so the invariant (tokens concatenated == body) always holds.
        return TokenBoundaryHeuristic.normalize(text, raw)
    }
}

data class TokenizationOutcome(
    val tokens: List<TokenSpan>,
    val source: String,
    val error: String? = null,
)

/** Lazily loads the dictionary tokenizer only when STEP2 needs it. */
object JapaneseSegmenter {
    @Volatile
    private var tokenizer: LuceneJapaneseTokenizer? = null

    @Volatile
    var lastError: String? = null
        private set

    fun tokenize(text: String): TokenizationOutcome {
        if (text.isEmpty()) return TokenizationOutcome(emptyList(), "lucene")
        return try {
            val instance = tokenizer ?: synchronized(this) {
                tokenizer ?: LuceneJapaneseTokenizer().also { tokenizer = it }
            }
            val tokens = instance.tokenize(text)
            TokenizationOutcome(tokens, "lucene")
        } catch (t: Throwable) {
            val message = t.message ?: t.javaClass.simpleName
            lastError = message
            // Initial development / fallback path only. The dictionary tokenizer remains
            // the production splitter; this keeps the editor usable if loading fails.
            TokenizationOutcome(TokenBoundaryHeuristic.split(text), "heuristic", message)
        }
    }
}
