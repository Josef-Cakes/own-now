package app.own.launcher

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private const val MINUTES_PER_DAY = 24 * 60
const val ALL_DAYS = 127
const val MINUTE_MS = 60_000L
const val GRANT_MS = 5 * MINUTE_MS

data class Schedule(
    val enabled: Boolean = true,
    val startMinute: Int = 5 * 60,
    val endMinute: Int = 9 * 60,
    val days: Int = ALL_DAYS
) {
    init {
        require(valid(startMinute, endMinute, days))
    }

    fun isSelected(day: DayOfWeek) = days and (1 shl (day.value - 1)) != 0

    fun current(now: Instant, zone: ZoneId): MorningWindow? {
        if (!enabled) return null
        return window(now.atZone(zone).toLocalDate(), zone)?.takeIf {
            now >= it.start && now < it.end
        }
    }

    fun nextStart(after: Instant, zone: ZoneId): Instant? {
        if (!enabled) return null
        val firstDay = after.atZone(zone).toLocalDate()
        // Two weeks also covers an occurrence lost to a skipped local date.
        return (0L..14L).asSequence()
            .mapNotNull { window(firstDay.plusDays(it), zone)?.start }
            .firstOrNull { it > after }
    }

    private fun window(date: LocalDate, zone: ZoneId): MorningWindow? {
        if (!isSelected(date.dayOfWeek)) return null
        val start = boundary(date, startMinute, zone, false)
        val end = boundary(date, endMinute, zone, true)
        return if (start < end) MorningWindow(start, end) else null
    }

    private fun boundary(date: LocalDate, minute: Int, zone: ZoneId, isEnd: Boolean): Instant {
        val local = date.atTime(LocalTime.of(minute / 60, minute % 60))
        val offsets = zone.rules.getValidOffsets(local)
        // Clamp a missing time to the transition and span a repeated time only once.
        if (offsets.isEmpty()) return checkNotNull(zone.rules.getTransition(local)).instant
        return local.toInstant(if (isEnd) offsets.last() else offsets.first())
    }

    companion object {
        fun valid(start: Int, end: Int, days: Int): Boolean =
            start in 0 until MINUTES_PER_DAY && end in 0 until MINUTES_PER_DAY &&
                start < end && days in 1..ALL_DAYS
    }
}

sealed interface Protection {
    val key: String
}

data class MorningWindow(val start: Instant, val end: Instant) : Protection {
    override val key = "morning:${start.toEpochMilli()}:${end.toEpochMilli()}"
}

data class Session(val started: Instant, val elapsedStart: Long, val expiresAt: Instant? = null) : Protection {
    override val key = "session:$elapsedStart"
}

fun protectionAt(
    schedule: Schedule,
    session: Session?,
    hasHomeRole: Boolean,
    now: Instant,
    zone: ZoneId
): Protection? {
    if (!hasHomeRole) return null
    schedule.current(now, zone)?.let { return it }
    if (session == null) return null
    if (session.expiresAt?.let { now >= it } == true) return null
    val nextMorning = schedule.nextStart(session.started, zone)
    return session.takeUnless { nextMorning != null && nextMorning <= now }
}

data class AppAccess(
    val period: String,
    val readyAt: Long? = null,
    val grantUntil: Long? = null
) {
    fun permits(mode: Protection, elapsed: Long) =
        period == mode.key && grantUntil != null && elapsed < grantUntil

    fun waitingUntil(mode: Protection) = readyAt.takeIf { period == mode.key }

    fun canGrant(mode: Protection, elapsed: Long, urgent: Boolean): Boolean =
        urgent || waitingUntil(mode)?.let { elapsed >= it } == true
}

fun grantDeadline(mode: Protection, now: Instant, elapsed: Long): Long {
    val remaining = (mode as? MorningWindow)?.let {
        (it.end.toEpochMilli() - now.toEpochMilli()).coerceIn(0L, GRANT_MS)
    } ?: GRANT_MS
    return elapsed + remaining
}
