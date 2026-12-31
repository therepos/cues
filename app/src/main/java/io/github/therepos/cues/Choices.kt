package io.github.therepos.cues

/** The buttons under the clock: which ones exist, their order and how many may be chosen. */
object ButtonChoice {
    const val MUSIC = "music"
    const val SOUND = "sound"
    const val DND = "dnd"
    const val TORCH = "torch"
    const val TIMER = "timer"
    const val PAUSE = "pause"

    /** Every button, in the order they are listed and shown. */
    val ALL = listOf(MUSIC, SOUND, DND, TORCH, TIMER, PAUSE)

    /** Shown until the user saves a choice of their own; a saved choice is kept as it is. */
    val DEFAULT = listOf(MUSIC, SOUND, TIMER)
    const val MAX = 3

    /** The stored choice as a list in screen order. Nothing stored yet gives the default. */
    fun parse(stored: String?): List<String> {
        if (stored == null) return DEFAULT
        val wanted = stored.split(',').map { it.trim() }.toSet()
        return ALL.filter { it in wanted }.take(MAX)
    }

    fun format(chosen: List<String>): String = ALL.filter { it in chosen }.take(MAX).joinToString(",")

    /** The choice after ticking or unticking [id], or null when one more would be too many. */
    fun toggle(chosen: List<String>, id: String): List<String>? {
        if (id !in ALL) return ALL.filter { it in chosen }
        if (id in chosen) return ALL.filter { it in chosen && it != id }
        if (chosen.count { it in ALL } >= MAX) return null
        return ALL.filter { it in chosen || it == id }
    }

    fun label(id: String): String = when (id) {
        MUSIC -> "Music"
        SOUND -> "Sound mode"
        DND -> "Do not disturb"
        TORCH -> "Torch"
        TIMER -> "Timer"
        PAUSE -> "Pause"
        else -> id
    }

    fun hint(id: String): String = when (id) {
        MUSIC -> "Play or pause. Hold for more"
        SOUND -> "Sound, vibrate or mute"
        DND -> "On or off"
        TORCH -> "Light on or off"
        TIMER -> "Start or pause. Hold for more"
        PAUSE -> "Keep Cues closed for a while"
        else -> ""
    }

    fun summary(chosen: List<String>): String =
        if (chosen.isEmpty()) "None" else chosen.joinToString(", ") { label(it) }
}

/** Which apps count as needing attention. */
object AttentionApps {
    /**
     * [covered]: on the built-in lists of chat and mail apps, or seen sending a message, email
     * or call notification. [added]: ticked by the user. [removed]: a covered app the user unticked.
     */
    fun counts(covered: Boolean, added: Boolean, removed: Boolean): Boolean =
        (covered && !removed) || added

    fun summary(added: Int, removed: Int): String {
        val out = StringBuilder("Automatic: messages, email and missed calls")
        if (added > 0) out.append(", $added added")
        if (removed > 0) out.append(", $removed removed")
        return out.toString()
    }
}

/** How the lists side of the charging screen is split into UP NEXT, NOW and MAIL, and how they share its room. */
object Sections {
    /**
     * [now] and [mail] list the items that need attention first, then the ones from other apps
     * (shown in grey). The badges count only the ones that need attention.
     */
    class Split(val now: List<DockItem>, val mail: List<DockItem>, val nowBadge: Int, val mailBadge: Int)

    /** Keeps the order of [items] (newest first) inside each group. */
    fun split(items: List<DockItem>): Split {
        // A live line is pinned at the top of NOW, whatever its app, and is not counted.
        val live = items.filter { it.live }
        val rest = items.filter { !it.live }
        val now = rest.filter { it.kind != DockItem.KIND_MAIL }
        val mail = rest.filter { it.kind == DockItem.KIND_MAIL }
        return Split(
            now = live + now.filter { it.priority } + now.filter { !it.priority },
            mail = mail.filter { it.priority } + mail.filter { !it.priority },
            nowBadge = now.count { it.priority },
            mailBadge = mail.count { it.priority }
        )
    }

