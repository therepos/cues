package io.github.therepos.cues

/**
 * Sample content for the "preview with sample content" button and for screenshots.
 * App names are generic: these screens become Google Play screenshots, where other
 * companies' app names are not allowed.
 */
object DemoData {
    private val removed = HashSet<String>()

    /**
     * More of everything, so that each section has to scroll. Set only by TestHook in debug
     * builds; the sample content the user sees stays short.
     */
    @Volatile var busy = false

    /** A live line at the top of NOW, and no event under way: set only by TestHook in debug builds. */
    @Volatile var live = false
    @Volatile var quiet = false
    private var liveSince = 0L

    @Synchronized
    fun reset() {
        removed.clear()
        liveSince = 0L
    }

    @Synchronized
    fun remove(key: String) {
        removed.add(key)
    }

    @Synchronized
    fun items(): List<DockItem> {
        val now = System.currentTimeMillis()
        fun item(
            key: String, app: String, title: String, text: String, minutes: Int, priority: Boolean, kind: Int,
            full: String = ""
        ) = DockItem(key, "demo.$key", app, title, text, now - minutes * 60_000L, priority, kind, null, true, full)
        val items = arrayListOf(
            item(
                "a", "Messages", "Jia Hui", "Can you call me back before 5? It is about tomorrow.", 2, true,
                DockItem.KIND_CHAT,
                "Can you call me back before 5? It is about tomorrow.\nI will be at my desk until then."
            ),
            item("d", "Phone", "Marcus", "Missed call", 8, true, DockItem.KIND_CHAT),
            item(
                "b", "Work mail", "Client finance team", "Re: Draft report. Comments attached, please reply today.",
                9, true, DockItem.KIND_MAIL
            ),
            item("c", "Mail", "Building management", "Lift maintenance notice for Monday", 24, true, DockItem.KIND_MAIL),
            item("h", "Mail", "Badminton club", "Court booking confirmed for Thursday 8pm", 47, true, DockItem.KIND_MAIL),
            item("e", "Calendar", "Reminder", "Renew road tax this week", 55, false, DockItem.KIND_OTHER),
            item("f", "Shopping", "Your parcel is out for delivery", "Arriving today before 6pm", 80, false, DockItem.KIND_OTHER),
            item("g", "News", "Morning briefing", "Five things to know today", 140, false, DockItem.KIND_OTHER)
        )
        if (busy) {
            items.add(item("i", "Messages", "Wei Ling", "Running ten minutes late, start without me", 12, true, DockItem.KIND_CHAT))
            items.add(item("j", "Messages", "Family group", "Who is bringing the cake on Sunday?", 31, true, DockItem.KIND_CHAT))
            items.add(item("k", "Messages", "Daniel", "Thanks, got the documents", 66, true, DockItem.KIND_CHAT))
            items.add(item("l", "Work mail", "Operations", "Roster for next week is out", 70, true, DockItem.KIND_MAIL))
            items.add(item("m", "Mail", "Town council", "Your receipt for December", 95, true, DockItem.KIND_MAIL))
            items.add(item("n", "Offers mail", "Bookshop", "New arrivals this week", 110, false, DockItem.KIND_MAIL))
            items.add(item("o", "Weather", "Rain expected", "Heavy showers from 4pm", 150, false, DockItem.KIND_OTHER))
            items.add(item("p", "Fitness", "Daily goal", "2,000 steps to go", 190, false, DockItem.KIND_OTHER))
        }
        val listed = items.sortedByDescending { it.postTime }.filter { it.key !in removed }
        if (!live) return listed
        // Running for 2 minutes 14 seconds when the screen opens.
        if (liveSince == 0L) liveSince = now - 134_000L
        val line = DockItem(
            "live:demo", "demo.live", "Voice Memo", "Voice Memo", "", liveSince, false, DockItem.KIND_OTHER,
            null, false, live = true
        )
        return listOf(line) + listed
    }
}
