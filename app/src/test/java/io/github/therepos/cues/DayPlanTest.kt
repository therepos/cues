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
    fun todaysAllDayEventsAreListedAfterWhatIsUnderWay() {
        val now = at(14, 36)
        val events = listOf(
            event(at(15), at(16), "later"),
            PlanEvent(day, day + DayPlan.DAY_MS, "holiday", allDay = true),
            PlanEvent(day + DayPlan.DAY_MS, day + 2 * DayPlan.DAY_MS, "tomorrow all day", allDay = true),
            event(at(14), at(15), "now")
        )
        val rows = DayPlan.rows(events, now, day, utc, 10)
        assertEquals(listOf("now", "holiday", "later"), rows.map { it.event.title })
        assertEquals(DayPlan.ALL_DAY, rows[1].kind)
        // In Singapore it is already 22:36 on the 31st: the all-day event of the 31st still counts,
        // although its bounds are kept in UTC.
        val there = DayPlan.dayStart(now, singapore)
        assertTrue(DayPlan.allDayToday(events[1], there, singapore))
        assertFalse(DayPlan.allDayToday(events[2], there, singapore))
        assertFalse(DayPlan.allDayToday(events[0], there, singapore))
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
            event(at(10), at(10), "no length")
        )
        val today = DayPlan.today(events, day)
        assertEquals(listOf("from last night", "into tomorrow"), today.map { it.title })
        assertEquals(day, today[0].begin)
        assertEquals(at(24), today[1].end)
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