    /**
     * The height each section's rows get, so that every section stays on the screen.
     *
     * [room] is the height left for rows once the headings are taken off, [row] the height of one
     * row and [counts] the rows in each section; a section with none is hidden and gets 0.
     * The sections share the room equally; one that needs less than its share gives the rest to
     * the others, and every shown section gets at least one row, even when that is more than
     * the room.
     *
     * [open] is the section with the opened line (or -1), which is [openExtra] taller than a row.
     * That section gets room for the opened line whole and the row after it, as far as the others
     * can spare it while keeping one row each. With [sideways] it gets all it needs before the
     * others get more than their one row.
     */
    fun share(
        room: Int,
        row: Int,
        counts: List<Int>,
        open: Int = -1,
        openExtra: Int = 0,
        sideways: Boolean = false
    ): List<Int> {
        if (row <= 0) return counts.map { 0 }
        val extra = openExtra.coerceAtLeast(0)
        val need = IntArray(counts.size) { i ->
            if (counts[i] <= 0) 0 else counts[i] * row + (if (i == open) extra else 0)
        }
        val shown = need.count { it > 0 }
        val least = IntArray(counts.size) { i -> if (need[i] > 0) row else 0 }
        if (shown == 0 || room <= shown * row) return least.toList()
        if (open in counts.indices && need[open] > 0) {
            val most = room - (shown - 1) * row
            // Upright: the opened line and the row after it, so the section still reads as a list.
            val wanted = if (sideways) need[open] else minOf(need[open], 2 * row + extra)
            least[open] = wanted.coerceIn(row, most)
        }
        // The highest level at which the sections, each kept between its least and its need, still fit.
        fun total(level: Int): Int {
            var sum = 0
            for (i in need.indices) if (need[i] > 0) sum += level.coerceIn(least[i], need[i])
            return sum
        }
        var low = 0
        var high = room
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (total(mid) <= room) low = mid else high = mid - 1
        }
        return need.indices.map { i -> if (need[i] > 0) low.coerceIn(least[i], need[i]) else 0 }
    }

    /**
     * [height] without a sliver: when the last row in sight would show less than half of itself
     * (an edge of its icon and no text to read), the section ends on the row before it.
     * Never less than one row. [openExtra] as in [share], for the section with the opened line.
     */
    fun tidy(height: Int, row: Int, count: Int, openExtra: Int = 0): Int {
        val extra = openExtra.coerceAtLeast(0)
        if (row <= 0 || count <= 0 || height >= count * row + extra) return height
        val rows = height - extra
        if (rows <= row) return height
        val part = rows % row
        return if (part * 2 < row) height - part else height
    }

    /**
     * [heights] (already shared out and tidied) with the room that is left over handed back, a
     * whole row at a time, to the sections that still have rows out of sight, in the order they
     * are given, which is the order on the screen: UP NEXT first, then NOW, then MAIL. Tidying ends every section on a whole row, which could leave room for
     * a row unused at the bottom. [open] and [openExtra] as in [share].
     */
    fun fill(
        room: Int,
        row: Int,
        counts: List<Int>,
        heights: List<Int>,
        open: Int = -1,
        openExtra: Int = 0
    ): List<Int> {
        if (row <= 0) return heights
        val out = heights.toMutableList()
        var spare = room - heights.sum()
        for (i in out.indices) {
            if (spare < row) break
            if (i >= counts.size || counts[i] <= 0) continue
            val need = counts[i] * row + (if (i == open) openExtra.coerceAtLeast(0) else 0)
            val missing = need - out[i]
            if (missing <= 0) continue
            // Whole rows only, and no more than the section has.
            val rows = minOf(spare / row, (missing + row - 1) / row)
            val more = minOf(rows * row, missing)
            out[i] += more
            spare -= more
        }
        return out
    }

    /**
     * How many of a section's [count] rows are out of sight in [height] before any scrolling.
     * A row counts as seen once three quarters of it shows; the opened line counts as one row.
     */
    fun hidden(count: Int, row: Int, height: Int, openExtra: Int = 0): Int {
        if (count <= 0 || row <= 0) return 0
        val seen = ((height - openExtra.coerceAtLeast(0) + row / 4) / row).coerceIn(1, count)
        return count - seen
    }

    /** Text beside a section's heading, empty when every row is in sight. */
    fun moreLabel(hidden: Int): String = if (hidden > 0) "$hidden more" else ""
}

/** Notifications that only show what a music or video player is playing. */
object MediaNotice {
    /**
     * True for a player's notification: its category is "transport", it carries a media session,
     * or it uses one of the media styles. These are left out of the lists: no song or artist is shown.
     */
    fun isPlayback(category: String?, hasMediaSession: Boolean, template: String?): Boolean =
        category == "transport" || hasMediaSession ||
            (template != null && template.substringAfterLast('$').contains("Media"))
}

/**
 * What a notification may show on Cues while the phone is locked: the same as the phone's own
 * lock screen would. Cues must not be a way round the phone's lock screen setting.
 */
object LockScreen {
    /** Shown as usual. */
    const val FULL = 0

    /** The line is listed, with the app's name for the sender and dots for the text. */
    const val HIDDEN = 1

    /** Not listed and not counted. */
    const val LEFT_OUT = 2

    /** Notification.VISIBILITY_ values. */
    const val VISIBILITY_PUBLIC = 1
    const val VISIBILITY_PRIVATE = 0
    const val VISIBILITY_SECRET = -1

    /** The app or its channel has no lock screen setting of its own (NotificationManager.VISIBILITY_NO_OVERRIDE). */
    const val NO_OVERRIDE = -1000

    /** Shown in place of a hidden message: six dots. */
    const val HIDDEN_TEXT = "\u2022\u2022\u2022\u2022\u2022\u2022"

