package io.github.therepos.cues

import java.util.Calendar
import java.util.TimeZone

/** One calendar event as Up next needs it. All-day events carry the day's bounds in UTC, as the calendar gives them. */
data class PlanEvent(val begin: Long, val end: Long, val title: String, val allDay: Boolean = false)

/**
 * Up next: which events are listed and in what order, and the thin day bar above them (how much
 * of the day is used, where today's events lie, where now is). Pure, so it can be unit tested.
 */
object DayPlan {
    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 24 * HOUR_MS

    /** The bar shows at least from 07:00 to 23:00. */
    const val FROM_HOUR = 7
    const val TO_HOUR = 23

    /** A row of the list. */
    const val UNDER_WAY = 0
    const val ALL_DAY = 1
    const val COMING = 2

    class Row(val kind: Int, val event: PlanEvent)

    /** A mark on the bar, from 0 (its left end) to 1. */
    const val PAST = 0
    const val NOW = 1
    const val LATER = 2

    data class Mark(val from: Float, val to: Float, val state: Int)

    /** The first moment of the day [nowMs] lies in, in [zone]. */
    fun dayStart(nowMs: Long, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = nowMs
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** True when the all-day [event] covers the day that starts at [dayStart] in [zone]. */
    fun allDayToday(event: PlanEvent, dayStart: Long, zone: TimeZone): Boolean {
        if (!event.allDay) return false
        // The calendar keeps all-day events from midnight to midnight in UTC, whatever the zone.
        val today = dayStart + zone.getOffset(dayStart)
        return event.begin <= today && today < event.end
    }

    /**
     * The rows of Up next at [nowMs], at most [max]: the events under way first, then the coming
     * ones by their start, and today's all-day events last, as they need no watching. Events
     * that are over, and all-day events of other days, are left out. When there are more than
     * [max], the coming ones furthest away are dropped, not the all-day events.
     */
    fun rows(events: List<PlanEvent>, nowMs: Long, dayStart: Long, zone: TimeZone, max: Int): List<Row> {
        val limit = max.coerceAtLeast(0)
        val timed = events.filter { !it.allDay && it.end > nowMs }.sortedBy { it.begin }
        val allDay = events.filter { allDayToday(it, dayStart, zone) }
        val out = ArrayList<Row>()
        timed.filter { it.begin <= nowMs }.forEach { out.add(Row(UNDER_WAY, it)) }
        timed.filter { it.begin > nowMs }.forEach { out.add(Row(COMING, it)) }
        val kept = out.take((limit - allDay.size).coerceAtLeast(0)).toMutableList()
        allDay.forEach { kept.add(Row(ALL_DAY, it)) }
        return kept.take(limit)
    }

    /**
     * The event a tap on the day bar goes to, or null when there is none. [x] is where the tap
     * was, from 0 (the left end of the bar) to 1, and [near] how close to the line for now still
     * counts as on it. On the line: the event under way, or else the next one coming, whatever
     * its day. Elsewhere: the one of today's events still listed (not over) that is nearest in
     * time to that point, the earlier of two equally near; with none left today, as on the line.
     */
    fun pick(
        events: List<PlanEvent>, dayStart: Long, from: Long, to: Long, nowMs: Long, x: Float, near: Float
    ): PlanEvent? {
        val listed = events.filter { !it.allDay && it.end > nowMs }.sortedBy { it.begin }
        val current = listed.firstOrNull()
        if (kotlin.math.abs(x - fraction(nowMs, from, to)) <= near) return current
        val dayEnd = dayStart + DAY_MS
        val at = from + ((to - from).toDouble() * x.coerceIn(0f, 1f)).toLong()
        var best: PlanEvent? = null
        var bestGap = Long.MAX_VALUE
        for (event in listed) {
            if (event.begin >= dayEnd) continue
            val begin = maxOf(event.begin, dayStart)
            val end = minOf(event.end, dayEnd)
            val gap = if (at < begin) begin - at else if (at > end) at - end else 0L
            if (gap < bestGap) {
                best = event
                bestGap = gap
            }
        }
        return best ?: current
    }

    /**
     * Where the fraction [f] of the day bar is drawn, in pixels from the left of a bar [width]
     * wide. The ends are rounded, so the day runs between them, [inset] in from each side: a mark
     * at the very start or end of the day is then as tall as the bar, not cut by the rounding.
     */
    fun barX(f: Float, width: Float, inset: Float): Float {
        val inner = (width - 2f * inset).coerceAtLeast(0f)
        return inset + inner * f.coerceIn(0f, 1f)
    }

    /** The other way round: the fraction of the day bar at [x] pixels from its left. */
    fun barFraction(x: Float, width: Float, inset: Float): Float {
        val inner = width - 2f * inset
        return if (inner <= 0f) 0f else ((x - inset) / inner).coerceIn(0f, 1f)
    }

    /** Whole minutes until [endMs], rounded up, never less than 1 while it is under way. */
    fun minutesLeft(endMs: Long, nowMs: Long): Int = (((endMs - nowMs) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)

    /** "24 min left", "1 h 5 min left", "2 h left". */
    fun leftText(endMs: Long, nowMs: Long): String {
        val minutes = minutesLeft(endMs, nowMs)
        return when {
            minutes < 60 -> "$minutes min left"
            minutes % 60 == 0 -> "${minutes / 60} h left"
            else -> "${minutes / 60} h ${minutes % 60} min left"
        }
    }

    /**
     * Today's timed events, cut to the day that starts at [dayStart]. One without a length (a
     * reminder at 23:59, say) counts too: [marks] gives it the least width.
     */
    fun today(events: List<PlanEvent>, dayStart: Long): List<PlanEvent> {
        val dayEnd = dayStart + DAY_MS
        return events.filter {
            !it.allDay && it.begin < dayEnd && it.end >= it.begin && (it.end > dayStart || it.begin >= dayStart)
        }
            .map { it.copy(begin = maxOf(it.begin, dayStart), end = minOf(it.end, dayEnd)) }
            .sortedBy { it.begin }
    }

    /**
     * What the bar covers: from the earlier of 07:00 and the first event's start (down to the
     * hour) to the later of 23:00 and the last event's end (up to the hour), inside the day.
     * [today] is what [today] returned.
     */
    fun range(dayStart: Long, today: List<PlanEvent>): Pair<Long, Long> {
        var from = dayStart + FROM_HOUR * HOUR_MS
        var to = dayStart + TO_HOUR * HOUR_MS
        for (event in today) {
            val startHour = dayStart + ((event.begin - dayStart) / HOUR_MS) * HOUR_MS
            val endHour = dayStart + ((event.end - dayStart + HOUR_MS - 1) / HOUR_MS) * HOUR_MS
            from = minOf(from, startHour)
            to = maxOf(to, endHour)
        }
        return Pair(maxOf(from, dayStart), minOf(to, dayStart + DAY_MS))
    }

    /** Where [ms] is on a bar that covers [from] to [to]: 0 at its left end, 1 at its right. */
    fun fraction(ms: Long, from: Long, to: Long): Float =
        if (to <= from) 0f else ((ms - from).toFloat() / (to - from).toFloat()).coerceIn(0f, 1f)

    /**
     * The marks for [today]'s events. One that is over is [PAST], one still to come [LATER], and
     * one under way is split at now into a [PAST] and a [NOW] part. A short event still gets
     * [minWidth] of the bar, so that it can be seen, and that width stays inside the bar: at the
     * end of the day it reaches back from the end.
     */
    fun marks(today: List<PlanEvent>, from: Long, to: Long, nowMs: Long, minWidth: Float): List<Mark> {
        val out = ArrayList<Mark>()
        for (event in today) {
            var left = fraction(event.begin, from, to)
            var right = fraction(event.end, from, to)
            if (right - left < minWidth) {
                right = (left + minWidth).coerceAtMost(1f)
                left = (right - minWidth).coerceAtLeast(0f)
            }
            when {
                event.end <= nowMs -> out.add(Mark(left, right, PAST))
                event.begin >= nowMs -> out.add(Mark(left, right, LATER))
                else -> {
                    val now = fraction(nowMs, from, to).coerceIn(left, right)
                    if (now > left) out.add(Mark(left, now, PAST))
                    if (right > now) out.add(Mark(now, right, NOW))
                }
            }
        }
        return out
    }
}

/** Pausing Cues: for how long, and how that is said. */
object PauseRules {
    const val ONE_HOUR = "1 h"
    const val THREE_HOURS = "3 h"
    const val TOMORROW = "Tomorrow"
    const val UNTIL_RESUMED = "Until I resume"

    /** The choices in the order they are offered. */
    val CHOICES = listOf(ONE_HOUR, THREE_HOURS, TOMORROW, UNTIL_RESUMED)

    /** Kept as the end of a pause that only "Resume" ends. */
    const val NO_END = Long.MAX_VALUE

    /** The hour "Tomorrow" ends at, the next morning. */
    const val MORNING_HOUR = 6

    /** When a pause chosen at [nowMs] ends. */
    fun until(choice: String, nowMs: Long, zone: TimeZone): Long = when (choice) {
        ONE_HOUR -> nowMs + DayPlan.HOUR_MS
        THREE_HOURS -> nowMs + 3 * DayPlan.HOUR_MS
        TOMORROW -> {
            val c = Calendar.getInstance(zone)
            c.timeInMillis = nowMs
            c.add(Calendar.DAY_OF_YEAR, 1)
            c.set(Calendar.HOUR_OF_DAY, MORNING_HOUR)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            c.timeInMillis
        }
        else -> NO_END
    }

    /** True while a pause that ends at [until] (0 for none) is on at [nowMs]. */
    fun paused(until: Long, nowMs: Long): Boolean = until != 0L && nowMs < until

    /** True when a pause was set and has run out, so that "Resumed" can be noted once. */
    fun ranOut(until: Long, nowMs: Long): Boolean = until != 0L && until != NO_END && nowMs >= until

    /**
     * "Paused until 9:00 pm", "Paused until tomorrow 6:00 am", or "Paused" when only Resume ends
     * it. [timeOf] writes a time the way the phone is set to.
     */
    fun text(until: Long, nowMs: Long, zone: TimeZone, timeOf: (Long) -> String): String {
        if (until == NO_END) return "Paused"
        val days = (DayPlan.dayStart(until, zone) - DayPlan.dayStart(nowMs, zone) + DayPlan.HOUR_MS * 12) / DayPlan.DAY_MS
        return when {
            days <= 0L -> "Paused until ${timeOf(until)}"
            days == 1L -> "Paused until tomorrow ${timeOf(until)}"
            else -> "Paused until ${timeOf(until)} in $days days"
        }
    }
}
