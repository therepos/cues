package io.github.therepos.cues

/** The buttons under the clock: which ones exist, their order and how many may be chosen. */
object ButtonChoice {
    const val MUSIC = "music"
    const val SOUND = "sound"
    const val DND = "dnd"
    const val TORCH = "torch"
    const val TIMER = "timer"

    /** Every button, in the order they are listed and shown. */
    val ALL = listOf(MUSIC, SOUND, DND, TORCH, TIMER)
    val DEFAULT = listOf(MUSIC, SOUND, DND)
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
        else -> id
    }

    fun hint(id: String): String = when (id) {
        MUSIC -> "Play or pause. Hold for more"
        SOUND -> "Sound, vibrate or mute"
        DND -> "On or off"
        TORCH -> "Light on or off"
        TIMER -> "Show or hide the timer"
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

/** How the notifications are split into the sections of the charging screen. */
object Sections {
    class Split(val now: List<DockItem>, val mail: List<DockItem>, val other: List<DockItem>)

    /** Rows shown per section before its "N more" row. */
    class Caps(val now: Int, val mail: Int, val events: Int)

    /** Keeps the order of [items] (newest first) inside each section. */
    fun split(items: List<DockItem>): Split = Split(
        now = items.filter { it.priority && it.kind != DockItem.KIND_MAIL },
        mail = items.filter { it.priority && it.kind == DockItem.KIND_MAIL },
        other = items.filter { !it.priority }
    )

    /** Sideways the three sections share the height of the phone; upright there is more room. */
    fun caps(landscape: Boolean, roomy: Boolean): Caps = when {
        landscape -> Caps(3, 2, 2)
        roomy -> Caps(5, 3, 3)
        else -> Caps(4, 2, 3)
    }

    fun <T> shown(items: List<T>, cap: Int, expanded: Boolean): List<T> =
        if (expanded) items else items.take(cap.coerceAtLeast(0))

    /** Text of the row under a section, or null when the section needs none. */
    fun moreLabel(total: Int, cap: Int, expanded: Boolean): String? = when {
        total <= cap -> null
        expanded -> "Show less"
        else -> "${total - cap} more"
    }
}
