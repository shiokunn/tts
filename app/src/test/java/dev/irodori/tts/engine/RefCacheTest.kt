package dev.irodori.tts.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reference-cache eviction policy (pure selection logic). */
class RefCacheTest {

    private fun entries(vararg p: Pair<String, Long>) = p.toList()

    @Test
    fun keepsNewestPlusExcept() {
        val evict = refCacheEvictions(
            entries("/c/a.wav" to 10L, "/c/b.wav" to 30L, "/c/c.wav" to 20L, "/c/d.wav" to 40L),
            keep = 2,
            exceptPath = "/c/a.wav",
        )
        // except=a retained, newest other=d retained; b and c evicted.
        assertEquals(setOf("/c/b.wav", "/c/c.wav"), evict.toSet())
    }

    @Test
    fun underLimitEvictsNothing() {
        val evict = refCacheEvictions(
            entries("/c/a.wav" to 1L, "/c/b.wav" to 2L),
            keep = 4,
            exceptPath = "/c/a.wav",
        )
        assertTrue(evict.isEmpty())
    }

    @Test
    fun exceptIsOldestStillRetainedAndCountStrict() {
        val many = (0..9).map { "/c/f$it.wav" to it.toLong() }
        val evict = refCacheEvictions(many, keep = 4, exceptPath = "/c/f0.wav")
        // f0 (except) + newest 3 others (f9,f8,f7) survive => 6 evicted.
        assertEquals(6, evict.size)
        assertTrue("/c/f0.wav" !in evict)
    }
}
