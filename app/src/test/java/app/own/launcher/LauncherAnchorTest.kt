package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherAnchorTest {
    @Test fun preservesKeyWhenAppsMove() {
        assertEquals(2, restoreLauncherAnchor(listOf("a", "new", "b", "c"), "b", 1))
    }

    @Test fun usesNearestPositionWhenKeyDisappears() {
        assertEquals(1, restoreLauncherAnchor(listOf("a", "c"), "b", 1))
        assertEquals(1, restoreLauncherAnchor(listOf("a", "b"), "gone", 9))
        assertEquals(0, restoreLauncherAnchor(emptyList(), "gone", 5))
    }
}
