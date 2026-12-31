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
    fun buttonsDefaultToMusicSoundAndDoNotDisturb() {
        assertEquals(listOf("music", "sound", "dnd"), ButtonChoice.parse(null))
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
        assertEquals("Music, Sound mode, Do not disturb", ButtonChoice.summary(ButtonChoice.DEFAULT))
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
}
