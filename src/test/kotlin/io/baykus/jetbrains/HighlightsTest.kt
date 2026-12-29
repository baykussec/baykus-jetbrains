package io.baykus.jetbrains

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighlightsTest {
    @Test
    fun aMarkPastTheEndOfAShortenedFileIsClamped() {
        assertEquals(2..2, clamp(9..9, 3))
        assertEquals(1..2, clamp(1..5, 3))
        assertNull(clamp(0..0, 0))
    }
}
