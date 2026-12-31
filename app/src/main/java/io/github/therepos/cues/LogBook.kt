package io.github.therepos.cues

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One line of the log: when, what kind, and the reason in plain words. */
data class LogEntry(val at: Long, val kind: Int, val text: String)

/**
 * The log of when Cues opened, closed or did not open, and why. Pure, so it can be unit tested;
 * [CueLog] keeps it on the phone.
 */
object LogBook {
    const val OPENED = 0
    const val CLOSED = 1
    const val NOT_OPENED = 2

    /** A button whose action the phone refused. */
    const val BUTTON = 3

    /** How many entries are kept. */
    const val MAX = 60

    /** The same "did not open" sentence is not written again this soon, whatever came between. */
    const val REPEAT_MS = 60_000L

    /** Nor this soon while it is still the newest entry: a reason that lasts is told once. */
    const val REPEAT_NEWEST_MS = 10 * 60_000L

    /** [entries] (newest first) with [entry] added at the front, or unchanged when it only repeats. */
    fun add(entries: List<LogEntry>, entry: LogEntry): List<LogEntry> {
        if (entry.kind == NOT_OPENED) {
            val newest = entries.firstOrNull()
            if (newest != null && newest.kind == entry.kind && newest.text == entry.text &&
                entry.at - newest.at < REPEAT_NEWEST_MS
            ) {
                return entries
            }
            if (entries.any { it.kind == entry.kind && it.text == entry.text && entry.at - it.at < REPEAT_MS }) {
                return entries
            }
        }
        return (listOf(entry) + entries).take(MAX)
    }

    /** How the phone was resting, for an "Opened" entry. */
    fun opened(orientation: Int, charging: Boolean): String {
        val how = when (orientation) {
            OrientationClassifier.LANDSCAPE -> "sideways"
            OrientationClassifier.UPRIGHT -> "standing upright"
            OrientationClassifier.FLAT -> "lying flat"
            else -> "resting"
        }
        return "$how, ${if (charging) "charging" else "not charging"}"
    }

    /** The whole sentence of an entry: "Closed: picked up". */
    fun sentence(entry: LogEntry): String = when (entry.kind) {
        OPENED -> "Opened: ${entry.text}"
        CLOSED -> "Closed: ${entry.text}"
        NOT_OPENED -> "Did not open: ${entry.text}"
        else -> entry.text
    }

    /** One entry a line: time, kind and text, with line breaks and bars taken out of the text. */
    fun encode(entries: List<LogEntry>): String = entries.joinToString("\n") {
        "${it.at}|${it.kind}|${it.text.replace('\n', ' ').replace('|', '/')}"
    }

    fun decode(stored: String?): List<LogEntry> {
        if (stored.isNullOrEmpty()) return emptyList()
        return stored.split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 3)
            val at = parts.getOrNull(0)?.toLongOrNull()
            val kind = parts.getOrNull(1)?.toIntOrNull()
            val text = parts.getOrNull(2)
            if (at == null || kind == null || text.isNullOrEmpty()) null else LogEntry(at, kind, text)
        }.take(MAX)
    }

    /** "TODAY", "YESTERDAY" or the date, as "MON 28 DEC". */
    fun dayLabel(nowMs: Long, atMs: Long, zone: TimeZone, locale: Locale): String {
        val days = dayNumber(nowMs, zone) - dayNumber(atMs, zone)
        return when (days) {
            0L -> "TODAY"
            1L -> "YESTERDAY"
            else -> {
                val format = SimpleDateFormat("EEE d MMM", locale)
                format.timeZone = zone
                format.format(Date(atMs)).uppercase(locale)
            }
        }
    }

    private fun dayNumber(ms: Long, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone).apply { timeInMillis = ms }
        val local = ms + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)
        return Math.floorDiv(local, 86_400_000L)
    }

    /** The entries under their day headings, in the order given (newest first). */
    fun groups(entries: List<LogEntry>, nowMs: Long, zone: TimeZone, locale: Locale): List<Pair<String, List<LogEntry>>> {
        val out = ArrayList<Pair<String, MutableList<LogEntry>>>()
        for (entry in entries) {
            val day = dayLabel(nowMs, entry.at, zone, locale)
            if (out.isEmpty() || out.last().first != day) out.add(day to ArrayList())
            out.last().second.add(entry)
        }
        return out
    }

    /** The whole log as text, for Copy. [timeOf] writes a time the way the phone is set to. */
    fun asText(
        entries: List<LogEntry>,
        nowMs: Long,
        zone: TimeZone,
        locale: Locale,
        timeOf: (Long) -> String
    ): String {
        val out = StringBuilder("Cues log")
        if (entries.isEmpty()) out.append("\nNothing yet")
        for ((day, list) in groups(entries, nowMs, zone, locale)) {
            out.append("\n\n").append(day)
            for (entry in list) out.append("\n").append(timeOf(entry.at)).append("  ").append(sentence(entry))
        }
        return out.toString()
    }
}

/** Keeps the log in the app's own storage, on the phone only. */
object CueLog {
    private const val FILE = "cues_log"
    private const val KEY = "entries"

    @Synchronized
    fun entries(c: Context): List<LogEntry> =
        LogBook.decode(c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))

    @Synchronized
    fun add(c: Context, kind: Int, text: String) {
        try {
            val prefs = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val before = LogBook.decode(prefs.getString(KEY, null))
            val after = LogBook.add(before, LogEntry(System.currentTimeMillis(), kind, text))
            if (after !== before) prefs.edit().putString(KEY, LogBook.encode(after)).apply()
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun clear(c: Context) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
