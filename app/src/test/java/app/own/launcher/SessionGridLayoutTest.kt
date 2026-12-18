package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionGridLayoutTest {
    private fun layout(count: Int, height: Int = 600, width: Int = 320, minRow: Int = 100) =
        sessionGridLayout(count, height, width, minRow, 72, 32, 72, 54)

    @Test fun sixAndEightReserveFourRows() {
        for (count in listOf(6, 8)) {
            val grid = layout(count)
            assertEquals(2, grid.columns)
            assertEquals(150, grid.rowHeight)
            assertEquals(72, grid.iconSize)
        }
    }

    @Test fun tenAndTwelveShrinkToFitTwoColumns() {
        val ten = layout(10)
        val twelve = layout(12)
        assertEquals(2, ten.columns)
        assertEquals(120, ten.rowHeight)
        assertEquals(66, ten.iconSize)
        assertEquals(2, twelve.columns)
        assertEquals(100, twelve.rowHeight)
        assertEquals(46, twelve.iconSize)
    }

    @Test fun manyAppsUseMoreColumnsButAllowOverflow() {
        val grid = layout(40)
        assertEquals(4, grid.columns)
        assertEquals(100, grid.rowHeight)
        assertTrue(grid.rowHeight * 10 > 600)
    }

    @Test fun narrowLargeTextLayoutKeepsTargetsAndCanScroll() {
        val grid = layout(12, height = 400, width = 200, minRow = 150)
        assertEquals(2, grid.columns)
        assertEquals(150, grid.rowHeight)
        assertTrue(grid.rowHeight * 6 > 400)
    }
}
