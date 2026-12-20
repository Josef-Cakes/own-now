package app.own.launcher

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectionTest {
    private val manila = ZoneId.of("Asia/Manila")
    private val newYork = ZoneId.of("America/New_York")
    private val daily = Schedule()

    @Test fun startsInclusiveAndEndsExclusive() {
        assertNull(daily.current(at("2026-12-15T20:59:59Z"), manila))
        assertNotNull(daily.current(at("2026-12-15T21:00:00Z"), manila))
        assertNotNull(daily.current(at("2026-12-16T00:59:59Z"), manila))
        assertNull(daily.current(at("2026-12-16T01:00:00Z"), manila))
    }

    @Test fun honorsRepeatDaysAndLocalZone() {
        val monday = daily.copy(days = 1)
        val tuesdayManila = at("2026-12-14T21:00:00Z")
        assertNull(monday.current(tuesdayManila, manila))
        assertEquals(at("2026-12-20T21:00:00Z"), monday.nextStart(tuesdayManila, manila))
        assertNotNull(daily.current(tuesdayManila, manila))
        assertNull(daily.current(tuesdayManila, newYork))
    }

    @Test fun rejectsEmptyDayMaskAndOvernightOrEqualWindows() {
        assertFalse(Schedule.valid(300, 540, 0))
        assertFalse(Schedule.valid(1400, 120, ALL_DAYS))
        assertFalse(Schedule.valid(300, 300, ALL_DAYS))
        assertFalse(Schedule.valid(300, 1440, ALL_DAYS))
        assertFalse(Schedule.valid(300, 540, 128))
        assertTrue(Schedule.valid(0, 1439, ALL_DAYS))
    }

    @Test fun springGapClampsTheMissingBoundary() {
        val schedule = Schedule(startMinute = 150, endMinute = 240)
        val before = at("2026-03-08T06:59:59Z")
        val boundary = at("2026-03-08T07:00:00Z")
        assertEquals(boundary, schedule.nextStart(before, newYork))
        assertNull(schedule.current(before, newYork))
        assertEquals(boundary, schedule.current(boundary, newYork)?.start)
    }

    @Test fun fallOverlapSpansBothOccurrencesWithoutRestarting() {
        val schedule = Schedule(startMinute = 75, endMinute = 105)
        val first = schedule.current(at("2026-11-01T05:20:00Z"), newYork)
        val second = schedule.current(at("2026-11-01T06:20:00Z"), newYork)
        assertNotNull(first)
        assertEquals(first?.key, second?.key)
        assertEquals(at("2026-11-01T06:45:00Z"), second?.end)
        assertNull(schedule.current(at("2026-11-01T06:45:00Z"), newYork))
    }

    @Test fun homeRoleIsRequiredForEitherProtectionMode() {
        val withinMorning = at("2026-12-15T23:00:00Z")
        val manual = Session(at("2026-12-15T19:00:00Z"), 1000L)
        assertNull(protectionAt(daily, manual, false, withinMorning, manila))
        assertNull(protectionAt(daily, manual, false, at("2026-12-15T20:00:00Z"), manila))
    }

    @Test fun morningEndsManualSessionEvenWhenDeviceMissedWholeWindow() {
        val manual = Session(at("2026-12-15T19:00:00Z"), 1000L)
        assertEquals(manual, protectionAt(daily, manual, true, at("2026-12-15T20:00:00Z"), manila))
        assertTrue(protectionAt(daily, manual, true, at("2026-12-15T21:00:00Z"), manila) is MorningWindow)
        assertNull(protectionAt(daily, manual, true, at("2026-12-16T02:00:00Z"), manila))
    }

    @Test fun disabledMorningDoesNotEndAnIntentionalSession() {
        val manual = Session(at("2026-12-15T19:00:00Z"), 1000L)
        val disabled = daily.copy(enabled = false)
        assertNull(disabled.nextStart(manual.started, manila))
        assertEquals(manual, protectionAt(disabled, manual, true, at("2026-12-16T02:00:00Z"), manila))
    }

    @Test fun countdownChecksElapsedDeadlineAndUrgentAccessCanSkip() {
        val session = Session(at("2026-12-16T02:00:00Z"), 5L)
        val request = AppAccess(session.key, readyAt = 20 * MINUTE_MS)
        assertFalse(request.canGrant(session, 20 * MINUTE_MS - 1, urgent = false))
        assertTrue(request.canGrant(session, 20 * MINUTE_MS, urgent = false))
        assertTrue(request.canGrant(session, 6L, urgent = true))
        assertFalse(request.canGrant(session.copy(elapsedStart = 7L), 20 * MINUTE_MS, urgent = false))
    }

    @Test fun grantsExpireAtFiveMinutesAndNeverCrossProtectionPeriods() {
        val now = at("2026-12-16T02:00:00Z")
        val manual = Session(now, 1000L)
        val deadline = grantDeadline(manual, now, 1000L)
        val approved = AppAccess(manual.key, grantUntil = deadline)
        assertEquals(301000L, deadline)
        assertTrue(approved.permits(manual, deadline - 1))
        assertFalse(approved.permits(manual, deadline))
        assertFalse(approved.permits(manual.copy(elapsedStart = 1001L), 1500L))
        assertFalse(approved.canGrant(manual, deadline + 1, urgent = false))
    }

    @Test fun morningGrantIsClampedToScheduleEnd() {
        val now = at("2026-12-16T00:58:00Z")
        val window = requireNotNull(daily.current(now, manila))
        assertEquals(124000L, grantDeadline(window, now, 4000L))
        assertEquals(4000L, grantDeadline(window, window.end, 4000L))
    }

    @Test fun chosenGrantDurationAndSessionEndAreRespected() {
        val now = at("2026-12-16T02:00:00Z")
        val session = Session(now, 1000L)
        assertEquals(601000L, grantDeadline(session, now, 1000L, minutes = 10))
        val timed = session.copy(expiresAt = now.plusSeconds(90))
        assertEquals(91000L, grantDeadline(timed, now, 1000L, minutes = 10))
        assertEquals(61000L, grantDeadline(timed, now, 1000L, minutes = 1))
        val grant = AppAccess(session.key, grantUntil = grantDeadline(session, now, 1000L, 1))
        assertTrue(grant.permits(session, 60999L))
        assertFalse(grant.permits(session, 61000L))
    }

    private fun at(value: String) = Instant.parse(value)
}
