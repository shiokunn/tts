package dev.irodori.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagParserTest {

    @Test
    fun parsesBracketAndScopedTagsInOrder() {
        val text = "<whisper>[calm] こんにちは</whisper> [laugh]"
        val tags = TagParser.parse(text)
        assertEquals(3, tags.size)
        assertEquals("whisper", tags[0].label)
        assertTrue(tags[0].scoped)
        assertEquals("calm", tags[1].label)
        assertEquals("laugh", tags[2].label)
    }

    @Test
    fun removingBracketTagKeepsProseAndAvoidsDoubleSpace() {
        val text = "これは [calm] テストです。"
        val tag = TagParser.parse(text).single()
        assertEquals("これは テストです。", TagParser.remove(text, tag))
    }

    @Test
    fun removingScopedTagKeepsItsContent() {
        val text = "前 <whisper>ひそひそ</whisper> 後"
        val tag = TagParser.parse(text).single()
        assertEquals("前 ひそひそ 後", TagParser.remove(text, tag))
    }

    @Test
    fun removingOuterScopedTagLeavesInnerTag() {
        val text = "<a>外 <b>内</b> 外</a>"
        val outer = TagParser.parse(text).first { it.label == "a" }
        assertEquals("外 <b>内</b> 外", TagParser.remove(text, outer))
    }

    @Test
    fun duplicateBracketTagsAreIdentifiedByTheirOccurrence() {
        val text = "[calm] 前 [calm] 後"
        val tags = TagParser.parse(text)
        assertEquals(2, tags.size)
        assertTrue(tags[0].start != tags[1].start)
        assertEquals("前 [calm] 後", TagParser.remove(text, tags[0]))
        assertEquals("[calm] 前 後", TagParser.remove(text, tags[1]))
    }

    @Test
    fun sameNamedScopedTagsKeepIndependentBodies() {
        val text = "<soft>一</soft><soft>二</soft>"
        val tags = TagParser.parse(text)
        assertEquals(2, tags.size)
        assertEquals("一<soft>二</soft>", TagParser.remove(text, tags[0]))
        assertEquals("<soft>一</soft>二", TagParser.remove(text, tags[1]))
    }

    @Test
    fun nestedSameNameScopedTagsRemoveOnlyTheSelectedMarkers() {
        val text = "<a>外<a>内</a>外</a>"
        val tags = TagParser.parse(text)
        assertEquals(2, tags.size)
        assertEquals("<a>外内外</a>", TagParser.remove(text, tags[1]))
        assertEquals("外<a>内</a>外", TagParser.remove(text, tags[0]))
    }

    @Test
    fun bracketAndScopedTagsCoexistWithoutCrossDeletion() {
        val text = "[calm] <soft>本文</soft>"
        val tags = TagParser.parse(text)
        assertEquals(2, tags.size)
        assertEquals("<soft>本文</soft>", TagParser.remove(text, tags[0]))
        assertEquals("[calm] 本文", TagParser.remove(text, tags[1]))
    }

    @Test
    fun malformedOrStrayScopedTagsAreIgnoredWithoutRewritingText() {
        val text = "未完了 <soft>本文 [calm] 終わり"
        val tags = TagParser.parse(text)
        assertEquals(1, tags.size)
        assertEquals("calm", tags.single().label)
        assertEquals("未完了 <soft>本文 終わり", TagParser.remove(text, tags.single()))

        assertTrue(TagParser.parse("</soft> [] <unclosed>").isEmpty())
    }

    @Test
    fun unknownBracketTagsAreNotDroppedByParsing() {
        val text = "本文 [future-tag: value] 終わり"
        val tags = TagParser.parse(text)
        assertEquals(1, tags.size)
        assertEquals("future-tag: value", tags.single().label)
        assertEquals("本文 終わり", TagParser.remove(text, tags.single()))
    }

    @Test
    fun serializesGlobalTagsBeforeUntouchedBody() {
        val text = "[laugh] 本文"
        assertEquals(
            "[calm, measured] [soft] [laugh] 本文",
            TagParser.composePrompt(text, listOf("calm, measured", "[soft]", " ")),
        )
    }

    @Test
    fun normalizeGlobalTagTrimsBracketsAndWhitespace() {
        assertEquals("calm", TagParser.normalizeGlobalTag("  [ calm ]  "))
        assertNull(TagParser.normalizeGlobalTag("   "))
    }
}