    /**
     * [locked]: the lock screen is up on a phone with a PIN, pattern or password. [follow]: the
     * option "On a locked phone, hide what the lock screen hides". [visibility]: what the
     * notification asks for itself. [override]: what the user chose for that app or channel.
     * [showNotifications] and [showContent]: the phone's settings for notifications on the lock
     * screen and for their content, or null when they cannot be read; then only the
     * notification's own visibility and the override decide, and a private notification is
     * shown, as its text cannot be told from one the phone would show.
     */
    fun decide(
        locked: Boolean,
        follow: Boolean,
        visibility: Int,
        override: Int,
        showNotifications: Boolean?,
        showContent: Boolean?
    ): Int = when {
        !locked || !follow -> FULL
        showNotifications == false -> LEFT_OUT
        visibility == VISIBILITY_SECRET || override == VISIBILITY_SECRET -> LEFT_OUT
        override == VISIBILITY_PRIVATE -> HIDDEN
        visibility == VISIBILITY_PRIVATE && showContent == false -> HIDDEN
        else -> FULL
    }
}

/**
 * The live line: a line pinned at the top of NOW while an app the user chose has an activity in
 * progress (an ongoing notification: a voice recording, say). It shows only the name the user
 * gave that app, the word "Live" and how long it has run; nothing of the notification itself.
 */
object LiveLine {
    const val WORD = "Live"

    /** The longest name a line may carry. */
    const val MAX_NAME = 24

    private const val SEPARATOR = '\t'

    /** The chosen apps as they are kept: one "package<tab>name" each. Package to name. */
    fun parse(stored: Set<String>?): Map<String, String> {
        val out = java.util.TreeMap<String, String>()
        for (entry in stored.orEmpty()) {
            val pkg = entry.substringBefore(SEPARATOR).trim()
            val name = clean(entry.substringAfter(SEPARATOR, ""))
            if (pkg.isNotEmpty() && name.isNotEmpty()) out[pkg] = name
        }
        return out
    }

    fun store(chosen: Map<String, String>): Set<String> =
        chosen.filter { it.key.isNotBlank() && clean(it.value).isNotEmpty() }
            .map { "${it.key.trim()}$SEPARATOR${clean(it.value)}" }.toSet()

    private fun clean(name: String): String = name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME).trim()

    /** The name a line shows: what the user typed, or the app's own name when nothing was typed. */
    fun name(typed: String?, ownLabel: String): String =
        clean(typed.orEmpty()).ifEmpty { clean(ownLabel) }.ifEmpty { WORD }

    /** [chosen] with [pkg] ticked and shown as [typed] (or as [ownLabel]). */
    fun choose(chosen: Map<String, String>, pkg: String, typed: String?, ownLabel: String): Map<String, String> {
        if (pkg.isBlank()) return chosen
        return java.util.TreeMap(chosen).also { it[pkg.trim()] = name(typed, ownLabel) }
    }

    /** [chosen] with [pkg] unticked. */
    fun remove(chosen: Map<String, String>, pkg: String): Map<String, String> =
        java.util.TreeMap(chosen).also { it.remove(pkg.trim()) }

    /** The line under the button on the setup screen. */
    fun summary(chosen: Map<String, String>): String =
        if (chosen.isEmpty()) "Off" else chosen.values.sortedBy { it.lowercase() }.joinToString(", ")

    /**
     * Whether a notification makes a live line: an ongoing one, of an app the user chose. A
     * group's summary is left out, as its notifications come by themselves, and Cues's own too.
     */
    fun shows(ongoing: Boolean, groupSummary: Boolean, ownApp: Boolean, chosen: Boolean): Boolean =
        ongoing && chosen && !groupSummary && !ownApp

    /**
     * When the activity began: the notification's own stopwatch ([whenMs] with [chronometer],
     * unless it counts down) when it has one that makes sense, else when it was posted.
     */
    fun started(whenMs: Long, chronometer: Boolean, countDown: Boolean, postTime: Long, nowMs: Long): Long =
        if (chronometer && !countDown && whenMs in 1..nowMs) whenMs else minOf(postTime, nowMs)

    /** True when [started] would take the notification's own stopwatch. */
    fun hasStopwatch(whenMs: Long, chronometer: Boolean, countDown: Boolean, nowMs: Long): Boolean =
        chronometer && !countDown && whenMs in 1..nowMs

    /**
     * The start to count from, given the one remembered from earlier for the same app
     * ([before], or null). An app without a stopwatch that posts its notification afresh every
     * second would otherwise start from nothing each time: the earliest start seen is kept.
     */
    fun since(before: Long?, startedNow: Long, stopwatch: Boolean): Long =
        if (stopwatch || before == null) startedNow else minOf(before, startedNow)

    /** How long it has run: "02:14", and "1:02:14" from an hour on. */
    fun elapsed(startedMs: Long, nowMs: Long): String {
        val seconds = ((nowMs - startedMs) / 1000L).coerceAtLeast(0L)
        val h = seconds / 3600L
        val m = (seconds % 3600L) / 60L
        val s = seconds % 60L
        fun two(v: Long) = if (v < 10L) "0$v" else v.toString()
        return if (h > 0L) "$h:${two(m)}:${two(s)}" else "${two(m)}:${two(s)}"
    }
}
