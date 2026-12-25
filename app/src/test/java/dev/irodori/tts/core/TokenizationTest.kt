package dev.irodori.tts.core

import dev.irodori.tts.engine.JapaneseSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenizationTest {

    @Test
    fun heuristicNeverLosesCharacters() {
        val samples = listOf(
            "",
            "こんにちは。今日はいい天気ですね。",
            "  空白\n\n改行\tと絵文字😀  ",
            "Hello世界123！",
            "、。",
        )
        for (text in samples) {
            val tokens = TokenBoundaryHeuristic.split(text)
            assertEquals(text, tokens.joinToString("") { it.text })
            var cursor = 0
            for (token in tokens) {
                assertEquals(cursor, token.start)
                assertTrue(token.end > token.start)
                cursor = token.end
            }
            assertEquals(text.length, cursor)
        }
    }

    @Test
    fun luceneTokenizerCoversEveryCharacterAndSplitsJapaneseWords() {
        val text = "こんにちは。今日は いい天気ですね。\n明日も晴れ！"
        val outcome = JapaneseSegmenter.tokenize(text)
        assertEquals("error=${outcome.error}", "lucene", outcome.source)
        assertEquals(text, outcome.tokens.joinToString("") { it.text })
        val surfaces = outcome.tokens.map { it.text }
        assertTrue(surfaces.contains("今日"))
        assertTrue(surfaces.contains("天気"))
        assertTrue(surfaces.contains("\n"))
        // Token boundaries stay sorted and in range.
        var last = 0
        for (token in outcome.tokens) {
            assertEquals(last, token.start)
            assertTrue(token.end > token.start)
            last = token.end
        }
        assertEquals(text.length, last)
    }
}
