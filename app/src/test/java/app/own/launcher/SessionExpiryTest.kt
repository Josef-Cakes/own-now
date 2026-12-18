package app.own.launcher

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionExpiryTest {
    private val start = Instant.parse("2026-12-16T10:00:00Z")
    private val zone = ZoneId.of("UTC")
    private val disabled = Schedule(enabled = false)

    @Test fun timedSessionEndsAtDeadline() {
        val session = Session(start, 10L, start.plusSeconds(60))
        assertEquals(session, protectionAt(disabled, session, true, start.plusSeconds(59), zone))
        assertNull(protectionAt(disabled, session, true, start.plusSeconds(60), zone))
    }

    @Test fun untimedSessionContinuesWithoutMorningOrRoleLoss() {
        val session = Session(start, 10L)
        assertEquals(session, protectionAt(disabled, session, true, start.plusSeconds(86400), zone))
        assertNull(protectionAt(disabled, session, false, start.plusSeconds(60), zone))
    }

    @Test fun morningTakesPrecedenceOverTimedSession() {
        val session = Session(start, 10L, start.plusSeconds(3600))
        val morning = Schedule(startMinute = 10 * 60, endMinute = 11 * 60)
        assertEquals(true, protectionAt(morning, session, true, start.plusSeconds(60), zone) is MorningWindow)
    }
}
