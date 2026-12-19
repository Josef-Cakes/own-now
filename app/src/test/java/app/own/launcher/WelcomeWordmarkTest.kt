package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomeWordmarkTest {
    @Test
    fun spellsTheThreeWordsInOrderAndHoldsTheLastWord() {
        assertEquals("OWN", textAt(0f))
        assertEquals("WON", textAt(625f))
        assertEquals("NOW", textAt(1_110f))
        assertEquals("NOW", textAt(WELCOME_MOTION_DURATION_MS.toFloat() + 500f))
    }

    @Test
    fun oPassesAboveWDuringTheFirstExchange() {
        val frame = welcomeWordmarkAt(350f)
        assertEquals(frame.horizontalSlot(WelcomeGlyph.O), frame.horizontalSlot(WelcomeGlyph.W), 0.001f)
        assertTrue(frame.verticalArc(WelcomeGlyph.O) < 0f)
        assertEquals(0f, frame.verticalArc(WelcomeGlyph.W), 0f)
    }

    @Test
    fun nAndWPassOnOppositeSidesOfTheStationaryO() {
        val frame = welcomeWordmarkAt(905f)
        assertEquals(0f, frame.horizontalSlot(WelcomeGlyph.O), 0f)
        assertEquals(0f, frame.verticalArc(WelcomeGlyph.O), 0f)
        assertTrue(frame.verticalArc(WelcomeGlyph.N) < 0f)
        assertTrue(frame.verticalArc(WelcomeGlyph.W) > 0f)
    }

    private fun textAt(ms: Float): String {
        val frame = welcomeWordmarkAt(ms)
        return WelcomeGlyph.entries.sortedBy(frame::horizontalSlot).joinToString("") { it.label }
    }
}
