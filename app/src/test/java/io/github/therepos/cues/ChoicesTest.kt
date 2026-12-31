package io.github.therepos.cues

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChoicesTest {
    private fun item(key: String, priority: Boolean, kind: Int, minutesAgo: Long) =
        DockItem(key, "pkg.$key", "App", key, "text", 1_000_000L - minutesAgo * 60_000L, priority, kind, null, true)

    @Test
    fun buttonsDefaultToMusicSoundAndTimer() {
        assertEquals(listOf("music", "sound", "timer"), ButtonChoice.parse(null))
        // A choice the user saved is kept as it is, whatever the default becomes.
        assertEquals(listOf("music", "sound", "dnd"), ButtonChoice.parse("music,sound,dnd"))
        // Do not disturb is still there to choose.
        assertTrue(ButtonChoice.DND in ButtonChoice.ALL)
        // Pause is the last of the six choices; three at most are shown.
        assertEquals(listOf("music", "sound", "dnd", "torch", "timer", "pause"), ButtonChoice.ALL)
        assertEquals(listOf("sound", "timer", "pause"), ButtonChoice.parse("pause,timer,sound"))
        assertEquals("Pause", ButtonChoice.label(ButtonChoice.PAUSE))
    }

    @Test
    fun noButtonsIsAChoiceToo() {
        assertEquals(emptyList<String>(), ButtonChoice.parse(""))
        assertEquals("", ButtonChoice.format(emptyList()))
        assertEquals("None", ButtonChoice.summary(emptyList()))
    }

    @Test
    fun buttonsKeepTheListOrderWhateverOrderTheyWereStoredIn() {
        assertEquals(listOf("music", "torch", "timer"), ButtonChoice.parse("timer,music,torch"))
        assertEquals("sound,torch", ButtonChoice.format(listOf("torch", "sound")))
        assertEquals(listOf("sound", "torch"), ButtonChoice.parse(ButtonChoice.format(listOf("torch", "sound"))))
    }

    @Test
    fun unknownAndRepeatedButtonsAreDropped() {
        assertEquals(listOf("music", "dnd"), ButtonChoice.parse("dnd,alarm,music,dnd, "))
    }

    @Test
    fun atMostThreeButtonsAreKept() {
        assertEquals(listOf("music", "sound", "dnd"), ButtonChoice.parse("music,sound,dnd,torch,timer"))
        assertEquals("music,sound,dnd", ButtonChoice.format(ButtonChoice.ALL))
    }

    @Test
    fun tickingAFourthButtonIsRefused() {
        val three = listOf("music", "sound", "dnd")
        assertNull(ButtonChoice.toggle(three, "torch"))
        assertNull(ButtonChoice.toggle(three, "timer"))
    }

    @Test
    fun tickingAndUntickingButtons() {
        assertEquals(listOf("music", "dnd"), ButtonChoice.toggle(listOf("music", "sound", "dnd"), "sound"))
        assertEquals(listOf("music", "dnd", "torch"), ButtonChoice.toggle(listOf("music", "dnd"), "torch"))
        // A new tick lands in its place in the list, not at the end.
        assertEquals(listOf("music", "sound", "timer"), ButtonChoice.toggle(listOf("music", "timer"), "sound"))
        assertEquals(listOf("timer"), ButtonChoice.toggle(emptyList(), "timer"))
        assertEquals(emptyList<String>(), ButtonChoice.toggle(listOf("timer"), "timer"))
    }

    @Test
    fun buttonSummaryNamesTheChosenOnes() {
        assertEquals("Music, Sound mode, Timer", ButtonChoice.summary(ButtonChoice.DEFAULT))
        assertEquals("Torch, Timer", ButtonChoice.summary(listOf("torch", "timer")))
    }

    @Test
    fun everyButtonHasANameAndAHint() {
        for (id in ButtonChoice.ALL) {
            assertTrue(ButtonChoice.label(id).isNotEmpty() && ButtonChoice.label(id) != id)
            assertTrue(ButtonChoice.hint(id).isNotEmpty())
        }
    }

    @Test
    fun coveredAppsCountUnlessUnticked() {
        assertTrue(AttentionApps.counts(covered = true, added = false, removed = false))
        assertFalse(AttentionApps.counts(covered = true, added = false, removed = true))
    }

    @Test
    fun otherAppsCountOnlyWhenTicked() {
        assertFalse(AttentionApps.counts(covered = false, added = false, removed = false))
        assertTrue(AttentionApps.counts(covered = false, added = true, removed = false))
        // An old opt-out does not undo a tick.
        assertTrue(AttentionApps.counts(covered = false, added = true, removed = true))
    }

    @Test
    fun appsSummarySaysWhatWasAddedAndRemoved() {
        assertEquals("Automatic: messages, email and missed calls", AttentionApps.summary(0, 0))
        assertEquals("Automatic: messages, email and missed calls, 2 added, 1 removed", AttentionApps.summary(2, 1))
        assertEquals("Automatic: messages, email and missed calls, 1 removed", AttentionApps.summary(0, 1))
    }

    @Test
    fun otherAppsFollowTheAttentionItemsInNowAndMail() {
        val items = listOf(
            item("news", false, DockItem.KIND_OTHER, 1),
            item("chat", true, DockItem.KIND_CHAT, 2),
            item("promo", false, DockItem.KIND_MAIL, 3),
            item("mail1", true, DockItem.KIND_MAIL, 4),
            item("ticked", true, DockItem.KIND_OTHER, 5),
            item("mail2", true, DockItem.KIND_MAIL, 6),
            item("parcel", false, DockItem.KIND_OTHER, 7),
            item("quietchat", false, DockItem.KIND_CHAT, 8)
        )
        val split = Sections.split(items)
        // Attention first, then the other apps; newest first inside each group.
        assertEquals(listOf("chat", "ticked", "news", "parcel", "quietchat"), split.now.map { it.key })
        assertEquals(listOf("mail1", "mail2", "promo"), split.mail.map { it.key })
        // The badges count only what needs attention.
        assertEquals(2, split.nowBadge)
        assertEquals(2, split.mailBadge)
    }

    @Test
    fun sectionsWithOnlyOtherAppsHaveNoBadgeCount() {
        val split = Sections.split(listOf(item("news", false, DockItem.KIND_OTHER, 1)))
        assertEquals(listOf("news"), split.now.map { it.key })
        assertEquals(0, split.nowBadge)
        assertTrue(split.mail.isEmpty())
        assertEquals(0, split.mailBadge)
    }

    @Test
    fun fullSectionsShareTheRoomEqually() {
        assertEquals(listOf(100, 100, 100), Sections.share(300, 36, listOf(10, 10, 10)))
        // Never more than the room.
        assertTrue(Sections.share(301, 36, listOf(10, 10, 10)).sum() <= 301)
    }

    @Test
    fun sectionsThatFitTakeOnlyWhatTheyNeed() {
        assertEquals(listOf(72, 36, 108), Sections.share(600, 36, listOf(2, 1, 3)))
    }

    @Test
    fun aShortSectionGivesItsSpareRoomToTheOthers() {
        assertEquals(listOf(36, 132, 132), Sections.share(300, 36, listOf(1, 10, 10)))
        assertEquals(listOf(156, 72, 72), Sections.share(300, 36, listOf(10, 2, 2)))
    }

    @Test
    fun anEmptySectionIsHiddenAndTheOthersShareItsRoom() {
        assertEquals(listOf(0, 150, 150), Sections.share(300, 36, listOf(0, 10, 10)))
        assertEquals(listOf(300, 0, 0), Sections.share(300, 36, listOf(10, 0, 0)))
        assertEquals(listOf(0, 0, 0), Sections.share(300, 36, listOf(0, 0, 0)))
    }

    @Test
    fun everyShownSectionKeepsOneRowEvenWithoutRoom() {
        assertEquals(listOf(36, 36, 36), Sections.share(80, 36, listOf(10, 10, 10)))
        assertEquals(listOf(36, 0, 36), Sections.share(0, 36, listOf(4, 0, 1)))
    }

    @Test
    fun sidewaysTheOpenedLineTakesTheRoomAndTheOthersKeepOneRow() {
        // The section needs 5 rows and 80 more for the opened line: more than is left.
        assertEquals(listOf(228, 36, 36), Sections.share(300, 36, listOf(5, 10, 10), open = 0, openExtra = 80, sideways = true))
        assertEquals(listOf(36, 36, 228), Sections.share(300, 36, listOf(10, 10, 5), open = 2, openExtra = 80, sideways = true))
        // A short section with the opened line takes what it needs; the others share the rest.
        assertEquals(listOf(116, 92, 92), Sections.share(300, 36, listOf(1, 10, 10), open = 0, openExtra = 80, sideways = true))
        // An opened line taller than the room: the others still keep their row.
        assertEquals(listOf(36, 228, 36), Sections.share(300, 36, listOf(10, 1, 10), open = 1, openExtra = 400, sideways = true))
    }

    @Test
    fun uprightTheOpenedLineGrowsItsSectionOnlyAsFarAsNeeded() {
        // Enough room already: nothing changes.
        assertEquals(listOf(200, 200, 200), Sections.share(600, 36, listOf(10, 10, 10), open = 1, openExtra = 100))
        // Tight: the section grows to the opened line and the row after it, the others share what is left.
        assertEquals(listOf(64, 172, 64), Sections.share(300, 36, listOf(10, 10, 10), open = 1, openExtra = 100))
        // A section with nothing but the opened line needs no row after it.
        assertEquals(listOf(82, 136, 82), Sections.share(300, 36, listOf(10, 1, 10), open = 1, openExtra = 100))
        // Very tight: the others are never below one row.
        assertEquals(listOf(36, 78, 36), Sections.share(150, 36, listOf(10, 10, 10), open = 1, openExtra = 100))
    }

    @Test
    fun anOpenedLineInAHiddenSectionChangesNothing() {
        assertEquals(listOf(0, 150, 150), Sections.share(300, 36, listOf(0, 10, 10), open = 0, openExtra = 100, sideways = true))
        assertEquals(listOf(100, 100, 100), Sections.share(300, 36, listOf(10, 10, 10), open = 7, openExtra = 100))
    }

    @Test
    fun aSectionDoesNotEndOnASliverOfARow() {
        // A quarter of the next row shows only the edge of its icon: end on the row before.
        assertEquals(36, Sections.tidy(45, 36, 5))
        assertEquals(72, Sections.tidy(80, 36, 5))
        assertEquals(72, Sections.tidy(87, 36, 5))
        // From half a row the text can be read: keep it.
        assertEquals(90, Sections.tidy(90, 36, 5))
        assertEquals(100, Sections.tidy(100, 36, 10))
        // Whole rows, a section that shows everything and a hidden one stay as they are.
        assertEquals(72, Sections.tidy(72, 36, 5))
        assertEquals(80, Sections.tidy(80, 36, 2))
        assertEquals(0, Sections.tidy(0, 36, 0))
        // Never less than one row, and never less than the opened line.
        assertEquals(30, Sections.tidy(30, 36, 5))
        assertEquals(152, Sections.tidy(160, 36, 10, openExtra = 80))
        assertEquals(100, Sections.tidy(100, 36, 10, openExtra = 80))
    }

    @Test
    fun theHeadingCountsTheRowsOutOfSight() {
        assertEquals(0, Sections.hidden(3, 36, 108))
        assertEquals(8, Sections.hidden(10, 36, 72))
        // A row that mostly shows counts as seen, a sliver does not.
        assertEquals(7, Sections.hidden(10, 36, 100))
        assertEquals(8, Sections.hidden(10, 36, 90))
        // At least one row is always seen.
        assertEquals(9, Sections.hidden(10, 36, 10))
        assertEquals(0, Sections.hidden(0, 36, 0))
        // The opened line counts as one row, however tall.
        assertEquals(8, Sections.hidden(10, 36, 152, openExtra = 80))
        assertEquals(9, Sections.hidden(10, 36, 60, openExtra = 80))
        assertEquals("8 more", Sections.moreLabel(8))
        assertEquals("", Sections.moreLabel(0))
    }

    private fun heights(room: Int, row: Int, counts: List<Int>, sideways: Boolean = false): List<Int> {
        val shares = Sections.share(room, row, counts, sideways = sideways)
        val tidied = shares.indices.map { Sections.tidy(shares[it], row, counts[it]) }
        return Sections.fill(room, row, counts, tidied)
    }

    @Test
    fun spareRoomAfterTidyingGoesToUpNextThenNowThenMail() {
        // The sections are given in screen order: UP NEXT, NOW, MAIL.
        // 264 for three long sections: 88 each, tidied to 72 each (two rows), which leaves 48:
        // one more row, for UP NEXT.
        assertEquals(listOf(72, 72, 72), listOf(88, 88, 88).map { Sections.tidy(it, 36, 10) })
        assertEquals(listOf(108, 72, 72), heights(264, 36, listOf(10, 10, 10)))
        // Room for two more rows: both go to UP NEXT.
        assertEquals(listOf(144, 72, 72), Sections.fill(300, 36, listOf(10, 10, 10), listOf(72, 72, 72)))
        // UP NEXT needs only one more row: the next goes to NOW.
        assertEquals(listOf(108, 108, 72), Sections.fill(300, 36, listOf(3, 10, 10), listOf(72, 72, 72)))
        // UP NEXT and NOW show everything already: the rows go to MAIL.
        assertEquals(listOf(72, 72, 144), Sections.fill(300, 36, listOf(2, 2, 10), listOf(72, 72, 72)))
    }

    @Test
    fun spareRoomIsOnlyHandedOutInWholeRowsAndNeverMoreThanThereIs() {
        // Less than a row left over: nothing changes.
        assertEquals(listOf(72, 72, 72), Sections.fill(250, 36, listOf(10, 10, 10), listOf(72, 72, 72)))
        // Every row in sight already: the room stays empty.
        assertEquals(listOf(72, 36, 36), Sections.fill(400, 36, listOf(2, 1, 1), listOf(72, 36, 36)))
        // A hidden section gets nothing.
        assertEquals(listOf(0, 216, 72), Sections.fill(300, 36, listOf(0, 10, 10), listOf(0, 72, 72)))
        for (room in 80..700 step 7) {
            for (counts in listOf(listOf(10, 6, 8), listOf(1, 12, 3), listOf(4, 0, 9), listOf(2, 2, 2))) {
                val out = heights(room, 36, counts, sideways = room % 2 == 0)
                val least = counts.count { it > 0 } * 36
                // Never more than the room, unless one row each is already more than that.
                assertTrue("room $room counts $counts gave $out", out.sum() <= maxOf(room, least))
                for (i in counts.indices) {
                    // Every shown section keeps a row and none gets more than it has.
                    assertTrue(out[i] <= counts[i] * 36)
                    assertTrue(if (counts[i] > 0) out[i] >= 36 else out[i] == 0)
                }
                // No room for a whole row is left unused while a section has rows out of sight.
                val wanting = counts.indices.any { out[it] < counts[it] * 36 }
                if (wanting && room > least) assertTrue("room $room counts $counts gave $out", room - out.sum() < 36)
            }
        }
    }

    @Test
    fun theOpenedLineKeepsItsRoomWhenSpareRowsAreHandedOut() {
        // The first section has the opened line (80 taller than a row) and all it needs: the spare
        // row goes to the next one.
        assertEquals(
            listOf(116, 108, 72),
            Sections.fill(300, 36, listOf(1, 10, 10), listOf(116, 72, 72), open = 0, openExtra = 80)
        )
    }

    @Test
    fun aMusicPlayersNotificationIsLeftOut() {
        assertTrue(MediaNotice.isPlayback("transport", false, null))
        assertTrue(MediaNotice.isPlayback(null, true, null))
        assertTrue(MediaNotice.isPlayback(null, false, "android.app.Notification\$MediaStyle"))
        assertTrue(MediaNotice.isPlayback(null, false, "android.app.Notification\$DecoratedMediaCustomViewStyle"))
        // Messages, mail and plain notifications stay.
        assertFalse(MediaNotice.isPlayback("msg", false, "android.app.Notification\$MessagingStyle"))
        assertFalse(MediaNotice.isPlayback("email", false, "android.app.Notification\$BigTextStyle"))
        assertFalse(MediaNotice.isPlayback(null, false, null))
    }

    private fun onLockScreen(
        visibility: Int = LockScreen.VISIBILITY_PRIVATE,
        override: Int = LockScreen.NO_OVERRIDE,
        showNotifications: Boolean? = true,
        showContent: Boolean? = true,
        locked: Boolean = true,
        follow: Boolean = true
    ) = LockScreen.decide(locked, follow, visibility, override, showNotifications, showContent)

    @Test
    fun anUnlockedPhoneShowsEverything() {
        assertEquals(LockScreen.FULL, onLockScreen(locked = false, showContent = false))
        assertEquals(LockScreen.FULL, onLockScreen(locked = false, showNotifications = false))
        assertEquals(LockScreen.FULL, onLockScreen(locked = false, visibility = LockScreen.VISIBILITY_SECRET))
        assertEquals(LockScreen.FULL, onLockScreen(locked = false, override = LockScreen.VISIBILITY_PRIVATE))
    }

    @Test
    fun withTheOptionOffALockedPhoneShowsEverythingToo() {
        assertEquals(LockScreen.FULL, onLockScreen(follow = false, showContent = false))
        assertEquals(LockScreen.FULL, onLockScreen(follow = false, showNotifications = false))
        assertEquals(LockScreen.FULL, onLockScreen(follow = false, visibility = LockScreen.VISIBILITY_SECRET))
    }

    @Test
    fun aLockedPhoneShowsWhatItsLockScreenShows() {
        // The phone shows notifications and their content: as usual.
        assertEquals(LockScreen.FULL, onLockScreen())
        assertEquals(LockScreen.FULL, onLockScreen(visibility = LockScreen.VISIBILITY_PUBLIC))
        // The phone hides content: a private notification keeps its line, without sender or text.
        assertEquals(LockScreen.HIDDEN, onLockScreen(showContent = false))
        // One that calls itself public is shown in full on the lock screen as well.
        assertEquals(LockScreen.FULL, onLockScreen(visibility = LockScreen.VISIBILITY_PUBLIC, showContent = false))
        // The user hid the content for this app or channel.
        assertEquals(LockScreen.HIDDEN, onLockScreen(override = LockScreen.VISIBILITY_PRIVATE))
        assertEquals(
            LockScreen.HIDDEN,
            onLockScreen(visibility = LockScreen.VISIBILITY_PUBLIC, override = LockScreen.VISIBILITY_PRIVATE)
        )
    }

    @Test
    fun whatTheLockScreenDoesNotShowAtAllIsLeftOut() {
        assertEquals(LockScreen.LEFT_OUT, onLockScreen(showNotifications = false))
        assertEquals(
            LockScreen.LEFT_OUT,
            onLockScreen(visibility = LockScreen.VISIBILITY_PUBLIC, showNotifications = false)
        )
        assertEquals(LockScreen.LEFT_OUT, onLockScreen(visibility = LockScreen.VISIBILITY_SECRET))
        assertEquals(LockScreen.LEFT_OUT, onLockScreen(override = LockScreen.VISIBILITY_SECRET))
        // Left out wins over hidden.
        assertEquals(LockScreen.LEFT_OUT, onLockScreen(override = LockScreen.VISIBILITY_SECRET, showContent = false))
    }

    @Test
    fun settingsThatCannotBeReadLeaveItToTheNotificationAndTheUsersChoice() {
        assertEquals(LockScreen.FULL, onLockScreen(showNotifications = null, showContent = null))
        assertEquals(
            LockScreen.HIDDEN,
            onLockScreen(override = LockScreen.VISIBILITY_PRIVATE, showNotifications = null, showContent = null)
        )
        assertEquals(
            LockScreen.LEFT_OUT,
            onLockScreen(visibility = LockScreen.VISIBILITY_SECRET, showNotifications = null, showContent = null)
        )
    }

    private fun liveItem(key: String, kind: Int = DockItem.KIND_OTHER) =
        DockItem(key, "pkg.$key", "Voice Memo", "Voice Memo", "", 900_000L, false, kind, null, false, live = true)

    @Test
    fun aLiveLineIsPinnedAtTheTopOfNowAndNotCounted() {
        val items = listOf(
            item("chat", true, DockItem.KIND_CHAT, 2),
            item("mail1", true, DockItem.KIND_MAIL, 3),
            liveItem("live"),
            item("news", false, DockItem.KIND_OTHER, 1),
            liveItem("mailapp", DockItem.KIND_MAIL)
        )
        val split = Sections.split(items)
        // Above the attention lines, one line for each, whatever kind of app it is.
        assertEquals(listOf("live", "mailapp", "chat", "news"), split.now.map { it.key })
        assertEquals(listOf("mail1"), split.mail.map { it.key })
        // The amber badges count what needs attention: the live lines are not among it.
        assertEquals(1, split.nowBadge)
        assertEquals(1, split.mailBadge)
        // Alone, it still makes a NOW section, with no badge.
        val alone = Sections.split(listOf(liveItem("live")))
        assertEquals(listOf("live"), alone.now.map { it.key })
        assertEquals(0, alone.nowBadge)
    }

    @Test
    fun onlyAnOngoingNotificationOfAChosenAppMakesALiveLine() {
        assertTrue(LiveLine.shows(ongoing = true, groupSummary = false, ownApp = false, chosen = true))
        // Not chosen: left out, as every ongoing notification was before.
        assertFalse(LiveLine.shows(ongoing = true, groupSummary = false, ownApp = false, chosen = false))
        // A chosen app's ordinary notification is not an activity in progress.
        assertFalse(LiveLine.shows(ongoing = false, groupSummary = false, ownApp = false, chosen = true))
        assertFalse(LiveLine.shows(ongoing = true, groupSummary = true, ownApp = false, chosen = true))
        assertFalse(LiveLine.shows(ongoing = true, groupSummary = false, ownApp = true, chosen = true))
    }

    @Test
    fun aLiveAppIsChosenRenamedAndRemoved() {
        val none = LiveLine.parse(null)
        assertTrue(none.isEmpty())
        assertEquals("Off", LiveLine.summary(none))
        // Ticked with the name left as the app's own.
        val own = LiveLine.choose(none, "com.sec.android.app.voicenote", "Voice Recorder", "Voice Recorder")
        assertEquals(mapOf("com.sec.android.app.voicenote" to "Voice Recorder"), own)
        // Shown as something else: only that name is kept and shown.
        val renamed = LiveLine.choose(own, "com.sec.android.app.voicenote", "  Voice   Memo ", "Voice Recorder")
        assertEquals("Voice Memo", renamed["com.sec.android.app.voicenote"])
        assertEquals(1, renamed.size)
        assertEquals("Voice Memo", LiveLine.summary(renamed))
        // Nothing typed: the app's own name. A long name is cut.
        assertEquals("Voice Recorder", LiveLine.name("   ", "Voice Recorder"))
        assertEquals("Voice Recorder", LiveLine.name(null, "Voice Recorder"))
        assertEquals(LiveLine.MAX_NAME, LiveLine.name("x".repeat(80), "App").length)
        assertEquals("Live", LiveLine.name("", ""))
        // Kept and read back; a second app; the summary in the order of the alphabet.
        val two = LiveLine.choose(renamed, "com.example.timer", "", "Stopwatch")
        assertEquals(two, LiveLine.parse(LiveLine.store(two)))
        assertEquals("Stopwatch, Voice Memo", LiveLine.summary(two))
        // Unticked: gone; unticking what is not there changes nothing.
        val one = LiveLine.remove(two, "com.sec.android.app.voicenote")
        assertEquals(mapOf("com.example.timer" to "Stopwatch"), one)
        assertEquals(one, LiveLine.remove(one, "com.nobody"))
        assertTrue(LiveLine.remove(one, "com.example.timer").isEmpty())
        // What cannot be read is dropped, not shown.
        assertEquals(mapOf("a.b" to "Name"), LiveLine.parse(setOf("a.b\tName", "broken", "\tNo app", "c.d\t  ")))
        assertEquals(none, LiveLine.choose(none, " ", "Name", "Name"))
    }

    @Test
    fun aLiveLineCountsFromTheStopwatchOrFromWhenItWasPosted() {
        val now = 10_000_000L
        // The notification's own stopwatch, when it has one.
        assertEquals(9_000_000L, LiveLine.started(9_000_000L, true, false, 9_500_000L, now))
        assertTrue(LiveLine.hasStopwatch(9_000_000L, true, false, now))
        // None, one that counts down, or one that makes no sense: when it was posted.
        assertEquals(9_500_000L, LiveLine.started(9_000_000L, false, false, 9_500_000L, now))
        assertEquals(9_500_000L, LiveLine.started(11_000_000L, true, true, 9_500_000L, now))
        assertEquals(9_500_000L, LiveLine.started(11_000_000L, true, false, 9_500_000L, now))
        assertEquals(9_500_000L, LiveLine.started(0L, true, false, 9_500_000L, now))
        assertFalse(LiveLine.hasStopwatch(0L, true, false, now))
        // Never in the future.
        assertEquals(now, LiveLine.started(0L, false, false, now + 5_000L, now))
        // An app that posts afresh every second does not start from nothing each time.
        assertEquals(9_500_000L, LiveLine.since(null, 9_500_000L, false))
        assertEquals(9_500_000L, LiveLine.since(9_500_000L, 9_999_000L, false))
        assertEquals(9_400_000L, LiveLine.since(9_500_000L, 9_400_000L, false))
        // A stopwatch is believed as it is, also after a pause moved it on.
        assertEquals(9_800_000L, LiveLine.since(9_500_000L, 9_800_000L, true))
    }

    @Test
    fun theTimeALiveLineHasRunIsSaidInMinutesAndSeconds() {
        assertEquals("00:00", LiveLine.elapsed(1_000L, 1_000L))
        assertEquals("00:00", LiveLine.elapsed(1_000L, 1_999L))
        assertEquals("00:01", LiveLine.elapsed(1_000L, 2_000L))
        assertEquals("02:14", LiveLine.elapsed(0L, 134_000L))
        assertEquals("59:59", LiveLine.elapsed(0L, 3_599_999L))
        assertEquals("1:00:00", LiveLine.elapsed(0L, 3_600_000L))
        assertEquals("1:02:14", LiveLine.elapsed(0L, 3_734_000L))
        assertEquals("12:00:05", LiveLine.elapsed(0L, 43_205_000L))
        // A clock set back does not show a time below nothing.
        assertEquals("00:00", LiveLine.elapsed(5_000L, 1_000L))
    }
}
