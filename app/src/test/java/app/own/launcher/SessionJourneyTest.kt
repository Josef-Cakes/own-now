package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class SessionJourneyTest {
    private val start = Instant.parse("2026-12-20T00:00:00Z")

    @Test fun pagerKeepsSixAppsPerPageAndStableOrder() {
        assertEquals(listOf(emptyList<Int>()), sessionAppPages(emptyList<Int>()))
        assertEquals(listOf((1..6).toList(), (7..12).toList(), listOf(13)), sessionAppPages((1..13).toList()))
        assertEquals(listOf((1..6).toList()), sessionAppPages((1..6).toList()))
    }

    @Test fun sessionAddAuthorizesOnlyTheCurrentSelection() {
        val baseline = setOf(PHONE, "approved")
        val original = Session(start, 10, null, baseline, baseline)
        val added = original.copy(shortcutApps = baseline + "added")
        assertEquals(setOf(PHONE, "approved", "added"), added.directApps)
        assertEquals(baseline, added.baselineApps)
        assertEquals(baseline, original.directApps)
        assertEquals(baseline, Session(start.plusSeconds(100), 100, null, baseline, baseline).directApps)
    }

    @Test fun sessionRemoveRestrictsAndUndoRestoresAccess() {
        val selected = setOf(PHONE, "approved", "added")
        val original = Session(start, 10, null, setOf(PHONE, "approved"), selected)
        assertEquals(setOf(PHONE, "approved"), original.copy(shortcutApps = selected - "added").directApps)
        assertEquals(setOf(PHONE, "added"), original.copy(shortcutApps = selected - "approved").directApps)
        val removed = original.copy(shortcutApps = selected - "added")
        assertEquals(selected, removed.copy(shortcutApps = removed.shortcutApps + "added").directApps)
        assertEquals(setOf(PHONE), original.copy(shortcutApps = emptySet()).directApps)
    }

    @Test fun wholeMinutesUseCeilingForDeadlineAndFloorForElapsed() {
        val session = Session(start, 1000, start.plusSeconds(120))
        assertEquals(2L, remainingSessionMinutes(session, start))
        assertEquals(1L, remainingSessionMinutes(session, start.plusMillis(60001)))
        assertEquals(0L, remainingSessionMinutes(session, start.plusSeconds(120)))
        assertEquals(0L, elapsedSessionMinutes(session, 60999))
        assertEquals(1L, elapsedSessionMinutes(session, 61000))
    }

    @Test fun legacySessionUsesSavedChoicesButExplicitEmptySnapshotIsPreserved() {
        assertEquals(setOf(PHONE, "usual") to setOf(PHONE, "usual"),
            sessionAppSnapshot(setOf("usual"), null, null))
        assertEquals(setOf(PHONE) to setOf(PHONE),
            sessionAppSnapshot(setOf("usual"), emptySet(), emptySet()))
    }
}
