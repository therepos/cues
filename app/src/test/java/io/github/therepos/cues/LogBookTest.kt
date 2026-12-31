package io.github.therepos.cues

import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LogBookTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val hour = 3_600_000L
    private val day = 24 * hour

    /** Noon on a Thursday: 31 December 2026. */
    private val noon = 1_798_718_400_000L

    private fun notOpened(at: Long, text: String = "the top of the screen was covered") =
        LogEntry(at, LogBook.NOT_OPENED, text)

    @Test
    fun theNewestEntryComesFirst() {
        var log = emptyList<LogEntry>()
        log = LogBook.add(log, LogEntry(1000, LogBook.OPENED, "sideways, charging"))
        log = LogBook.add(log, LogEntry(2000, LogBook.CLOSED, "you left it"))
        assertEquals(listOf(2000L, 1000L), log.map { it.at })
    }

    @Test
    fun onlyTheLastSixtyAreKept() {
        var log = emptyList<LogEntry>()
        for (i in 1..75) log = LogBook.add(log, LogEntry(i * 1000L, LogBook.CLOSED, "you left it"))
        assertEquals(LogBook.MAX, log.size)
        assertEquals(60, log.size)
        assertEquals(75_000L, log.first().at)
        assertEquals(16_000L, log.last().at)
    }

    @Test
    fun theSameReasonForNotOpeningIsNotWrittenAgainWithinAMinute() {
        var log = LogBook.add(emptyList(), notOpened(0))
        // Something else happened in between: still not within a minute.
        log = LogBook.add(log, LogEntry(10_000, LogBook.CLOSED, "you left it"))
        assertSame(log, LogBook.add(log, notOpened(59_999)))
        assertEquals(3, LogBook.add(log, notOpened(60_000)).size)
        // Another reason is written at once.
        assertEquals(3, LogBook.add(log, notOpened(20_000, "a call was ringing or in progress")).size)
    }

    @Test
    fun aReasonThatLastsIsToldOnceInTenMinutes() {
        val log = LogBook.add(emptyList(), notOpened(0))
        assertSame(log, LogBook.add(log, notOpened(5 * 60_000L)))
        assertEquals(2, LogBook.add(log, notOpened(10 * 60_000L)).size)
    }

    @Test
    fun openingAndClosingAreAlwaysWritten() {
        var log = LogBook.add(emptyList(), LogEntry(0, LogBook.CLOSED, "you left it"))
        log = LogBook.add(log, LogEntry(10, LogBook.CLOSED, "you left it"))
        log = LogBook.add(log, LogEntry(20, LogBook.OPENED, "sideways, charging"))
        log = LogBook.add(log, LogEntry(30, LogBook.OPENED, "sideways, charging"))
        log = LogBook.add(log, LogEntry(40, LogBook.BUTTON, "Sound mode: the phone did not allow that"))
        log = LogBook.add(log, LogEntry(50, LogBook.BUTTON, "Sound mode: the phone did not allow that"))
        assertEquals(6, log.size)
    }

    @Test
    fun sentencesSayWhatHappenedInPlainWords() {
        assertEquals(
            "Opened: sideways, charging",
            LogBook.sentence(LogEntry(0, LogBook.OPENED, LogBook.opened(OrientationClassifier.LANDSCAPE, true)))
        )
        assertEquals(
            "Opened: standing upright, not charging",
            LogBook.sentence(LogEntry(0, LogBook.OPENED, LogBook.opened(OrientationClassifier.UPRIGHT, false)))
        )
        assertEquals("lying flat, charging", LogBook.opened(OrientationClassifier.FLAT, true))
        assertEquals("Closed: picked up", LogBook.sentence(LogEntry(0, LogBook.CLOSED, "picked up")))
        assertEquals(
            "Did not open: the top of the screen was covered",
            LogBook.sentence(notOpened(0))
        )
        assertEquals(
            "Sound mode: the phone did not allow that",
            LogBook.sentence(LogEntry(0, LogBook.BUTTON, "Sound mode: the phone did not allow that"))
        )
    }

    @Test
    fun everyReasonForNotOpeningThatIsKeptReadsAsASentence() {
        val ready = OpenInputs()
        val notes = listOf(
            ready.copy(suppressed = true), ready.copy(failedLaunches = 3), ready.copy(mayShow = false),
            ready.copy(inCall = true), ready.copy(covered = true), ready.copy(overlayAllowed = false),
            ready.copy(charging = false, stillMs = 5000, batteryPercent = 10)
        ).map { OpenRules.noteFor(OpenRules.blocked(it), locked = true, screenOn = false) }
        for (note in notes) {
            assertTrue("a reason without a note: $notes", !note.isNullOrEmpty())
            assertTrue(LogBook.sentence(notOpened(0, note!!)).startsWith("Did not open: "))
        }
        assertEquals(notes.size, notes.toSet().size)
    }

    @Test
    fun theLogSurvivesBeingStored() {
        val log = listOf(
            LogEntry(noon, LogBook.CLOSED, "you left it"),
            LogEntry(noon - hour, LogBook.NOT_OPENED, "it did not appear after 3 tries: lock the phone again"),
            LogEntry(noon - day, LogBook.OPENED, "sideways, charging")
        )
        assertEquals(log, LogBook.decode(LogBook.encode(log)))
        assertEquals(emptyList<LogEntry>(), LogBook.decode(null))
        assertEquals(emptyList<LogEntry>(), LogBook.decode(""))
        // A damaged line is skipped, the rest is kept.
        assertEquals(listOf(log[0]), LogBook.decode("nonsense\n" + LogBook.encode(listOf(log[0])) + "\n12|x|y"))
        // Text that would break the lines apart is made safe.
        val odd = LogBook.decode(LogBook.encode(listOf(LogEntry(5, LogBook.CLOSED, "a|b\nc"))))
        assertEquals(listOf(LogEntry(5, LogBook.CLOSED, "a/b c")), odd)
    }

    @Test
    fun entriesAreGroupedUnderTodayYesterdayOrTheDate() {
        assertEquals("TODAY", LogBook.dayLabel(noon, noon - 11 * hour, utc, Locale.UK))
        assertEquals("YESTERDAY", LogBook.dayLabel(noon, noon - 13 * hour, utc, Locale.UK))
        assertEquals("TUE 29 DEC", LogBook.dayLabel(noon, noon - 2 * day, utc, Locale.UK))
        // The day turns at the phone's own midnight: 13 hours ago is still today in Singapore.
        val singapore = TimeZone.getTimeZone("Asia/Singapore")
        assertEquals("TODAY", LogBook.dayLabel(noon, noon - 13 * hour, singapore, Locale.UK))

        val log = listOf(
            LogEntry(noon, LogBook.CLOSED, "you left it"),
            LogEntry(noon - hour, LogBook.OPENED, "sideways, charging"),
            LogEntry(noon - 13 * hour, LogBook.NOT_OPENED, "the top of the screen was covered"),
            LogEntry(noon - 3 * day, LogBook.CLOSED, "picked up")
        )
        val groups = LogBook.groups(log, noon, utc, Locale.UK)
        assertEquals(listOf("TODAY", "YESTERDAY", "MON 28 DEC"), groups.map { it.first })
        assertEquals(listOf(2, 1, 1), groups.map { it.second.size })
        assertEquals(log, groups.flatMap { it.second })
    }

    @Test
    fun copyGivesTheWholeLogAsText() {
        val log = listOf(
            LogEntry(noon, LogBook.CLOSED, "you left it"),
            LogEntry(noon - hour, LogBook.OPENED, "sideways, charging"),
            LogEntry(noon - 13 * hour, LogBook.NOT_OPENED, "the top of the screen was covered")
        )
        val text = LogBook.asText(log, noon, utc, Locale.UK) { "t${(noon - it) / hour}" }
        assertEquals(
            "Cues log\n\nTODAY\nt0  Closed: you left it\nt1  Opened: sideways, charging\n\n" +
                "YESTERDAY\nt13  Did not open: the top of the screen was covered",
            text
        )
        assertEquals("Cues log\nNothing yet", LogBook.asText(emptyList(), noon, utc, Locale.UK) { "" })
    }
}
