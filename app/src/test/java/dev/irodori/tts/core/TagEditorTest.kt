package dev.irodori.tts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagEditorTest {

    private val base = "こんにちは。今日はいい天気ですね。"

    @Test
    fun inlineScopeAndGlobalSerializeWithoutChangingBody() {
        var state = TagEditState(body = base)
        state = state.toggleGlobal("calm, measured")
        state = state.addInline("pause", 6)
        state = state.addScope("whisper", 9, 11)!!
        assertNotNull(state)
        assertEquals(base, state.body)
        val body = state.document.composeBody()
        assertEquals("こんにちは。[pause]今日は<whisper>いい</whisper>天気ですね。", body)
        assertEquals("[calm, measured] $body", state.document.composePrompt())
    }

    @Test
    fun multipleSameTagsAtSameBoundaryPreserveOrder() {
        var state = TagEditState(body = "あいう")
        state = state.addInline("pause", 1)
        state = state.addInline("pause", 1)
        state = state.addInline("soft breathy giggle", 1)
        assertEquals("あ[pause][pause][soft breathy giggle]いう", state.document.composeBody())
        assertEquals(3, state.placements.size)
    }

    @Test
    fun scopeOverlapAndNestingRejectedButAdjacentAllowed() {
        var state = TagEditState(body = "あいうえお")
        state = state.addScope("whisper", 0, 2)!!
        assertNull(state.addScope("emphasis", 1, 3))
        assertNull(state.addScope("emphasis", 0, 2))
        assertNotNull(state.findScopeConflict(1, 1))
        assertNull(state.findScopeConflict(2, 4))
        val adjacent = state.addScope("emphasis", 2, 5)
        assertNotNull(adjacent)
        assertEquals("<whisper>あい</whisper><emphasis>うえお</emphasis>", adjacent!!.document.composeBody())
    }

    @Test
    fun undoRedoRestoresPlacementsAndGlobalTags() {
        var state = TagEditState(body = base)
        state = state.addInline("pause", 2)
        state = state.toggleGlobal("warm")
        state = state.addScope("soft", 0, 4)!!
        assertTrue(state.canUndo)
        state = state.undo()
        assertEquals(0, state.placements.count { it.kind == PlacementKind.SCOPE })
        state = state.undo()
        assertTrue(state.globalTags.isEmpty())
        state = state.undo()
        assertTrue(state.placements.isEmpty())
        assertFalse(state.canUndo)
        state = state.redo()
        assertEquals(1, state.placements.size)
        state = state.redo()
        assertEquals(listOf("warm"), state.globalTags)
    }

    @Test
    fun removeOnlyDeletesTagNotProse() {
        var state = TagEditState(body = base)
        state = state.addInline("pause", 6)
        state = state.addScope("soft", 0, 5)!!
        state = state.addInline("笑い", 6)
        val scopeId = state.placements.first { it.kind == PlacementKind.SCOPE }.id
        state = state.remove(scopeId)
        assertEquals(base, state.body)
        assertEquals("こんにちは。[pause][笑い]今日はいい天気ですね。", state.document.composeBody())
        val pauseId = state.placements.first { it.payload == "pause" }.id
        state = state.remove(pauseId)
        assertEquals("こんにちは。[笑い]今日はいい天気ですね。", state.document.composeBody())
    }

    @Test
    fun moveInlineChangesOnlyAnchor() {
        var state = TagEditState(body = base)
        state = state.addInline("pause", 0)
        val id = state.placements.single().id
        state = state.moveInline(id, base.length)
        assertEquals(base + "[pause]", state.document.composeBody())
        assertEquals(base, state.body)
    }

    @Test
    fun importExtractsFlatTagsAndRoundTripsExactly() {
        val raw = "こんにちは。[pause] 今日は<whisper>静かに</whisper>話します。"
        val result = TagImport.extract(raw)
        assertFalse(result.hasLegacyUnsupportedTags)
        assertEquals("こんにちは。 今日は静かに話します。", result.body)
        assertEquals(2, result.placements.size)
        val doc = TagDocument(result.body, emptyList(), result.placements)
        // Whitespace/punctuation besides tag markers is untouched.
        assertEquals(raw, doc.composeBody())
    }

    @Test
    fun importKeepsNestedAndUnsupportedTagsVerbatim() {
        val raw = "前<whisper>外<soft>内</soft>外</whisper>後<unknown>x</unknown>[a<b]"
        val result = TagImport.extract(raw)
        assertTrue(result.hasLegacyUnsupportedTags)
        assertEquals(raw, result.body)
        assertTrue(result.placements.isEmpty())
    }

    @Test
    fun importLeavesUnclosedScopeInBody() {
        val raw = "前<whisper>途中"
        val result = TagImport.extract(raw)
        assertTrue(result.hasLegacyUnsupportedTags)
        assertEquals(raw, result.body)
        assertTrue(result.placements.isEmpty())
    }

    @Test
    fun rebaseMovesAnchorsAndFlagsChangedRegionsWithoutDropping() {
        val old = "こんにちは。今日はいい天気です。"
        var state = TagEditState(body = old)
        state = state.addInline("pause", 6)
        state = state.addScope("soft", 6, 9)!!
        val placements = state.placements
        val edited = "こんにちは。明日は悪い天気です。"
        val rebased = TagRebase.rebase(old, edited, placements)
        assertEquals(2, rebased.size)
        val inline = rebased.first { it.kind == PlacementKind.INLINE }
        assertEquals(6, inline.start)
        val scope = rebased.first { it.kind == PlacementKind.SCOPE }
        // Scope starts inside the edited region and is flagged rather than discarded.
        assertEquals(PlacementStatus.NEEDS_REVIEW, scope.status)
        assertTrue(scope.start >= 0 && scope.end <= edited.length)
    }

    @Test
    fun bodyEditsRestoreAWholeDocument() {
        val old = TagEditState(body = "前あいう後", globalTags = listOf("笑顔"))
            .addScope("soft", 1, 4)!!.addInline("pause", 2)
        val cleared = old.editBody("")
        assertTrue(cleared.placements.isEmpty())
        assertEquals(old.globalTags, cleared.globalTags)
        assertEquals(old.document, cleared.undo().document)
        assertEquals(cleared.document, cleared.undo().redo().document)
        assertTrue(old.editBody("前後").placements.isEmpty())
        assertTrue(old.editBody("前あいう後", replace = true).placements.isEmpty())
        assertEquals("追加前<soft>あ[pause]いう</soft>後", old.editBody("追加前あいう後").document.composeBody())
        val review = old.editBody("前な後")
        assertEquals("前な後", review.document.composeBody())
        assertTrue(review.placements.any { it.status == PlacementStatus.NEEDS_REVIEW })
    }

    @Test
    fun importingNewSyntaxMergesWithExistingPlacements() {
        val state = TagEditState(body = "前あいう後").addInline("pause", 2)
        val imported = TagImport.extract("前あいう後[soft]")
        val merged = state.importBody(imported, mergeExisting = true)
        assertEquals(listOf("pause", "soft"), merged.placements.map { it.payload })
        assertEquals(listOf(1L, 2L), merged.placements.map { it.id })
        assertEquals(2, merged.placements.first { it.payload == "pause" }.start)
        assertEquals(5, merged.placements.first { it.payload == "soft" }.start)
        assertEquals("前あ[pause]いう後[soft]", merged.document.composeBody())
        assertEquals(state.document, merged.undo().document)
    }

    @Test
    fun normalizeInlinePayloadRejectsInvalid() {
        assertNull(TagSyntax.normalizeInlinePayload("   "))
        assertNull(TagSyntax.normalizeInlinePayload("a\nb"))
        assertNull(TagSyntax.normalizeInlinePayload("a[b"))
        assertNull(TagSyntax.normalizeInlinePayload("a>b"))
        assertEquals("pause", TagSyntax.normalizeInlinePayload(" pause "))
        assertEquals("calm, measured", TagSyntax.normalizeInlinePayload("[calm, measured]"))
    }
}
