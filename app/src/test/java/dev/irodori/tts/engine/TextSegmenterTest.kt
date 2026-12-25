package dev.irodori.tts.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import dev.irodori.tts.core.PlacementKind
import dev.irodori.tts.core.TagDocument
import dev.irodori.tts.core.TagPlacement
import org.junit.Test

class TextSegmenterTest {

    @Test
    fun shortTextStaysSingleSegment() {
        val text = "[calm, measured narration] こんにちは。今日はいい天気ですね。"
        assertEquals(listOf(text), TextSegmenter.split(text))
    }

    @Test
    fun longTextSplitsAtSentencesAndKeepsPrefix() {
        val body = "あいうえお。".repeat(60) // 360 chars, 60 sentences
        val segments = TextSegmenter.split("[warm, reassuring] $body")
        assertTrue("expected multiple segments, got ${segments.size}", segments.size > 1)
        segments.forEach { segment ->
            assertTrue(segment.startsWith("[warm, reassuring] "))
            val stripped = segment.removePrefix("[warm, reassuring] ")
            assertTrue("segment too long: ${stripped.length}", stripped.length <= TextSegmenter.MAX_CHARS)
        }
        assertEquals(body, segments.joinToString("") { it.removePrefix("[warm, reassuring] ") })
    }

    @Test
    fun scopedTagsAreClosedAndReopened() {
        val body = "<whisper>" + "ささやきの文です。".repeat(30) + "</whisper>"
        val segments = TextSegmenter.split(body)
        assertTrue(segments.size > 1)
        // Every segment except possibly the last must close the whisper scope;
        // segments after the first must reopen it.
        segments.dropLast(1).forEach { assertTrue(it.endsWith("</whisper>")) }
        segments.drop(1).forEach { segment ->
            val text = segment.removePrefix("<whisper>")
            assertFalse(text.startsWith("<whisper>"))
            assertTrue(segment.startsWith("<whisper>"))
        }
        val rejoined = segments.joinToString("").replace("<whisper>", "").replace("</whisper>", "")
        assertEquals(body.replace("<whisper>", "").replace("</whisper>", ""), rejoined)
    }

    @Test
    fun longSentenceSplitsAtCommas() {
        val body = "あ、".repeat(120) // 240 chars, no sentence ender
        val segments = TextSegmenter.split(body)
        assertTrue(segments.size > 1)
        segments.forEach { assertTrue(it.length <= TextSegmenter.MAX_CHARS) }
        assertEquals(body, segments.joinToString(""))
    }

    @Test
    fun bracketTagsAreNeverCut() {
        val body = "[soft breathy giggle] " + "笑いの文です。".repeat(40)
        val segments = TextSegmenter.split(body)
        // The bracket tag text must survive intact somewhere in the joined output
        // (it is treated as prefix here, so it may appear on every segment).
        assertTrue(segments.joinToString("").contains("[soft breathy giggle]"))
        segments.forEach { segment ->
            // No segment may end in the middle of the bracket tag.
            assertFalse(segment.trimEnd().endsWith("[soft breathy giggle"))
            assertFalse(segment.trimEnd().endsWith("[soft breathy"))
        }
    }

    @Test
    fun scopeTagCrossing140CharBoundaryClosesAndReopensWithExactProse() {
        val body = "あいうえお。".repeat(40) // 240 chars
        val doc = TagDocument(
            body = body,
            placements = listOf(
                TagPlacement(
                    id = 1,
                    kind = PlacementKind.SCOPE,
                    payload = "whisper",
                    start = 5,
                    end = body.length - 5,
                ),
                TagPlacement(
                    id = 2,
                    kind = PlacementKind.INLINE,
                    payload = "pause",
                    start = 12,
                    end = 12,
                ),
            ),
        )
        val prompt = doc.composePrompt()
        val segments = TextSegmenter.split(prompt)
        assertTrue("expected multiple segments, got ${segments.size}", segments.size > 1)
        segments.dropLast(1).forEach { segment ->
            assertTrue("open whisper at segment boundary: $segment", segment.endsWith("</whisper>"))
        }
        segments.drop(1).forEach { segment ->
            assertTrue("scope not reopened: $segment", segment.startsWith("<whisper>"))
        }
        val stripped = segments.joinToString("")
            .replace("<whisper>", "")
            .replace("</whisper>", "")
            .replace("[pause]", "")
        assertEquals(body, stripped)
        // Every segment still carries the inline tag exactly once in total.
        assertEquals(1, segments.sumOf { Regex("\\[pause\\]").findAll(it).count() })
    }

    @Test
    fun smallerBudgetSplitsFurther() {
        val body = "あいうえお。".repeat(20)
        val segments = TextSegmenter.split(body, maxChars = 30)
        assertTrue(segments.size > 1)
        segments.forEach { assertTrue(it.length <= 30) }
    }
}
