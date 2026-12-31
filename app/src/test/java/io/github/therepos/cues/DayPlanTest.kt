package io.github.therepos.cues

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayPlanTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val singapore = TimeZone.getTimeZone("Asia/Singapore")
    private val h = DayPlan.HOUR_MS
    private val m = 60_000L

    /** Midnight UTC at the start of Thursday 31 December 2026. */
    private val day = 1_798_675_200_000L

    private fun at(hour: Int, minute: Int = 0) = day + hour * h + minute * m
    private fun event(from: Long, to: Long, title: String = "e") = PlanEvent(from, to, title)

    @Test
    fun theDayStartsAtThePhonesOwnMidnight() {
        assertEquals(day, DayPlan.dayStart(at(14, 36), utc))
        assertEquals(day, DayPlan.dayStart(day, utc))
        // 14:36 UTC is 22:36 in Singapore, whose day began at 16:00 UTC the day before.
        assertEquals(day - 8 * h, DayPlan.dayStart(at(14, 36), singapore))
        assertEquals(day + 16 * h, DayPlan.dayStart(at(16, 1), singapore))
    }

    @Test
    fun theEventUnderWayComesFirstThenTheComingOnes() {
        val now = at(14, 36)
        val events = listOf(
            event(at(15), at(16), "accountant"),
            event(at(14), at(15), "budget"),
            event(at(9), at(10), "over"),
            event(at(40), at(41), "tomorrow")
        )
        val rows = DayPlan.rows(events, now, day, utc, 10)
        assertEquals(listOf("budget", "accountant", "tomorrow"), rows.map { it.event.title })
        assertEquals(listOf(DayPlan.UNDER_WAY, DayPlan.COMING, DayPlan.COMING), rows.map { it.kind })
        // An event that begins this very minute is under way; one that ends now is over.
        assertEquals(DayPlan.UNDER_WAY, DayPlan.rows(listOf(event(now, now + h)), now, day, utc, 10)[0].kind)
        assertTrue(DayPlan.rows(listOf(event(now - h, now)), now, day, utc, 10).isEmpty())
    }

    @Test
    fun todaysAllDayEventsComeLastAfterTheComingOnes() {
        val now = at(14, 36)
        val events = listOf(
            event(at(15), at(16), "later"),
            PlanEvent(day, day + DayPlan.DAY_MS, "holiday", allDay = true),
            PlanEvent(day + DayPlan.DAY_MS, day + 2 * DayPlan.DAY_MS, "tomorrow all day", allDay = true),
            event(at(14), at(15), "now"),
            PlanEvent(day, day + DayPlan.DAY_MS, "birthday", allDay = true),
            event(at(23, 59), at(23, 59), "reminder"),
            event(at(33), at(34), "tomorrow")
        )
        val rows = DayPlan.rows(events, now, day, utc, 10)
        // What the owner saw on 31 Dec 2026: two all-day events took both rows in sight and hid
        // the event at 23:59. They now come after every timed event, tomorrow's too.
        assertEquals(listOf("now", "later", "reminder", "tomorrow", "holiday", "birthday"), rows.map { it.event.title })
        assertEquals(
            listOf(DayPlan.UNDER_WAY, DayPlan.COMING, DayPlan.COMING, DayPlan.COMING, DayPlan.ALL_DAY, DayPlan.ALL_DAY),
            rows.map { it.kind }
        )
        // With nothing under way the next coming event is the first row.
        val evening = DayPlan.rows(events, at(20, 35), day, utc, 10)
        assertEquals(listOf("reminder", "tomorrow", "holiday", "birthday"), evening.map { it.event.title })
        assertEquals(DayPlan.COMING, evening[0].kind)
        // In Singapore it is already 22:36 on the 31st: the all-day event of the 31st still counts,
        // although its bounds are kept in UTC.
        val there = DayPlan.dayStart(now, singapore)
        assertTrue(DayPlan.allDayToday(events[1], there, singapore))
        assertFalse(DayPlan.allDayToday(events[2], there, singapore))
        assertFalse(DayPlan.allDayToday(events[0], there, singapore))
    }

    @Test
    fun whenThereAreTooManyTheFurthestComingOnesGoNotTheAllDayOnes() {
        val now = at(8)
        val events = (9..22).map { event(at(it), at(it, 30), "e$it") } +
            PlanEvent(day, day + DayPlan.DAY_MS, "holiday", allDay = true)
        val rows = DayPlan.rows(events, now, day, utc, 10)
        assertEquals(10, rows.size)
        assertEquals("e9", rows[0].event.title)
        assertEquals("e17", rows[8].event.title)
        assertEquals("holiday", rows[9].event.title)
        assertTrue(DayPlan.rows(events, now, day, utc, 0).isEmpty())
    }

    @Test
    fun noMoreRowsThanAsked() {
        val now = at(8)
        val events = (9..22).map { event(at(it), at(it, 30), "e$it") }
        assertEquals(10, DayPlan.rows(events, now, day, utc, 10).size)
        assertEquals("e9", DayPlan.rows(events, now, day, utc, 10)[0].event.title)
        assertTrue(DayPlan.rows(events, now, day, utc, 0).isEmpty())
    }

    @Test
    fun theTimeLeftIsRoundedUpAndSaidInPlainWords() {
        assertEquals(24, DayPlan.minutesLeft(at(15), at(14, 36)))
        assertEquals(24, DayPlan.minutesLeft(at(15), at(14, 36) + 59_000))
        assertEquals(1, DayPlan.minutesLeft(at(15), at(15) - 1))
        assertEquals("24 min left", DayPlan.leftText(at(15), at(14, 36)))
        assertEquals("1 h left", DayPlan.leftText(at(15), at(14)))
        assertEquals("1 h 5 min left", DayPlan.leftText(at(15, 5), at(14)))
        assertEquals("59 min left", DayPlan.leftText(at(15), at(14, 1)))
    }

    @Test
    fun theBarCoversSevenToElevenAtLeast() {
        assertEquals(Pair(at(7), at(23)), DayPlan.range(day, emptyList()))
        val inside = DayPlan.today(listOf(event(at(9), at(10)), event(at(15), at(16, 30))), day)
        assertEquals(Pair(at(7), at(23)), DayPlan.range(day, inside))
    }

    @Test
    fun theBarGrowsToTakeInAnEarlyOrALateEventByTheHour() {
        val early = DayPlan.today(listOf(event(at(5, 40), at(6, 10))), day)
        assertEquals(Pair(at(5), at(23)), DayPlan.range(day, early))
        val late = DayPlan.today(listOf(event(at(22), at(23, 20))), day)
        assertEquals(Pair(at(7), at(24)), DayPlan.range(day, late))
        // On the hour already: no further.
        val exact = DayPlan.today(listOf(event(at(6), at(7))), day)
        assertEquals(Pair(at(6), at(23)), DayPlan.range(day, exact))
    }

    @Test
    fun onlyTodaysTimedEventsAreOnTheBarCutToTheDay() {
        val events = listOf(
            event(at(-2), at(1), "from last night"),
            event(at(23), at(26), "into tomorrow"),
            event(at(30), at(31), "tomorrow"),
            PlanEvent(day, day + DayPlan.DAY_MS, "all day", allDay = true),
            event(at(10), at(10), "no length"),
            event(at(24), at(24), "no length at tomorrow's midnight"),
            event(at(11), at(10), "ends before it begins")
        )
        val today = DayPlan.today(events, day)
        // An event without a length is on the bar too (it used to be left out).
        assertEquals(listOf("from last night", "no length", "into tomorrow"), today.map { it.title })
        assertEquals(day, today[0].begin)
        assertEquals(at(24), today[2].end)
        // The bar never leaves the day.
        assertEquals(Pair(day, at(24)), DayPlan.range(day, today))
    }

    @Test
    fun nowAndTheEventsArePlacedAlongTheBar() {
        val from = at(7)
        val to = at(23)
        assertEquals(0f, DayPlan.fraction(at(7), from, to), 0.0001f)
        assertEquals(0.5f, DayPlan.fraction(at(15), from, to), 0.0001f)
        assertEquals(1f, DayPlan.fraction(at(23), from, to), 0.0001f)
        // Before the bar begins and after it ends, now sits at its end.
        assertEquals(0f, DayPlan.fraction(at(3), from, to), 0.0001f)
        assertEquals(1f, DayPlan.fraction(at(23, 30), from, to), 0.0001f)
        assertEquals(0f, DayPlan.fraction(at(9), from, from), 0.0001f)
    }

    @Test
    fun marksArePastUnderWayOrLater() {
        val from = at(7)
        val to = at(23)
        val now = at(15)
        val today = DayPlan.today(
            listOf(event(at(9), at(11)), event(at(14), at(16)), event(at(19), at(21))), day
        )
        val marks = DayPlan.marks(today, from, to, now, 0.01f)
        assertEquals(4, marks.size)
        assertEquals(DayPlan.Mark(0.125f, 0.25f, DayPlan.PAST), marks[0])
        // The one under way is split at now.
        assertEquals(DayPlan.Mark(0.4375f, 0.5f, DayPlan.PAST), marks[1])
        assertEquals(DayPlan.Mark(0.5f, 0.5625f, DayPlan.NOW), marks[2])
        assertEquals(DayPlan.Mark(0.75f, 0.875f, DayPlan.LATER), marks[3])
    }

    @Test
    fun aShortEventStillGetsAMarkThatCanBeSeen() {
        val from = at(7)
        val to = at(23)
        val short = DayPlan.today(listOf(event(at(15), at(15, 5))), day)
        val mark = DayPlan.marks(short, from, to, at(8), 0.02f).single()
        assertEquals(0.5f, mark.from, 0.0001f)
        assertEquals(0.52f, mark.to, 0.0001f)
        // At the very end of the bar it is moved in, not cut off.
        val last = DayPlan.today(listOf(event(at(22, 55), at(23))), day)
        val end = DayPlan.marks(last, from, to, at(8), 0.02f).single()
        assertEquals(1f, end.to, 0.0001f)
        assertEquals(0.98f, end.from, 0.0001f)
        assertTrue(DayPlan.marks(emptyList(), from, to, at(8), 0.02f).isEmpty())
    }

    @Test
    fun anEventAtTheEndOfTheDayIsWhollyInsideTheBar() {
        val now = at(20, 35)
        val width = 800f
        val inset = 10f
        val minWidth = 0.01f
        val cases = listOf(
            event(at(23, 59), at(23, 59), "no length, a minute before midnight"),
            event(at(23, 30), at(24, 30), "over midnight"),
            event(at(23, 59), at(24), "the last minute"),
            event(at(23), at(23), "no length, at eleven")
        )
        for (case in cases) {
            val today = DayPlan.today(listOf(case), day)
            assertEquals(case.title, 1, today.size)
            val (from, to) = DayPlan.range(day, today)
            // The bar ends at the hour after the event, never beyond the day.
            assertTrue(case.title, to >= today[0].end && to <= at(24))
            val mark = DayPlan.marks(today, from, to, now, minWidth).single()
            assertEquals(case.title, DayPlan.LATER, mark.state)
            assertTrue(case.title, mark.from >= 0f && mark.to <= 1f)
            assertTrue(case.title, mark.to - mark.from >= minWidth - 0.0001f)
            // Drawn between the rounded ends, at full height: not in the rounding, not outside.
            val left = DayPlan.barX(mark.from, width, inset)
            val right = DayPlan.barX(mark.to, width, inset)
            assertTrue(case.title, left >= inset && right <= width - inset + 0.001f)
            assertTrue(case.title, right - left >= minWidth * (width - 2 * inset) - 0.01f)
        }
        // 23:59 with no length: the bar runs to midnight and the mark reaches back from its end.
        val reminder = DayPlan.today(listOf(cases[0]), day)
        assertEquals(Pair(at(7), at(24)), DayPlan.range(day, reminder))
        val mark = DayPlan.marks(reminder, at(7), at(24), now, minWidth).single()
        assertEquals(1f, mark.to, 0.002f)
        // The same at the start of the day.
        val first = DayPlan.today(listOf(event(at(0), at(0), "midnight")), day)
        val start = DayPlan.marks(first, day, at(23), now, minWidth).single()
        assertEquals(0f, start.from, 0.0001f)
        assertEquals(inset, DayPlan.barX(start.from, width, inset), 0.001f)
    }

    @Test
    fun theBarIsDrawnBetweenItsRoundedEndsAndATapIsReadBackTheSameWay() {
        assertEquals(10f, DayPlan.barX(0f, 800f, 10f), 0.001f)
        assertEquals(400f, DayPlan.barX(0.5f, 800f, 10f), 0.001f)
        assertEquals(790f, DayPlan.barX(1f, 800f, 10f), 0.001f)
        assertEquals(790f, DayPlan.barX(1.4f, 800f, 10f), 0.001f)
        assertEquals(0.5f, DayPlan.barFraction(400f, 800f, 10f), 0.0001f)
        // A tap on a rounded end counts as that end of the day.
        assertEquals(0f, DayPlan.barFraction(3f, 800f, 10f), 0.0001f)
        assertEquals(1f, DayPlan.barFraction(799f, 800f, 10f), 0.0001f)
        assertEquals(0.25f, DayPlan.barFraction(DayPlan.barX(0.25f, 800f, 10f), 800f, 10f), 0.0001f)
        // A bar with no width yet.
        assertEquals(0f, DayPlan.barFraction(5f, 0f, 10f), 0.0001f)
    }

    @Test
    fun aTapOnTheBarPicksTheNearestEventStillListed() {
        val from = at(7)
        val to = at(23)
        val now = at(15)
        val near = 0.04f
        val morning = event(at(9), at(10), "morning")
        val current = event(at(14, 30), at(15, 30), "current")
        val dinner = event(at(19), at(20), "dinner")
        val late = event(at(22), at(22, 30), "late")
        val tomorrow = event(at(33), at(34), "tomorrow")
        val holiday = PlanEvent(day, day + DayPlan.DAY_MS, "holiday", allDay = true)
        val events = listOf(late, holiday, morning, tomorrow, dinner, current)
        fun x(hour: Int, minute: Int = 0) = DayPlan.fraction(at(hour, minute), from, to)
        fun pick(x: Float, list: List<PlanEvent> = events, at: Long = now) =
            DayPlan.pick(list, day, from, to, at, x, near)

        // On a mark, and beside it.
        assertEquals(dinner, pick(x(19, 30)))
        assertEquals(dinner, pick(x(18)))
        assertEquals(late, pick(x(22, 10)))
        assertEquals(late, pick(1f))
        // Between two, the nearer: 20:00 to 22:00 is split at 21:00, and the earlier takes the tie.
        assertEquals(dinner, pick(x(20, 50)))
        assertEquals(late, pick(x(21, 10)))
        assertEquals(dinner, pick(x(21)))
        // An event that is over is not in the list: a tap on its mark goes to the nearest that is.
        assertEquals(current, pick(x(9, 30)))
        assertEquals(current, pick(0f))
        // All-day events have no mark, and tomorrow's are not on the bar.
        assertEquals(late, pick(x(23)))
    }

    @Test
    fun aTapOnTheLineForNowGoesToTheEventUnderWayOrElseTheNext() {
        val from = at(7)
        val to = at(23)
        val near = 0.04f
        val current = event(at(14, 30), at(15, 30), "current")
        val soon = event(at(15, 10), at(15, 40), "soon")
        val dinner = event(at(19), at(20), "dinner")
        val tomorrow = event(at(33), at(34), "tomorrow")
        val holiday = PlanEvent(day, day + DayPlan.DAY_MS, "holiday", allDay = true)
        fun x(hour: Int, minute: Int = 0) = DayPlan.fraction(at(hour, minute), from, to)

        // Under way: that one, also when another mark is as near, or nearer, to the finger.
        val busy = listOf(dinner, soon, holiday, current, tomorrow)
        assertEquals(current, DayPlan.pick(busy, day, from, to, at(15), x(15), near))
        assertEquals(current, DayPlan.pick(busy, day, from, to, at(15), x(15, 20), near))
        assertEquals(current, DayPlan.pick(busy, day, from, to, at(15), x(15) - near + 0.001f, near))
        // Just off the line the nearest in time counts again.
        assertEquals(soon, DayPlan.pick(busy, day, from, to, at(15), x(15, 45), near))
        // Nothing under way: the next one coming.
        assertEquals(dinner, DayPlan.pick(busy, day, from, to, at(17), x(17), near))
        assertEquals(dinner, DayPlan.pick(busy, day, from, to, at(17), x(17, 30), near))
        // Nothing more today: tomorrow's first, from the line and from anywhere else on the bar.
        assertEquals(tomorrow, DayPlan.pick(busy, day, from, to, at(21), x(21), near))
        assertEquals(tomorrow, DayPlan.pick(busy, day, from, to, at(21), x(9), near))
        // Before the bar begins, and after it ends, the line sits at its end and still counts.
        assertEquals(current, DayPlan.pick(busy, day, from, to, at(5), 0f, near))
        // No events, or only all-day ones: nothing to go to.
        assertNull(DayPlan.pick(emptyList(), day, from, to, at(15), x(15), near))
        assertNull(DayPlan.pick(listOf(holiday), day, from, to, at(15), x(10), near))
        assertNull(DayPlan.pick(listOf(event(at(9), at(10))), day, from, to, at(15), x(9, 30), near))
    }

    @Test
    fun aPauseEndsAfterTheChosenTime() {
        val now = at(21)
        assertEquals(at(22), PauseRules.until(PauseRules.ONE_HOUR, now, utc))
        assertEquals(at(24), PauseRules.until(PauseRules.THREE_HOURS, now, utc))
        // Tomorrow is six in the morning of the next day, by the phone's own clock.
        assertEquals(at(30), PauseRules.until(PauseRules.TOMORROW, now, utc))
        assertEquals(at(30), PauseRules.until(PauseRules.TOMORROW, at(2), utc))
        assertEquals(at(30) - 8 * h, PauseRules.until(PauseRules.TOMORROW, at(10), singapore))
        assertEquals(PauseRules.NO_END, PauseRules.until(PauseRules.UNTIL_RESUMED, now, utc))
        assertEquals(4, PauseRules.CHOICES.size)
    }

    @Test
    fun aPauseIsOnUntilItsEndAndOnlyResumeEndsOneWithoutAnEnd() {
        assertFalse(PauseRules.paused(0L, at(9)))
        assertTrue(PauseRules.paused(at(10), at(9)))
        assertFalse(PauseRules.paused(at(10), at(10)))
        assertTrue(PauseRules.paused(PauseRules.NO_END, at(9) + 400 * DayPlan.DAY_MS))
        assertFalse(PauseRules.ranOut(0L, at(9)))
        assertFalse(PauseRules.ranOut(at(10), at(9)))
        assertTrue(PauseRules.ranOut(at(10), at(10)))
        assertFalse(PauseRules.ranOut(PauseRules.NO_END, at(9)))
    }

    @Test
    fun thePauseIsSaidInPlainWords() {
        val clock: (Long) -> String = { "T${(it - day) / h}" }
        assertEquals("Paused until T22", PauseRules.text(at(22), at(21), utc, clock))
        assertEquals("Paused until tomorrow T30", PauseRules.text(at(30), at(21), utc, clock))
        assertEquals("Paused", PauseRules.text(PauseRules.NO_END, at(21), utc, clock))
    }

    @Test
    fun aPausedCuesStaysShutAndSaysUntilWhen() {
        val ready = OpenInputs()
        assertNull(OpenRules.blocked(ready))
        val paused = OpenRules.blocked(ready.copy(paused = true, pausedText = "Paused until 9:00 pm"))
        assertEquals("paused until 9:00 pm", paused?.reason)
        assertEquals("paused until 9:00 pm: tap Resume in Cues to open it sooner", paused?.note)
        assertEquals(0L, paused?.retryMs)
        assertEquals("paused", OpenRules.blocked(ready.copy(paused = true))?.reason)
        // Switched off altogether comes first; the pause comes before every other reason.
        assertEquals(
            "opening by itself is switched off",
            OpenRules.blocked(ready.copy(paused = true, autoLaunch = false))?.reason
        )
        assertEquals("paused", OpenRules.blocked(ready.copy(paused = true, suppressed = true, covered = true))?.reason)
    }

    @Test
    fun theTimerButtonShowsMinutesRoundedUpAndTheRound() {
        val cfg = PomodoroConfig(focusMin = 25, shortMin = 5, longMin = 15, rounds = 4)
        val fresh = PomodoroEngine.initial(cfg)
        assertTrue(PomodoroEngine.idle(fresh, cfg))
        val running = PomodoroEngine.toggle(fresh, cfg, 1000)
        assertFalse(PomodoroEngine.idle(running, cfg))
        assertEquals(25, PomodoroEngine.minutesLeft(running, 1000))
        assertEquals(25, PomodoroEngine.minutesLeft(running, 1000 + 59_000))
        assertEquals(24, PomodoroEngine.minutesLeft(running, 1000 + 60_000))
        assertEquals(1, PomodoroEngine.minutesLeft(running, 1000 + 25 * 60_000L - 1))
        assertEquals(1, PomodoroEngine.round(running, cfg))
        // Paused part of the way is not idle; reset to the start is.
        val paused = PomodoroEngine.toggle(running, cfg, 1000 + 7 * 60_000L)
        assertFalse(PomodoroEngine.idle(paused, cfg))
        assertEquals(18, PomodoroEngine.minutesLeft(paused, 99_999_999))
        // The break after the first round of work belongs to round 1, the work after it to round 2.
        val rest = PomodoroEngine.finish(running, cfg, 2_000_000)
        assertEquals(PomodoroEngine.SHORT, rest.mode)
        assertEquals(1, PomodoroEngine.round(rest, cfg))
        assertEquals(5, PomodoroEngine.minutesLeft(rest, 2_000_000))
        val work = PomodoroEngine.finish(rest, cfg, 3_000_000)
        assertEquals(2, PomodoroEngine.round(work, cfg))
        assertFalse(PomodoroEngine.idle(work, cfg))
        assertEquals(4, PomodoroEngine.round(work.copy(mode = PomodoroEngine.LONG, completed = 4), cfg))
    }
}
