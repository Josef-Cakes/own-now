package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionOrderTest {
    @Test fun selectedAppsMoveFirstAndEachGroupKeepsBaseOrder() {
        val base = listOf(PHONE, "alpha", "bravo", "charlie", "delta")
        assertEquals(listOf(PHONE, "bravo", "delta", "alpha", "charlie"),
            selectionOrder(base, setOf("bravo", "delta")))
        assertEquals(listOf(PHONE, "alpha", "bravo", "delta", "charlie"),
            selectionOrder(base, setOf("bravo", "alpha", "delta")))
        assertEquals(listOf(PHONE, "alpha", "delta", "bravo", "charlie"),
            selectionOrder(base, setOf("alpha", "delta")))
    }

    @Test fun phoneIsPinnedAndMissingOrDuplicateAppsAreIgnored() {
        assertEquals(listOf(PHONE, "b", "a"),
            selectionOrder(listOf("a", PHONE, "b", "b"), setOf("b", "missing")))
    }

    @Test fun oldReviewScreenRestoresToUnifiedSetup() {
        assertEquals("SESSION_SETUP", restoredPageName("REVIEW"))
        assertEquals("MORNING_DELAY", restoredPageName("MORNING_DELAY"))
        assertEquals("DELAY", restoredPageName("DELAY"))
        assertNull(restoredPageName(null))
    }

    @Test fun weekdayColumnsFitLabelsAndTouchTargets() {
        assertEquals(7, weekdayColumns(360, 48, 4))
        assertEquals(4, weekdayColumns(336, 80, 4))
        assertEquals(3, weekdayColumns(250, 80, 4))
        assertEquals(2, weekdayColumns(160, 76, 4))
    }
}
