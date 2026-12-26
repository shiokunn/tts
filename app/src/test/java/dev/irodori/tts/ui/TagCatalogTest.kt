package dev.irodori.tts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagCatalogTest {

    @Test
    fun japaneseDisplayNamesDoNotChangeInsertedPayloads() {
        val calm = TagCatalog.quickTags.first { it.label == "calm" }
        assertEquals("穏やか", calm.displayLabel)
        assertEquals("[calm, measured narration]", calm.snippet)

        val shy = TagCatalog.quickTags.first { it.label == "照れ" }
        assertEquals("照れ", shy.displayLabel)
        assertEquals("[hesitant, shy]", shy.snippet)

        val giggle = TagCatalog.quickTags.first { it.label == "笑い" }
        assertEquals("笑い", giggle.displayLabel)
        assertEquals("[soft breathy giggle]", giggle.snippet)
    }

    @Test
    fun inlineAndScopePayloadsMapToJapaneseNames() {
        assertEquals("笑い", TagCatalog.inlineDisplayName("soft breathy giggle"))
        assertEquals("間", TagCatalog.inlineDisplayName("pause"))
        assertEquals("照れ", TagCatalog.inlineDisplayName("hesitant, shy"))
        assertEquals("囁き", TagCatalog.scopeDisplayName("whisper"))
        assertEquals("強調", TagCatalog.scopeDisplayName("emphasis"))
        assertEquals("small unknown", TagCatalog.inlineDisplayName("small unknown"))
        assertEquals("custom", TagCatalog.scopeDisplayName("custom"))
    }

    @Test
    fun tagsAreGroupedIntoJapaneseCategories() {
        assertEquals("雰囲気", TagGroup.TONE.title)
        assertEquals("感情", TagGroup.EMOTION.title)
        assertEquals("声・息", TagGroup.VOICE.title)
        assertEquals("効果音", TagGroup.SOUND.title)
        assertEquals("間", TagGroup.PAUSE.title)
        assertEquals("範囲タグ", TagGroup.SCOPE.title)
        assertTrue(TagCatalog.quickTags.any { it.group == TagGroup.TONE })
        assertTrue(TagCatalog.quickTags.any { it.group == TagGroup.EMOTION })
        assertTrue(TagCatalog.quickTags.any { it.group == TagGroup.VOICE })
        assertTrue(TagCatalog.quickTags.any { it.group == TagGroup.SOUND })
        assertTrue(TagCatalog.quickTags.any { it.group == TagGroup.PAUSE })
        assertTrue(TagCatalog.scopedTags.all { it.group == TagGroup.SCOPE })
        assertNotNull(TagCatalog.scopedTags.firstOrNull { it.closing == "</whisper>" })
    }
}
