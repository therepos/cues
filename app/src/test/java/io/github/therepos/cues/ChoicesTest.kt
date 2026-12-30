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
    fun notificationsSplitIntoNowMailAndOthers() {
        val items = listOf(
            item("chat", true, DockItem.KIND_CHAT, 1),
            item("mail1", true, DockItem.KIND_MAIL, 2),
            item("ticked", true, DockItem.KIND_OTHER, 3),
            item("mail2", true, DockItem.KIND_MAIL, 4),
            item("news", false, DockItem.KIND_OTHER, 5),
            item("promo", false, DockItem.KIND_MAIL, 6)
        )
        val split = Sections.split(items)
        // Chat, calls and other ticked apps are "now"; the order (newest first) is kept.
        assertEquals(listOf("chat", "ticked"), split.now.map { it.key })
        assertEquals(listOf("mail1", "mail2"), split.mail.map { it.key })
        // Mail from an app that does not count stays with the others.
        assertEquals(listOf("news", "promo"), split.other.map { it.key })
    }

    @Test
    fun sectionsShowUpToTheirCapUntilExpanded() {
        val five = listOf(1, 2, 3, 4, 5)
        assertEquals(listOf(1, 2, 3), Sections.shown(five, 3, false))
        assertEquals(five, Sections.shown(five, 3, true))
        assertEquals(listOf(1, 2), Sections.shown(listOf(1, 2), 3, false))
        assertEquals("2 more", Sections.moreLabel(5, 3, false))
        assertEquals("Show less", Sections.moreLabel(5, 3, true))
        assertNull(Sections.moreLabel(3, 3, false))
        assertNull(Sections.moreLabel(3, 3, true))
    }

    @Test
    fun sidewaysTheSectionsAreShorterThanUpright() {
        val sideways = Sections.caps(landscape = true, roomy = false)
        assertEquals(listOf(3, 2, 2), listOf(sideways.now, sideways.mail, sideways.events))
        val upright = Sections.caps(landscape = false, roomy = false)
        val roomy = Sections.caps(landscape = false, roomy = true)
        assertTrue(upright.now > sideways.now)
        assertTrue(roomy.now > upright.now && roomy.mail > upright.mail)
    }
}
