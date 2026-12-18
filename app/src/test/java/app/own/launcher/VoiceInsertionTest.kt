package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceInsertionTest {
    private fun insert(draft: String, start: Int, end: Int, speech: String): String {
        val insertion = voiceInsertion(draft, start, end, speech)
        return draft.replaceRange(insertion.start, insertion.end, insertion.text)
    }

    @Test fun keepsTheRestOfTheDraftAroundTheCursor() {
        assertEquals("hello world again", insert("hello again", 6, 6, "world"))
        assertEquals("hello world again", insert("helloagain", 5, 5, "world"))
    }

    @Test fun replacesTheSelectedTextAndRespectsPunctuation() {
        assertEquals("hello world!", insert("hello there!", 6, 11, "world"))
        assertEquals("world, again", insert(", again", 0, 0, "world"))
    }

    @Test fun missingCursorAppendsWithoutDeletingTheDraft() {
        assertEquals("hello world", insert("hello", -1, -1, "world"))
    }
}
